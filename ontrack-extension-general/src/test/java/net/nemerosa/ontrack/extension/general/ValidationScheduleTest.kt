package net.nemerosa.ontrack.extension.general

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.LocalDateTime
import kotlin.test.assertEquals

class ValidationScheduleTest {

    private fun utc(text: String) = LocalDateTime.parse(text)

    @Test
    fun `A 5-field cron gives the next fire time after a time`() {
        val schedule = ValidationSchedule.parse("*/15 * * * *")
        // A run created at 14:16 for the 14:15 fire expects the next one at 14:30
        assertEquals(utc("2026-12-21T14:30:00"), schedule.nextAfter(utc("2026-12-21T14:16:12")))
    }

    @Test
    fun `A 6-field Spring cron is accepted`() {
        val schedule = ValidationSchedule.parse("30 0 2 * * *")
        assertEquals(utc("2026-12-22T02:00:30"), schedule.nextAfter(utc("2026-12-21T14:16:12")))
    }

    @Test
    fun `A macro is accepted`() {
        val schedule = ValidationSchedule.parse("@daily")
        assertEquals(utc("2026-12-22T00:00:00"), schedule.nextAfter(utc("2026-12-21T14:16:12")))
    }

    @Test
    fun `The cron is evaluated in its time zone`() {
        // 02:00 in Brussels is 01:00 UTC in winter
        val schedule = ValidationSchedule.parse("0 2 * * *", "Europe/Brussels")
        assertEquals(utc("2026-12-22T01:00:00"), schedule.nextAfter(utc("2026-12-21T14:16:12")))
    }

    @ParameterizedTest
    @CsvSource(
        "''",
        "not a cron",
        "* * * *",
        "H/15 * * * *",
        "61 * * * *",
        "* * * * * * *",
    )
    fun `An invalid cron is rejected`(cron: String) {
        assertThrows<ValidationScheduleCronException> {
            ValidationSchedule.parse(cron)
        }
    }

    @Test
    fun `An invalid time zone is rejected`() {
        assertThrows<ValidationScheduleTimeZoneException> {
            ValidationSchedule.parse("*/15 * * * *", "Europe/Atlantis")
        }
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "* * * * *          |                 | Every minute",
            "*/1 * * * *        |                 | Every minute",
            "*/15 * * * *       |                 | Every 15 minutes",
            "0 * * * * *        |                 | Every minute",
            "0 */15 * * * *     |                 | Every 15 minutes",
            "0 * * * *          |                 | Every hour",
            "@hourly            |                 | Every hour",
            "0 */2 * * *        |                 | Every 2 hours",
            "0 2 * * *          |                 | Every day at 02:00 (UTC)",
            "30 14 * * *        | Europe/Brussels | Every day at 14:30 (Europe/Brussels)",
            "@daily             |                 | Every day at 00:00 (UTC)",
            "@midnight          |                 | Every day at 00:00 (UTC)",
            "0 2 * * 1-5        |                 | Every weekday at 02:00 (UTC)",
            "0 2 * * MON-FRI    |                 | Every weekday at 02:00 (UTC)",
            "0 2 * * 1          |                 | Every Monday at 02:00 (UTC)",
            "0 2 * * SUN        |                 | Every Sunday at 02:00 (UTC)",
            "0 2 * * 0          |                 | Every Sunday at 02:00 (UTC)",
            "0 2 * * 7          |                 | Every Sunday at 02:00 (UTC)",
            "@weekly            |                 | Every Sunday at 00:00 (UTC)",
            "15 2 1 * *         |                 | 15 2 1 * *",
            "30 0 2 * * *       |                 | 30 0 2 * * *",
            "@monthly           |                 | @monthly",
        ]
    )
    fun `Readable description`(cron: String, timeZone: String?, expected: String) {
        assertEquals(expected, ValidationSchedule.parse(cron.trim(), timeZone?.trim()).description)
    }
}

class ValidationSchedulePropertyTriggerTest {

    @Test
    fun `An http or https trigger URL is accepted`() {
        ValidationScheduleProperty(cron = "0 2 * * *", triggerUrl = "https://ci.example.com/nightly").validate()
        ValidationScheduleProperty(cron = "0 2 * * *", triggerUrl = "http://ci.example.com/nightly").validate()
        ValidationScheduleProperty(cron = "0 2 * * *", triggerUrl = null).validate()
    }

    @Test
    fun `A trigger URL which is not an http link is rejected`() {
        kotlin.test.assertFailsWith<ValidationScheduleTriggerUrlException> {
            ValidationScheduleProperty(cron = "0 2 * * *", triggerUrl = "javascript:alert(1)").validate()
        }
    }
}
