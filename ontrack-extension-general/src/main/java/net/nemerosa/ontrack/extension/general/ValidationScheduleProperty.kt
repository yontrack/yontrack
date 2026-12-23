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
 * @property runsOn Which build each scheduled run validates (#2284) - the build under test by default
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
    @APIDescription("Which build each scheduled run validates: SAME_BUILD (the build under test, by default, such as a soak test on the canary - Yontrack follows the runs when they move to a newer build) or LATEST_BUILD (the latest build of the branch when the run starts, such as a nightly job - the builds in between are superseded)")
    @APILabel("Runs on")
    val runsOn: ValidationScheduleRunsOn? = null,
    @APIDescription("Optional link to the CI job running the validation, shown on the branch page as \"Open the job\" to start a run before the next scheduled one - for LATEST_BUILD")
    @APILabel("Trigger URL")
    val triggerUrl: String? = null,
    @APIDescription("Optional command to start a run by hand, shown on the branch page with a copy button - for LATEST_BUILD")
    @APILabel("Trigger text")
    val triggerText: String? = null,
) {
    /**
     * Which build each scheduled run validates, the build under test when not set.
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
    @APIDescription("The build under test, such as a soak test every 15 minutes on the canary (#2278): the job posts each run to the build it tests, and Yontrack follows the runs when they move to a newer build")
    SAME_BUILD,

    @APIDescription("The latest build of the branch when the run starts, such as a nightly job: the builds in between are superseded")
    LATEST_BUILD,
}
