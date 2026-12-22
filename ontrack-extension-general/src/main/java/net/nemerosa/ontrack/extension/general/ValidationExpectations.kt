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

    @APIDescription("Expected and not reported beyond its limit: the one learned from the history of the stamp, the missed runs of a continuous stamp, or a scheduled run which has not reported (see the stuck reason)")
    STUCK,

    @APIDescription("A validation which only runs on a schedule, on the latest build of the branch: waiting for its next scheduled run (#2284)")
    SCHEDULED,

    @APIDescription("A validation which only runs on a schedule, on the latest build of the branch: not run, the scheduled runs having gone to a newer build (#2284)")
    SUPERSEDED,
}

/**
 * Why a validation is stuck.
 */
@APIDescription("Why a validation is stuck")
enum class ValidationExpectationStuckReason {
    @APIDescription("Not reported beyond the limit learned from the history of the stamp, since the creation of the build (#2283)")
    LIMIT,

    @APIDescription("A continuous stamp which already ran on the build and missed its scheduled runs since (#2283)")
    MISSED_SCHEDULED_RUNS,

    @APIDescription("A stamp which only runs on a schedule, on the latest build of the branch, whose scheduled run has not reported (#2284)")
    SCHEDULED_RUN_MISSED,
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
    val name: String = id.toString(),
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
 * @property runsOn Which build the scheduled runs validate (#2284)
 */
data class ExpectedStamp(
    val id: Int,
    val requiredBy: List<String> = emptyList(),
    val schedule: ValidationSchedule? = null,
    val runsOn: ValidationScheduleRunsOn = ValidationScheduleRunsOn.SAME_BUILD,
) {
    /**
     * A stamp which only runs on a schedule, on the latest build of the branch (#2284)
     */
    val scheduledOnLatestBuild: Boolean
        get() = schedule != null && runsOn == ValidationScheduleRunsOn.LATEST_BUILD
}

/**
 * A validation a build is expected to get, and which has not reported (in flight or stuck).
 *
 * @property validationStampId ID of the validation stamp
 * @property state In flight, stuck, scheduled or superseded
 * @property requiredBy Names of the auto-promoted levels requiring the stamp - empty when only the history expects it
 * @property historyRuns Number of the preceding builds of the history having a run of the stamp
 * @property historyBuilds Number of the preceding builds of the history (at most [ValidationExpectations.HISTORY_SIZE])
 * @property elapsedMinutes Minutes since the build's creation
 * @property limitMinutes Limit learned from the history, in minutes - `null` when not enough builds. For a
 * stamp scheduled on the latest build, the limit after its [scheduledRun]
 * @property limitBuilds Number of builds the limit (or the typical duration) is learned from
 * @property missedScheduledRuns For a continuous stamp which already ran on the build, the number of
 * scheduled runs missed since the last one - `null` otherwise
 * @property nextExpectedRun For a continuous stamp which already ran on the build, the first fire time of
 * its schedule after its last run - `null` otherwise
 * @property stuckReason Why the validation is stuck - `null` when it is not
 * @property scheduledRun For a stamp scheduled on the latest build, the scheduled run the build is waiting
 * for: the first fire time of its schedule after the creation of the build
 * @property nextRun For a stamp scheduled on the latest build, the first fire time of its schedule after now
 * @property typicalDurationMinutes For a stamp scheduled on the latest build, the median time between a
 * scheduled run starting and reporting - `null` with fewer than [ValidationExpectations.LIMIT_MIN_BUILDS] runs
 * @property supersededByBuildId For a superseded validation, the nearest newer build having a run of the stamp
 * @property supersededByBuildName Name of [supersededByBuildId]
 * @property lastRunBuildId For a stamp scheduled on the latest build and waiting on the latest build, the latest
 * build having a run of it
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
    val stuckReason: ValidationExpectationStuckReason? = null,
    val scheduledRun: LocalDateTime? = null,
    val nextRun: LocalDateTime? = null,
    val typicalDurationMinutes: Long? = null,
    val supersededByBuildId: Int? = null,
    val supersededByBuildName: String? = null,
    val lastRunBuildId: Int? = null,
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
        // Typical durations of the stamps scheduled on the latest build, learned once
        val durations = stamps.filter { it.scheduledOnLatestBuild }.associate { stamp ->
            stamp.id to learnTypicalDuration(stamp.schedule!!, runs[stamp.id] ?: emptyMap(), creations)
        }
        val result = mutableMapOf<Int, List<ValidationExpectation>>()
        newestFirst.forEachIndexed { index, build ->
            val preceding = newestFirst.drop(index + 1).take(HISTORY_SIZE)
            val newer = newestFirst.take(index)
            val expectations = stamps.mapNotNull { stamp ->
                val stampRuns = runs[stamp.id] ?: emptyMap()
                if (stamp.scheduledOnLatestBuild) {
                    scheduledExpectation(now, build, index == 0, newer, stamp, stampRuns, durations.getValue(stamp.id))
                }
                // End of tracking: a newer build has a run of the stamp
                else if (newer.any { it.id in stampRuns }) {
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
                    .copy(stuckReason = ValidationExpectationStuckReason.MISSED_SCHEDULED_RUNS)
            } else {
                null
            }
        } else {
            val expectedByHistory = preceding.isNotEmpty() && historyRuns >= HISTORY_RATIO * preceding.size
            when {
                stamp.requiredBy.isEmpty() && !expectedByHistory -> null
                limit.minutes != null && elapsedMinutes > limit.minutes ->
                    expectation(ValidationExpectationState.STUCK).copy(stuckReason = ValidationExpectationStuckReason.LIMIT)

                else -> expectation(ValidationExpectationState.IN_FLIGHT)
            }
        }
    }

    /**
     * Expectation of a stamp which only runs on a schedule, on the latest build of the branch (#2284), for a
     * build without any run of it:
     *
     * * superseded when the build is not the latest one - provided the stamp ran at least once on the tracked
     *   builds: before it has any run there, the older builds are left alone;
     * * on the latest build, late once its scheduled run - the first fire time after the creation of the
     *   build - has not reported within its limit, scheduled otherwise.
     *
     * Never in flight nor stuck by the rules of the promotions and of the history: a run reported on
     * any build, whenever it comes, shows its result instead.
     */
    private fun scheduledExpectation(
        now: LocalDateTime,
        build: ValidationHistoryBuild,
        latest: Boolean,
        newer: List<ValidationHistoryBuild>,
        stamp: ExpectedStamp,
        stampRuns: Map<Int, ValidationRunTimes>,
        typical: TypicalDuration,
    ): ValidationExpectation? {
        if (build.id in stampRuns) return null
        val schedule = stamp.schedule!!
        val lastRunBuildId = stampRuns.keys.maxOrNull()
        fun expectation(state: ValidationExpectationState) = ValidationExpectation(
            validationStampId = stamp.id,
            state = state,
            requiredBy = stamp.requiredBy,
            historyRuns = 0,
            historyBuilds = 0,
            elapsedMinutes = Duration.between(build.creation, now).toMinutes().coerceAtLeast(0),
            limitMinutes = null,
            limitBuilds = typical.runs,
            missedScheduledRuns = null,
            typicalDurationMinutes = typical.minutes,
        )
        if (!latest) {
            return if (lastRunBuildId == null) {
                null
            } else {
                // Nearest newer build with a run
                val supersededBy = newer.lastOrNull { it.id in stampRuns }
                expectation(ValidationExpectationState.SUPERSEDED).copy(
                    supersededByBuildId = supersededBy?.id,
                    supersededByBuildName = supersededBy?.name,
                )
            }
        }
        val scheduledRun = schedule.nextAfter(build.creation)
        val nextRun = schedule.nextAfter(now)
        // Limit after the scheduled run: from its typical duration, or up to the next fire time
        val limitMinutes = typical.minutes
            ?.let { ceil(LIMIT_FACTOR * it).toLong().coerceAtLeast(LIMIT_MIN_MINUTES) }
            ?: scheduledRun?.let { run -> schedule.nextAfter(run)?.let { Duration.between(run, it).toMinutes() } }
        // Late once the scheduled run has started and not reported within its limit
        val late = scheduledRun != null && limitMinutes != null && now.isAfter(scheduledRun.plusMinutes(limitMinutes))
        return expectation(if (late) ValidationExpectationState.STUCK else ValidationExpectationState.SCHEDULED).copy(
            lastRunBuildId = lastRunBuildId,
            limitMinutes = limitMinutes,
            scheduledRun = scheduledRun,
            nextRun = nextRun,
            stuckReason = if (late) ValidationExpectationStuckReason.SCHEDULED_RUN_MISSED else null,
        )
    }

    /**
     * Typical duration of a stamp scheduled on the latest build.
     *
     * @property minutes Median duration, `null` with fewer than [LIMIT_MIN_BUILDS] runs
     * @property runs Number of runs it is learned from
     */
    private data class TypicalDuration(val minutes: Long?, val runs: Int)

    /**
     * Windows looked back from a run for the fire time which started it, the shortest first: a frequent
     * cron is found in the first ones, without walking days of fire times.
     */
    private val FIRE_TIME_LOOKBACKS: List<Duration> = listOf(Duration.ofHours(1), Duration.ofDays(1), Duration.ofDays(8))

    /**
     * Typical duration of a stamp scheduled on the latest build: the median, over the latest builds having a
     * run of it, of the time between the fire time preceding the first run and this run. A run without any
     * fire time between the creation of its build and itself (triggered by hand) does not count.
     */
    private fun learnTypicalDuration(
        schedule: ValidationSchedule,
        stampRuns: Map<Int, ValidationRunTimes>,
        creations: Map<Int, LocalDateTime>,
    ): TypicalDuration {
        val durations = stampRuns.entries
            .filter { it.key in creations }
            .sortedByDescending { it.key }
            .take(HISTORY_SIZE)
            .mapNotNull { (buildId, times) ->
                FIRE_TIME_LOOKBACKS.firstNotNullOfOrNull { lookback ->
                    val from = maxOf(creations.getValue(buildId), times.first.minus(lookback))
                    previousFireTime(schedule, from, times.first)
                }?.let { fire ->
                    Duration.between(fire, times.first).toSeconds()
                }
            }
        if (durations.size < LIMIT_MIN_BUILDS) {
            return TypicalDuration(minutes = null, runs = durations.size)
        }
        val sorted = durations.sorted()
        val median = sorted[(sorted.size - 1) / 2]
        return TypicalDuration(minutes = ceil(median / 60.0).toLong(), runs = durations.size)
    }

    /**
     * Last fire time of the schedule after [from] and not after [time], `null` when there is none.
     */
    private fun previousFireTime(schedule: ValidationSchedule, from: LocalDateTime, time: LocalDateTime): LocalDateTime? {
        var fire: LocalDateTime? = null
        var next = schedule.nextAfter(from)
        while (next != null && !next.isAfter(time)) {
            fire = next
            next = schedule.nextAfter(next)
        }
        return fire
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
