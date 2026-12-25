package net.nemerosa.ontrack.extension.general

import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Record of a stuck validation of a build which was alerted (#2293), or recorded without being alerted.
 *
 * @property buildId ID of the build
 * @property validationStampId ID of the validation stamp
 * @property reason Why the validation was stuck
 * @property recordedAt When it was recorded
 * @property notified Whether the [validation stuck][ValidationStuckEvents.VALIDATION_STUCK] event was posted -
 * `false` when the validation was already stuck for longer than [ValidationStuckAlerts.FRESHNESS]
 */
data class ValidationStuckAlert(
    val buildId: Int,
    val validationStampId: Int,
    val reason: ValidationExpectationStuckReason,
    val recordedAt: LocalDateTime,
    val notified: Boolean,
)

/**
 * What to do with an expected validation when scanning the stuck validations.
 */
enum class ValidationStuckAlertDecision {
    /** Nothing: not stuck, or already alerted */
    NONE,

    /** Posts the event and records it */
    NOTIFY,

    /** Records it, without posting the event: stuck for too long */
    RECORD,
}

/**
 * Rules of the alerts on stuck validations (#2293), as pure functions.
 */
object ValidationStuckAlerts {

    /**
     * A validation which became stuck longer ago than this is recorded without being notified: no flood of
     * events at the first deployment, or after an outage.
     */
    val FRESHNESS: Duration = Duration.ofHours(24)

    /**
     * Decides what to do with an expected validation.
     *
     * The same build and stamp are alerted once: again only when a run or a start of the stamp on the build
     * is newer than the previous record.
     *
     * A validation which became stuck - or whose stamp was last run or started on the build - longer ago than
     * [FRESHNESS] is recorded without being notified.
     *
     * @param now Current time
     * @param expectation Expected validation
     * @param previous Previous record for the same build and stamp, if any
     */
    fun decide(
        now: LocalDateTime,
        expectation: ValidationExpectation,
        previous: ValidationStuckAlert?,
    ): ValidationStuckAlertDecision {
        if (expectation.state != ValidationExpectationState.STUCK) {
            return ValidationStuckAlertDecision.NONE
        }
        if (previous != null) {
            val activity = expectation.lastActivity
            if (activity == null || !activity.isAfter(previous.recordedAt)) {
                return ValidationStuckAlertDecision.NONE
            }
        }
        // Fresh when it became stuck, or was started or run again, within the window: a job re-started
        // on an old build, stuck by the clock of its build, is alerted
        val since = listOfNotNull(expectation.stuckSince, expectation.lastActivity).maxOrNull()
        return if (since != null && since.isBefore(now.minus(FRESHNESS))) {
            ValidationStuckAlertDecision.RECORD
        } else {
            ValidationStuckAlertDecision.NOTIFY
        }
    }

    /**
     * Why a validation is stuck, in plain words.
     */
    fun reason(expectation: ValidationExpectation): String =
        when (expectation.stuckReason) {
            ValidationExpectationStuckReason.MISSED_SCHEDULED_RUNS ->
                "missed ${expectation.missedScheduledRuns ?: ValidationExpectations.MISSED_SCHEDULED_RUNS} scheduled runs since its last run"

            ValidationExpectationStuckReason.SCHEDULED_RUN_MISSED -> {
                val run = expectation.scheduledRun?.let { " of ${it.format(SCHEDULED_RUN_FORMAT)} UTC" } ?: ""
                val limit = expectation.limitMinutes?.let { ", ${duration(it)} allowed" } ?: ""
                "its scheduled run$run never reported$limit"
            }

            else -> {
                val limit = expectation.limitMinutes?.let {
                    val kind = if (expectation.limitFrom == ValidationExpectationLimitFrom.TIMEOUT) {
                        "timeout"
                    } else {
                        "usual duration"
                    }
                    ", over its $kind of ${duration(it)}"
                } ?: ""
                "not reported after ${duration(expectation.elapsedMinutes)}$limit"
            }
        }

    /**
     * A duration in minutes, for humans: `45 min`, `2 h 10 min`, `1 d 2 h`.
     */
    fun duration(minutes: Long): String {
        val days = minutes / (24 * 60)
        val hours = (minutes % (24 * 60)) / 60
        val mins = minutes % 60
        return when {
            days > 0 -> listOfNotNull("$days d", hours.takeIf { it > 0 }?.let { "$it h" }).joinToString(" ")
            hours > 0 -> listOfNotNull("$hours h", mins.takeIf { it > 0 }?.let { "$it min" }).joinToString(" ")
            else -> "$mins min"
        }
    }

    private val SCHEDULED_RUN_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
}
