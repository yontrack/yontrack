package net.nemerosa.ontrack.job

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.TimeUnit

class ScheduleTest {

    @Test
    fun display_manual() {
        assertEquals("Manually", Schedule.everyMinutes(0).periodText)
    }

    @Test
    fun display_one_minute() {
        assertEquals("Every minute", Schedule.everyMinutes(1).periodText)
    }

    @Test
    fun display_several_minute() {
        assertEquals("Every 10 minutes", Schedule.everyMinutes(10).periodText)
    }

    @Test
    fun initial_delay_as_a_duration_in_the_unit_of_the_schedule() {
        val schedule = Schedule.EVERY_WEEK.after(Duration.ofDays(7))
        assertEquals(7L, schedule.initialPeriod)
        assertEquals(7L, schedule.period)
        assertEquals(TimeUnit.DAYS, schedule.unit)
    }

}
