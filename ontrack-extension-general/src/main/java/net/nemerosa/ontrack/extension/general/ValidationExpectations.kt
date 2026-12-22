package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.common.api.APIDescription
import java.time.Duration
import java.time.LocalDateTime
import kotlin.math.ceil

/**
 * State of a validation a build is expected to get (#2283).
 */
@APIDescription("State of a validation which a build is expected to get and which has not reported")
enum class ValidationExpectationState {
    @APIDescription("Expected and not reported yet, within the limit learned from the history of the stamp")
    IN_FLIGHT,

    @APIDescription("Expected and not reported beyond the limit learned from the history of the stamp")
    STUCK,
}

/**
 * A build of the history of a branch.
 *
 * @property id ID of the build - builds are ordered by ID
 * @property creation Creation time of the build
 */
data class ValidationHistoryBuild(
    val id: Int,
    val creation: LocalDateTime,
)

/**
 * Times of the runs of a validation stamp for one build.
 *
 * @property first Creation of the first run
 * @property last Creation of the last run
 */
data class ValidationRunTimes(
    val first: LocalDateTime,
    val last: LocalDateTime = first,
)

/**
 * A validation stamp of the branch, with what can make it expected.
 *
 * @property id ID of the validation stamp
 * @property requiredBy Names of the auto-promoted levels requiring it
 * @property schedule Schedule of the stamp (#2278), `null` when it has none
 */
data class ExpectedStamp(
    val id: Int,
    val requiredBy: List<String> = emptyList(),
    val schedule: ValidationSchedule? = null,
)

/**
 * A validation a build is expected to get, and which has not reported (in flight or stuck).
 *
 * @property validationStampId ID of the validation stamp
 * @property state In flight or stuck
 * @property requiredBy Names of the auto-promoted levels requiring the stamp - empty when only the history expects it
 * @property historyRuns Number of the preceding builds of the history having a run of the stamp
 * @property historyBuilds Number of the preceding builds of the history (at most [ValidationExpectations.HISTORY_SIZE])
 * @property elapsedMinutes Minutes since the build's creation
 * @property limitMinutes Limit learned from the history, in minutes - `null` when not enough builds
 * @property limitBuilds Number of builds the limit is learned from
 * @property missedScheduledRuns For a continuous stamp which already ran on the build, the number of
 * scheduled runs missed since the last one - `null` otherwise
 * @property nextExpectedRun For a continuous stamp which already ran on the build, the first fire time of
 * its schedule after its last run - `null` otherwise
 */
data class ValidationExpectation(
    val validationStampId: Int,
    val state: ValidationExpectationState,
    val requiredBy: List<String>,
    val historyRuns: Int,
    val historyBuilds: Int,
    val elapsedMinutes: Long,
    val limitMinutes: Long?,
    val limitBuilds: Int,
    val missedScheduledRuns: Int?,
    val nextExpectedRun: LocalDateTime? = null,
)

/**
 * Limit learned from the history of a stamp.
 *
 * @property minutes Limit in minutes, `null` with fewer than [ValidationExpectations.LIMIT_MIN_BUILDS] builds
 * @property builds Number of builds it is learned from
 */
data class LearnedLimit(
    val minutes: Long?,
    val builds: Int,
)

/**
 * Rules of the expected validations (#2283), as a pure function of the history of a branch.
 */
object ValidationExpectations {

    /**
     * Number of the latest builds of a branch which are tracked, and which make the history.
     */
    const val TRACKED_BUILDS = 40

    /**
     * Number of preceding builds the history rule (§1b) looks at, and of builds the limit is learned from.
     */
    const val HISTORY_SIZE = 20

    /**
     * Share of the preceding builds which must have a run of a stamp for the history to expect it.
     */
    const val HISTORY_RATIO = 0.8

    /**
     * Minimum number of builds with a run of a stamp to learn its limit.
     */
    const val LIMIT_MIN_BUILDS = 5

    /**
     * Factor applied to the p95 of the durations to get the limit.
     */
    const val LIMIT_FACTOR = 1.5

    /**
     * Floor of the learned limit, in minutes.
     */
    const val LIMIT_MIN_MINUTES = 15L

    /**
     * Number of missed scheduled runs after which a continuous stamp is stuck.
     */
    const val MISSED_SCHEDULED_RUNS = 2

    /**
     * Computes the expected validations of the builds of a branch.
     *
     * @param now Current time
     * @param builds Latest builds of the branch, in any order (at most [TRACKED_BUILDS] are used)
     * @param runs Times of the runs, per validation stamp ID, then per build ID
     * @param stamps Validation stamps of the branch
     * @return Expected validations per build ID - builds without any are not indexed
     */
    fun compute(
        now: LocalDateTime,
        builds: List<ValidationHistoryBuild>,
        runs: Map<Int, Map<Int, ValidationRunTimes>>,
        stamps: List<ExpectedStamp>,
    ): Map<Int, List<ValidationExpectation>> {
        val newestFirst = builds.sortedByDescending { it.id }.take(TRACKED_BUILDS)
        val creations = newestFirst.associate { it.id to it.creation }
        // Limits per stamp, learned once
        val limits = stamps.associate { stamp ->
            stamp.id to learnLimit(runs[stamp.id] ?: emptyMap(), creations)
        }
        val result = mutableMapOf<Int, List<ValidationExpectation>>()
        newestFirst.forEachIndexed { index, build ->
            val preceding = newestFirst.drop(index + 1).take(HISTORY_SIZE)
            val newer = newestFirst.take(index)
            val expectations = stamps.mapNotNull { stamp ->
                val stampRuns = runs[stamp.id] ?: emptyMap()
                // End of tracking: a newer build has a run of the stamp
                if (newer.any { it.id in stampRuns }) {
                    null
                } else {
                    expectation(now, build, stamp, stampRuns, preceding, limits.getValue(stamp.id))
                }
            }
            if (expectations.isNotEmpty()) {
                result[build.id] = expectations
            }
        }
        return result
    }

    private fun expectation(
        now: LocalDateTime,
        build: ValidationHistoryBuild,
        stamp: ExpectedStamp,
        stampRuns: Map<Int, ValidationRunTimes>,
        preceding: List<ValidationHistoryBuild>,
        limit: LearnedLimit,
    ): ValidationExpectation? {
        val historyRuns = preceding.count { it.id in stampRuns }
        val elapsedMinutes = Duration.between(build.creation, now).toMinutes().coerceAtLeast(0)
        fun expectation(state: ValidationExpectationState, missed: Int? = null, next: LocalDateTime? = null) =
            ValidationExpectation(
                validationStampId = stamp.id,
                state = state,
                requiredBy = stamp.requiredBy,
                historyRuns = historyRuns,
                historyBuilds = preceding.size,
                elapsedMinutes = elapsedMinutes,
                limitMinutes = limit.minutes,
                limitBuilds = limit.builds,
                missedScheduledRuns = missed,
                nextExpectedRun = next,
            )

        val run = stampRuns[build.id]
        return if (run != null) {
            // Reported: only a continuous stamp can still be stuck
            val schedule = stamp.schedule ?: return null
            val missed = missedScheduledRuns(schedule, run.last, now)
            if (missed >= MISSED_SCHEDULED_RUNS) {
                expectation(ValidationExpectationState.STUCK, missed, schedule.nextAfter(run.last))
            } else {
                null
            }
        } else {
            val expectedByHistory = preceding.isNotEmpty() && historyRuns >= HISTORY_RATIO * preceding.size
            when {
                stamp.requiredBy.isEmpty() && !expectedByHistory -> null
                limit.minutes != null && elapsedMinutes > limit.minutes -> expectation(ValidationExpectationState.STUCK)

                else -> expectation(ValidationExpectationState.IN_FLIGHT)
            }
        }
    }

    /**
     * Limit learned from the latest builds having a run of the stamp: 1.5 × the p95 of the time between
     * the creation of the build and its first run, at least 15 min.
     *
     */
    private fun learnLimit(
        stampRuns: Map<Int, ValidationRunTimes>,
        creations: Map<Int, LocalDateTime>,
    ): LearnedLimit {
        val durations = stampRuns.entries
            .filter { it.key in creations }
            .sortedByDescending { it.key }
            .take(HISTORY_SIZE)
            .map { (buildId, times) ->
                Duration.between(creations.getValue(buildId), times.first).toSeconds().coerceAtLeast(0)
            }
        if (durations.size < LIMIT_MIN_BUILDS) {
            return LearnedLimit(minutes = null, builds = durations.size)
        }
        val sorted = durations.sorted()
        // Nearest-rank p95
        val p95 = sorted[(ceil(0.95 * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)]
        val limit = ceil(LIMIT_FACTOR * p95 / 60.0).toLong().coerceAtLeast(LIMIT_MIN_MINUTES)
        return LearnedLimit(minutes = limit, builds = durations.size)
    }

    /**
     * Number of fire times of the schedule which have passed since the last run, up to
     * [MISSED_SCHEDULED_RUNS].
     */
    private fun missedScheduledRuns(schedule: ValidationSchedule, lastRun: LocalDateTime, now: LocalDateTime): Int {
        var missed = 0
        var time = lastRun
        while (missed < MISSED_SCHEDULED_RUNS) {
            val next = schedule.nextAfter(time) ?: break
            if (next.isAfter(now)) break
            missed++
            time = next
        }
        return missed
    }
}
