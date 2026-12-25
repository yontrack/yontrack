package net.nemerosa.ontrack.extension.general

import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * An explicit timeout on a validation stamp, overriding the learned limits (#2292).
 */
class TimeoutValidationExpectationsTest {

    private val now: LocalDateTime = LocalDateTime.of(2026, 12, 22, 12, 0)

    private fun compute(
        builds: List<ValidationHistoryBuild>,
        runs: Map<Int, ValidationRunTimes> = emptyMap(),
        starts: Map<Int, ValidationStartTime> = emptyMap(),
        stamp: ExpectedStamp,
    ) = ValidationExpectations.compute(
        now = now,
        builds = builds,
        runs = mapOf(100 to runs),
        stamps = listOf(stamp),
        starts = mapOf(100 to starts),
    )

    private fun single(
        ageMinutes: Long,
        stamp: ExpectedStamp,
        starts: Map<Int, ValidationStartTime> = emptyMap(),
    ) = compute(
        builds = listOf(ValidationHistoryBuild(1, now.minusMinutes(ageMinutes))),
        starts = starts,
        stamp = stamp,
    ).getValue(1).single()

    /**
     * [count] builds one hour apart, the newest created [latestAgeMinutes] ago; every build but the newest has a
     * run 20 min after its creation - a learned limit of 30 min.
     */
    private fun history(count: Int, latestAgeMinutes: Long, stamp: ExpectedStamp): ValidationExpectation {
        val builds = (1..count).map { id ->
            ValidationHistoryBuild(id, now.minusMinutes(latestAgeMinutes + 60L * (count - id)))
        }
        val runs = builds.dropLast(1).associate { b -> b.id to ValidationRunTimes(b.creation.plusMinutes(20)) }
        return compute(builds, runs, stamp = stamp).getValue(count).single()
    }

    @Test
    fun `A timeout gives a limit to a stamp without any history`() {
        val stamp = ExpectedStamp(id = 100, requiredBy = listOf("SILVER"), timeoutMinutes = 10)
        val waiting = single(10, stamp)
        assertEquals(ValidationExpectationState.WAITING, waiting.state)
        assertEquals(10, waiting.limitMinutes)
        assertEquals(ValidationExpectationLimitFrom.TIMEOUT, waiting.limitFrom)
        val stuck = single(11, stamp)
        assertEquals(ValidationExpectationState.STUCK, stuck.state)
        assertEquals(ValidationExpectationStuckReason.LIMIT, stuck.stuckReason)
    }

    @Test
    fun `A timeout overrides the learned limit`() {
        // Learned limit of 30 min, which a timeout of 60 min replaces
        val stamp = ExpectedStamp(id = 100, timeoutMinutes = 60)
        val waiting = history(10, latestAgeMinutes = 40, stamp = stamp)
        assertEquals(ValidationExpectationState.WAITING, waiting.state)
        assertEquals(60, waiting.limitMinutes)
        assertEquals(ValidationExpectationLimitFrom.TIMEOUT, waiting.limitFrom)
        // And a shorter one
        val stuck = history(10, latestAgeMinutes = 21, stamp = ExpectedStamp(id = 100, timeoutMinutes = 20))
        assertEquals(ValidationExpectationState.STUCK, stuck.state)
    }

    @Test
    fun `A timeout has no floor`() {
        val stuck = single(6, ExpectedStamp(id = 100, requiredBy = listOf("SILVER"), timeoutMinutes = 5))
        assertEquals(ValidationExpectationState.STUCK, stuck.state)
        assertEquals(5, stuck.limitMinutes)
    }

    @Test
    fun `A timeout counts from the start without any started history`() {
        val stamp = ExpectedStamp(id = 100, timeoutMinutes = 10)
        fun startedAgo(minutes: Long) = single(
            ageMinutes = 120,
            stamp = stamp,
            starts = mapOf(1 to ValidationStartTime(now.minusMinutes(minutes))),
        )
        val running = startedAgo(10)
        assertEquals(ValidationExpectationState.RUNNING, running.state)
        assertEquals(10, running.elapsedMinutes)
        assertEquals(ValidationExpectationLimitFrom.TIMEOUT, running.limitFrom)
        assertEquals(ValidationExpectationState.STUCK, startedAgo(11).state)
    }

    @Test
    fun `A re-run gets the timeout`() {
        val stuck = compute(
            builds = listOf(ValidationHistoryBuild(1, now.minusDays(2))),
            runs = mapOf(1 to ValidationRunTimes(now.minusDays(1))),
            starts = mapOf(1 to ValidationStartTime(now.minusMinutes(11))),
            stamp = ExpectedStamp(id = 100, timeoutMinutes = 10),
        ).getValue(1).single()
        assertEquals(ValidationExpectationState.STUCK, stuck.state)
        assertTrue(stuck.rerun)
        assertEquals(11, stuck.elapsedMinutes)
        assertEquals(10, stuck.limitMinutes)
    }

    @Test
    fun `A timeout does not make a validation expected`() {
        val result = compute(
            builds = listOf(ValidationHistoryBuild(1, now.minusDays(1))),
            stamp = ExpectedStamp(id = 100, timeoutMinutes = 10),
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun `A continuous stamp without any run on the build gets the timeout`() {
        val stuck = single(
            ageMinutes = 11,
            stamp = ExpectedStamp(
                id = 100,
                requiredBy = listOf("SILVER"),
                schedule = ValidationSchedule.parse("*/15 * * * *"),
                timeoutMinutes = 10,
            ),
        )
        assertEquals(ValidationExpectationState.STUCK, stuck.state)
        assertEquals(ValidationExpectationStuckReason.LIMIT, stuck.stuckReason)
    }

    @Test
    fun `A continuous stamp which ran is stuck by its missed runs, and its started re-run by the timeout`() {
        val stamp = ExpectedStamp(id = 100, schedule = ValidationSchedule.parse("*/15 * * * *"), timeoutMinutes = 10)
        val build = ValidationHistoryBuild(1, now.minusHours(2))
        // Reported 14 min ago, long after the timeout of the build: only the missed runs count
        val reported = compute(
            builds = listOf(build),
            runs = mapOf(1 to ValidationRunTimes(now.minusHours(2), now.minusMinutes(14))),
            stamp = stamp,
        )
        assertTrue(reported.isEmpty())
        fun startedAgo(minutes: Long) = compute(
            builds = listOf(build),
            runs = mapOf(1 to ValidationRunTimes(now.minusHours(2), now.minusMinutes(14))),
            starts = mapOf(1 to ValidationStartTime(now.minusMinutes(minutes))),
            stamp = stamp,
        ).getValue(1).single()
        assertEquals(ValidationExpectationState.RUNNING, startedAgo(10).state)
        val stuck = startedAgo(11)
        assertEquals(ValidationExpectationState.STUCK, stuck.state)
        assertEquals(ValidationExpectationStuckReason.LIMIT, stuck.stuckReason)
        assertEquals(10, stuck.limitMinutes)
    }

    @Test
    fun `A continuous stamp which missed its runs is stuck by them despite the timeout`() {
        val stuck = compute(
            builds = listOf(ValidationHistoryBuild(1, now.minusHours(2))),
            runs = mapOf(1 to ValidationRunTimes(now.minusHours(2), now.minusMinutes(16))),
            stamp = ExpectedStamp(id = 100, schedule = ValidationSchedule.parse("*/15 * * * *"), timeoutMinutes = 600),
        ).getValue(1).single()
        assertEquals(ValidationExpectationStuckReason.MISSED_SCHEDULED_RUNS, stuck.stuckReason)
    }

    @Test
    fun `A timeout replaces the late limit of a stamp scheduled on the latest build`() {
        val nightly = ExpectedStamp(
            id = 100,
            schedule = ValidationSchedule.parse("0 2 * * *"),
            runsOn = ValidationScheduleRunsOn.LATEST_BUILD,
        )
        // Created yesterday at 23:00, scheduled at 02:00: 600 min ago - without any history, late after the
        // next fire time only
        val build = listOf(ValidationHistoryBuild(1, now.minusDays(1).withHour(23)))
        val withoutTimeout = compute(build, stamp = nightly).getValue(1).single()
        assertEquals(ValidationExpectationState.SCHEDULED, withoutTimeout.state)
        assertNull(withoutTimeout.limitFrom)
        val late = compute(build, stamp = nightly.copy(timeoutMinutes = 599)).getValue(1).single()
        assertEquals(ValidationExpectationState.STUCK, late.state)
        assertEquals(ValidationExpectationStuckReason.SCHEDULED_RUN_MISSED, late.stuckReason)
        assertEquals(599, late.limitMinutes)
        assertEquals(ValidationExpectationLimitFrom.TIMEOUT, late.limitFrom)
        val scheduled = compute(build, stamp = nightly.copy(timeoutMinutes = 600)).getValue(1).single()
        assertEquals(ValidationExpectationState.SCHEDULED, scheduled.state)
        assertEquals(600, scheduled.limitMinutes)
    }
}
