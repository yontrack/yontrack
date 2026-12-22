package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.model.exceptions.InputException
import org.springframework.scheduling.support.CronExpression
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Schedule of a validation stamp (#2278): when its runs are expected.
 *
 * The cron is either a 5-field Unix cron (`*&#47;15 * * * *`, as written in CI tools), a 6-field
 * Spring cron (seconds first), or a Spring macro (`@hourly`, `@daily`...). The two forms are told
 * apart by their number of fields; a 5-field cron fires at second 0. Both are read with the rules of
 * Spring: a cron restricting both the day of the month and the day of the week fires when BOTH match,
 * where Unix cron fires when either does.
 *
 * Times are the ones of Ontrack, [LocalDateTime] in UTC; the cron is evaluated in [zone].
 */
class ValidationSchedule private constructor(
    val cron: String,
    val zone: ZoneId,
    private val expression: CronExpression,
    /**
     * The cron as 6 Spring fields, `null` for a macro
     */
    private val fields: List<String>?,
) {

    companion object {

        /**
         * Parses and validates a schedule.
         *
         * @param cron Cron expression
         * @param timeZone IANA time zone ID, UTC when `null` or blank
         * @throws ValidationScheduleCronException When the cron is not valid
         * @throws ValidationScheduleTimeZoneException When the time zone is not valid
         */
        fun parse(cron: String, timeZone: String? = null): ValidationSchedule {
            val zone = parseZone(timeZone)
            val trimmed = cron.trim()
            val fields: List<String>? = if (trimmed.startsWith("@")) {
                null
            } else {
                val tokens = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
                when (tokens.size) {
                    5 -> listOf("0") + tokens
                    6 -> tokens
                    else -> throw ValidationScheduleCronException(cron)
                }
            }
            val expression = try {
                CronExpression.parse(fields?.joinToString(" ") ?: trimmed)
            } catch (_: IllegalArgumentException) {
                throw ValidationScheduleCronException(cron)
            }
            return ValidationSchedule(trimmed, zone, expression, fields)
        }

        private fun parseZone(timeZone: String?): ZoneId =
            if (timeZone.isNullOrBlank()) {
                ZoneOffset.UTC
            } else {
                try {
                    ZoneId.of(timeZone.trim())
                } catch (_: DateTimeException) {
                    throw ValidationScheduleTimeZoneException(timeZone)
                }
            }

        private val WEEKDAYS = mapOf(
            "0" to "Sunday", "7" to "Sunday", "SUN" to "Sunday",
            "1" to "Monday", "MON" to "Monday",
            "2" to "Tuesday", "TUE" to "Tuesday",
            "3" to "Wednesday", "WED" to "Wednesday",
            "4" to "Thursday", "THU" to "Thursday",
            "5" to "Friday", "FRI" to "Friday",
            "6" to "Saturday", "SAT" to "Saturday",
        )

        private val NUMBER = Regex("\\d+")
        private val EVERY_N = Regex("\\*/(\\d+)")
    }

    /**
     * ID of the time zone, `UTC` by default
     */
    val timeZone: String get() = if (zone == ZoneOffset.UTC) "UTC" else zone.id

    /**
     * First fire time of the cron strictly after [time].
     *
     * @param time Time in UTC
     * @return Time in UTC, `null` if the cron never fires again
     */
    fun nextAfter(time: LocalDateTime): LocalDateTime? =
        expression.next(time.atZone(ZoneOffset.UTC).withZoneSameInstant(zone))
            ?.withZoneSameInstant(ZoneOffset.UTC)
            ?.toLocalDateTime()

    /**
     * Readable form of the cron for the common shapes (every N minutes or hours, every day, weekday
     * or day of the week at a time), the cron itself otherwise.
     */
    val description: String by lazy { describe() ?: cron }

    private fun describe(): String? {
        val actualFields = fields ?: macroFields() ?: return null
        val (seconds, minutes, hours, dayOfMonth, month, dayOfWeek) = actualFields
        if (seconds != "0" || dayOfMonth != "*" || month != "*") return null
        // Every minute, every N minutes
        if (hours == "*" && dayOfWeek == "*") {
            everyN(minutes)?.let { n ->
                return if (n == 1) "Every minute" else "Every $n minutes"
            }
        }
        // Every hour, every N hours
        if (minutes == "0" && dayOfWeek == "*") {
            everyN(hours)?.let { n ->
                return if (n == 1) "Every hour" else "Every $n hours"
            }
        }
        // At a given time of the day
        if (minutes.matches(NUMBER) && hours.matches(NUMBER)) {
            val time = "%02d:%02d (%s)".format(hours.toInt(), minutes.toInt(), timeZone)
            val upperDayOfWeek = dayOfWeek.uppercase()
            return when {
                dayOfWeek == "*" -> "Every day at $time"
                upperDayOfWeek == "1-5" || upperDayOfWeek == "MON-FRI" -> "Every weekday at $time"
                else -> WEEKDAYS[upperDayOfWeek]?.let { "Every $it at $time" }
            }
        }
        return null
    }

    /**
     * Number of units of a field which is `*` or `*&#47;N`, `null` otherwise
     */
    private fun everyN(field: String): Int? =
        if (field == "*") {
            1
        } else {
            EVERY_N.matchEntire(field)?.groupValues?.get(1)?.toInt()
        }

    private fun macroFields(): List<String>? = when (cron) {
        "@hourly" -> listOf("0", "0", "*", "*", "*", "*")
        "@daily", "@midnight" -> listOf("0", "0", "0", "*", "*", "*")
        "@weekly" -> listOf("0", "0", "0", "*", "*", "0")
        else -> null
    }

    private operator fun <T> List<T>.component6(): T = this[5]
}

class ValidationScheduleCronException(cron: String) : InputException(
    "\"$cron\" is not a valid cron expression for a validation schedule. " +
            "Use 5 fields (minute, hour, day of month, month, day of week), 6 fields (seconds first) or a macro such as @daily."
)

class ValidationScheduleTimeZoneException(timeZone: String) : InputException(
    "\"$timeZone\" is not a valid time zone for a validation schedule. Use an ID such as Europe/Brussels or UTC."
)

class ValidationScheduleRunsOnException(runsOn: String) : InputException(
    "\"$runsOn\" is not a valid value for the builds a validation schedule runs on. Use SAME_BUILD or LATEST_BUILD."
)

class ValidationScheduleTriggerUrlException(triggerUrl: String) : InputException(
    "\"$triggerUrl\" is not a valid trigger URL for a validation schedule. Use an http:// or https:// link."
)
