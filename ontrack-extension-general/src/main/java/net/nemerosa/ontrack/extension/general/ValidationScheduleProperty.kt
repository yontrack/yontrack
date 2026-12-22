package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.common.api.APIDescription
import net.nemerosa.ontrack.model.annotations.APILabel

/**
 * Schedule of the runs of a validation stamp (#2278), for example a soak test running every 15 minutes
 * against the same build. Validated by [validate] where it comes from a client - not in Jackson,
 * which would wrap the readable error, and not on reading a stored value.
 *
 * @property cron Cron expression: 5 fields (Unix), 6 fields (Spring, seconds first) or a macro such as `@daily`
 * @property timeZone IANA time zone ID in which the cron is evaluated, UTC by default
 * @property runsOn Which build each scheduled run validates (#2284) - the same build by default
 * @property triggerUrl Link to the job running the validation, to trigger it by hand (#2284)
 * @property triggerText How to trigger the validation by hand, such as a command (#2284)
 */
data class ValidationScheduleProperty(
    @APIDescription("Cron expression of the expected runs: 5 fields (minute, hour, day of month, month, day of week), 6 fields (seconds first) or a macro such as @daily")
    @APILabel("Cron")
    val cron: String,
    @APIDescription("Time zone in which the cron is evaluated, such as Europe/Brussels. UTC by default.")
    @APILabel("Time zone")
    val timeZone: String? = null,
    @APIDescription("Which build each scheduled run validates: SAME_BUILD (again and again, by default) or LATEST_BUILD (the latest build of the branch at the time of the run, such as a nightly job)")
    @APILabel("Runs on")
    val runsOn: ValidationScheduleRunsOn? = null,
    @APIDescription("Link to the job running the validation, to trigger it by hand - for LATEST_BUILD")
    @APILabel("Trigger URL")
    val triggerUrl: String? = null,
    @APIDescription("How to trigger the validation by hand, such as a command - for LATEST_BUILD")
    @APILabel("Trigger text")
    val triggerText: String? = null,
) {
    /**
     * Which build each scheduled run validates, the same build when not set.
     */
    fun effectiveRunsOn(): ValidationScheduleRunsOn = runsOn ?: ValidationScheduleRunsOn.SAME_BUILD

    /**
     * Parsed schedule
     *
     * @throws ValidationScheduleCronException When the cron is not valid
     * @throws ValidationScheduleTimeZoneException When the time zone is not valid
     */
    fun schedule(): ValidationSchedule = ValidationSchedule.parse(cron, timeZone)

    /**
     * Checks the cron and the time zone, and returns this property.
     */
    fun validate(): ValidationScheduleProperty = also {
        schedule()
        if (!triggerUrl.isNullOrBlank() && !TRIGGER_URL.matches(triggerUrl)) {
            throw ValidationScheduleTriggerUrlException(triggerUrl)
        }
    }

    private companion object {
        private val TRIGGER_URL = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE)
    }
}

/**
 * Which build each run of a validation schedule validates (#2284).
 */
@APIDescription("Which build each scheduled run of a validation stamp validates")
enum class ValidationScheduleRunsOn {
    @APIDescription("The same build, again and again, such as a soak test every 15 minutes (#2278)")
    SAME_BUILD,

    @APIDescription("The latest build of the branch at the time of the run, such as a nightly job")
    LATEST_BUILD,
}
