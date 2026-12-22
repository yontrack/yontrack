package net.nemerosa.ontrack.extension.general

import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ValidationExpectationsTest {

    private val now: LocalDateTime = LocalDateTime.of(2026, 12, 22, 12, 0)

    @Test
    fun `A stamp required by a promotion and not reported is in flight`() {
        val result = ValidationExpectations.compute(
            now = now,
            builds = listOf(ValidationHistoryBuild(id = 1, creation = now.minusMinutes(10))),
            runs = emptyMap(),
            stamps = listOf(ExpectedStamp(id = 100, requiredBy = listOf("SILVER"))),
        )
        val expectation = result.getValue(1).single()
        assertEquals(100, expectation.validationStampId)
        assertEquals(ValidationExpectationState.IN_FLIGHT, expectation.state)
        assertEquals(listOf("SILVER"), expectation.requiredBy)
        assertEquals(10, expectation.elapsedMinutes)
    }

    /**
     * History of [count] builds, newest last, the newest being created [latestAgeMinutes] ago and the others
     * one hour apart; [ran] tells which builds (by ID, from 1) have a run of stamp 100, reported
     * [durationMinutes] after the creation of their build.
     */
    private fun history(
        count: Int,
        latestAgeMinutes: Long = 10,
        durationMinutes: (Int) -> Long = { 20 },
        ran: (Int) -> Boolean = { it < count },
        stamp: ExpectedStamp = ExpectedStamp(id = 100),
    ): Map<Int, List<ValidationExpectation>> {
        val builds = (1..count).map { id ->
            ValidationHistoryBuild(id, now.minusMinutes(latestAgeMinutes + 60L * (count - id)))
        }
        val runs = mapOf(
            100 to builds.filter { ran(it.id) }.associate { b ->
                b.id to ValidationRunTimes(b.creation.plusMinutes(durationMinutes(b.id)))
            }
        )
        return ValidationExpectations.compute(now, builds, runs, listOf(stamp))
    }

    @Test
    fun `A stamp neither required nor in the history is not expected`() {
        val result = history(count = 1, ran = { false })
        assertTrue(result.isEmpty())
    }

    @Test
    fun `A stamp which ran on all the preceding builds is expected by the history`() {
        val expectation = history(count = 10).getValue(10).single()
        assertEquals(ValidationExpectationState.IN_FLIGHT, expectation.state)
        assertEquals(emptyList(), expectation.requiredBy)
        assertEquals(9, expectation.historyRuns)
        assertEquals(9, expectation.historyBuilds)
    }

    @Test
    fun `A stamp which ran on exactly 80 percent of the last 20 preceding builds is expected`() {
        // Builds 2..21 precede 22; 4 of them (2..5) have no run: 16 / 20
        val result = history(count = 22, ran = { it in 6..21 || it == 1 })
        val expectation = result.getValue(22).single()
        assertEquals(16, expectation.historyRuns)
        assertEquals(20, expectation.historyBuilds)
    }

    @Test
    fun `A stamp which ran on less than 80 percent of the last 20 preceding builds is not expected`() {
        // 15 / 20 - build 1, outside of the 20 preceding builds, does not count
        val result = history(count = 22, ran = { it in 7..21 || it == 1 })
        assertFalse(result.containsKey(22))
    }

    @Test
    fun `Tracking ends when a newer build has a run of the stamp`() {
        // Build 8 has no run, but 9 has one
        val result = history(count = 10, ran = { it != 8 && it != 10 })
        assertFalse(result.containsKey(8))
        assertTrue(result.containsKey(10))
    }

    @Test
    fun `Tracking does not end when a newer build has no run of the stamp`() {
        // Neither 9 nor 10 have a run
        val result = history(count = 10, ran = { it < 9 })
        assertTrue(result.containsKey(9))
        assertTrue(result.containsKey(10))
    }

    @Test
    fun `Stuck beyond 1,5 times the p95 of the durations`() {
        // Durations of 20 min -> limit of 30 min
        val inFlight = history(count = 10, latestAgeMinutes = 30).getValue(10).single()
        assertEquals(ValidationExpectationState.IN_FLIGHT, inFlight.state)
        assertEquals(30, inFlight.limitMinutes)
        assertEquals(9, inFlight.limitBuilds)
        val stuck = history(count = 10, latestAgeMinutes = 31).getValue(10).single()
        assertEquals(ValidationExpectationState.STUCK, stuck.state)
    }

    @Test
    fun `The p95 ignores the slowest of 20 runs`() {
        // 19 runs of 20 min on builds 2..20 and one of 200 min on build 21: the p95 is 20 min
        val expectation = history(count = 22, durationMinutes = { if (it == 21) 200 else 20 }, ran = { it in 2..21 })
            .getValue(22).single()
        assertEquals(30, expectation.limitMinutes)
        assertEquals(20, expectation.limitBuilds)
    }

    @Test
    fun `The learned limit is at least 15 minutes`() {
        val expectation = history(count = 10, durationMinutes = { 2 }, latestAgeMinutes = 14).getValue(10).single()
        assertEquals(15, expectation.limitMinutes)
        assertEquals(ValidationExpectationState.IN_FLIGHT, expectation.state)
    }

    @Test
    fun `No limit and never stuck with fewer than 5 builds`() {
        val expectation = history(count = 5, latestAgeMinutes = 10_000).getValue(5).single()
        assertNull(expectation.limitMinutes)
        assertEquals(4, expectation.limitBuilds)
        assertEquals(ValidationExpectationState.IN_FLIGHT, expectation.state)
    }

    @Test
    fun `A continuous stamp is stuck after 2 missed scheduled runs`() {
        val schedule = ValidationSchedule.parse("*/15 * * * *")
        val builds = listOf(ValidationHistoryBuild(1, now.minusHours(2)))
        fun lastRunAt(minutesAgo: Long) = ValidationExpectations.compute(
            now = now,
            builds = builds,
            runs = mapOf(100 to mapOf(1 to ValidationRunTimes(now.minusHours(2), now.minusMinutes(minutesAgo)))),
            stamps = listOf(ExpectedStamp(id = 100, schedule = schedule)),
        )
        // Last run at 11:44: 11:45 passed, 12:00 passed -> 2 missed
        val stuck = lastRunAt(16).getValue(1).single()
        assertEquals(ValidationExpectationState.STUCK, stuck.state)
        assertEquals(2, stuck.missedScheduledRuns)
        assertEquals(LocalDateTime.of(2026, 12, 22, 11, 45), stuck.nextExpectedRun)
        // Last run at 11:46: only 12:00 passed -> 1 missed
        assertTrue(lastRunAt(14).isEmpty())
    }

    @Test
    fun `A continuous stamp without any run on the build follows the normal rules`() {
        val expectation = history(
            count = 10,
            stamp = ExpectedStamp(id = 100, schedule = ValidationSchedule.parse("*/15 * * * *")),
        ).getValue(10).single()
        assertEquals(ValidationExpectationState.IN_FLIGHT, expectation.state)
        assertNull(expectation.missedScheduledRuns)
    }

    @Test
    fun `A reported stamp without a schedule is never expected`() {
        val result = history(count = 10, ran = { true })
        assertTrue(result.isEmpty())
    }

    @Test
    fun `Only the latest 40 builds are tracked`() {
        val result = history(count = 45, ran = { false }, stamp = ExpectedStamp(id = 100, requiredBy = listOf("SILVER")))
        assertEquals((6..45).toSet(), result.keys)
    }
}
