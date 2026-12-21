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
 */
data class ValidationScheduleProperty(
    @APIDescription("Cron expression of the expected runs: 5 fields (minute, hour, day of month, month, day of week), 6 fields (seconds first) or a macro such as @daily")
    @APILabel("Cron")
    val cron: String,
    @APIDescription("Time zone in which the cron is evaluated, such as Europe/Brussels. UTC by default.")
    @APILabel("Time zone")
    val timeZone: String? = null,
) {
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
    fun validate(): ValidationScheduleProperty = also { schedule() }
}
