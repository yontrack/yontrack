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
        assertEquals(ValidationExpectationState.WAITING, expectation.state)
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
        assertEquals(ValidationExpectationState.WAITING, expectation.state)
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
    fun `Tracking ends when a newer build has a run of the stamp - the build is superseded (#2294)`() {
        // Build 8 has no run, but 9 has one
        val result = history(count = 10, ran = { it != 8 && it != 10 })
        val superseded = result.getValue(8).single()
        assertEquals(ValidationExpectationState.SUPERSEDED, superseded.state)
        assertEquals(9, superseded.supersededByBuildId)
        assertEquals("9", superseded.supersededByBuildName)
        // Why it was expected
        assertEquals(emptyList(), superseded.requiredBy)
        assertEquals(7, superseded.historyRuns)
        assertEquals(7, superseded.historyBuilds)
        assertNull(superseded.stuckReason)
        assertEquals(ValidationExpectationState.WAITING, result.getValue(10).single().state)
    }

    @Test
    fun `A superseded build names the nearest newer build with a run (#2294)`() {
        // Builds 7 and 8 have no run, 9 and 10 have one
        val result = history(count = 10, ran = { it != 7 && it != 8 })
        assertEquals(9, result.getValue(7).single().supersededByBuildId)
        assertEquals(9, result.getValue(8).single().supersededByBuildId)
    }

    @Test
    fun `A stamp required by a promotion is superseded when a newer build has a run (#2294)`() {
        val builds = listOf(
            ValidationHistoryBuild(1, now.minusHours(2)),
            ValidationHistoryBuild(2, now.minusHours(1)),
        )
        val result = ValidationExpectations.compute(
            now = now,
            builds = builds,
            runs = mapOf(100 to mapOf(2 to ValidationRunTimes(now.minusMinutes(30)))),
            stamps = listOf(ExpectedStamp(id = 100, requiredBy = listOf("SILVER"))),
        )
        val superseded = result.getValue(1).single()
        assertEquals(ValidationExpectationState.SUPERSEDED, superseded.state)
        assertEquals(listOf("SILVER"), superseded.requiredBy)
        assertEquals(2, superseded.supersededByBuildId)
        assertFalse(result.containsKey(2))
    }

    @Test
    fun `A build with a run of the stamp is never superseded (#2294)`() {
        // Build 8 has a run, and so has build 9
        val result = history(count = 10, ran = { it != 10 })
        assertFalse(result.containsKey(8))
    }

    @Test
    fun `A stamp which was not expected is not superseded (#2294)`() {
        // Only build 10 has a run: none of the older builds expected it
        val result = history(count = 10, ran = { it == 10 })
        assertTrue(result.isEmpty())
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
        assertEquals(ValidationExpectationState.WAITING, inFlight.state)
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
        assertEquals(ValidationExpectationState.WAITING, expectation.state)
    }

    @Test
    fun `No limit and never stuck with fewer than 5 builds`() {
        val expectation = history(count = 5, latestAgeMinutes = 10_000).getValue(5).single()
        assertNull(expectation.limitMinutes)
        assertEquals(4, expectation.limitBuilds)
        assertEquals(ValidationExpectationState.WAITING, expectation.state)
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
        assertEquals(ValidationExpectationState.WAITING, expectation.state)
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

/**
 * Validations reported as started by their pipelines (#2291).
 */
class StartedValidationExpectationsTest {

    private val now: LocalDateTime = LocalDateTime.of(2026, 12, 22, 12, 0)

    private fun compute(
        builds: List<ValidationHistoryBuild>,
        runs: Map<Int, ValidationRunTimes> = emptyMap(),
        starts: Map<Int, ValidationStartTime> = emptyMap(),
        stamp: ExpectedStamp = ExpectedStamp(id = 100),
    ) = ValidationExpectations.compute(
        now = now,
        builds = builds,
        runs = mapOf(100 to runs),
        stamps = listOf(stamp),
        starts = mapOf(100 to starts),
    )

    /**
     * [count] builds one hour apart, the newest created [latestAgeMinutes] ago; every build but the newest is
     * started [queueMinutes] after its creation and reports [durationMinutes] after its start.
     */
    private fun history(
        count: Int,
        latestAgeMinutes: Long = 60,
        queueMinutes: Long = 30,
        durationMinutes: Long = 20,
        startedBuilds: (Int) -> Boolean = { true },
        latestStartAgeMinutes: Long? = 5,
    ): Map<Int, List<ValidationExpectation>> {
        val builds = (1..count).map { id ->
            ValidationHistoryBuild(id, now.minusMinutes(latestAgeMinutes + 60L * (count - id)))
        }
        val previous = builds.dropLast(1)
        val runs = previous.associate { b ->
            b.id to ValidationRunTimes(b.creation.plusMinutes(queueMinutes + durationMinutes))
        }
        val starts = previous.filter { startedBuilds(it.id) }.associate { b ->
            b.id to ValidationStartTime(b.creation.plusMinutes(queueMinutes))
        } + listOfNotNull(latestStartAgeMinutes?.let { count to ValidationStartTime(now.minusMinutes(it)) })
        return compute(builds, runs, starts)
    }

    @Test
    fun `A started stamp which has not reported is running`() {
        val build = ValidationHistoryBuild(id = 1, creation = now.minusMinutes(10))
        val expectation = compute(
            builds = listOf(build),
            starts = mapOf(1 to ValidationStartTime(now.minusMinutes(4), url = "https://ci/run/1")),
        ).getValue(1).single()
        assertEquals(ValidationExpectationState.RUNNING, expectation.state)
        assertEquals(now.minusMinutes(4), expectation.startedAt)
        assertEquals("https://ci/run/1", expectation.startUrl)
        // Neither required nor expected by the history: the start alone makes it expected
        assertEquals(emptyList(), expectation.requiredBy)
        assertEquals(0, expectation.historyRuns)
        // Not enough started builds: the clock and the limit come from the creation of the build
        assertEquals(ValidationExpectationLimitFrom.BUILD, expectation.limitFrom)
        assertEquals(10, expectation.elapsedMinutes)
    }

    @Test
    fun `An expected stamp without any start is waiting`() {
        val expectation = compute(
            builds = listOf(ValidationHistoryBuild(id = 1, creation = now.minusMinutes(10))),
            stamp = ExpectedStamp(id = 100, requiredBy = listOf("SILVER")),
        ).getValue(1).single()
        assertEquals(ValidationExpectationState.WAITING, expectation.state)
        assertNull(expectation.startedAt)
        assertEquals(10, expectation.elapsedMinutes)
    }

    @Test
    fun `A start older than the run of the build is reported`() {
        val build = ValidationHistoryBuild(id = 1, creation = now.minusMinutes(30))
        val result = compute(
            builds = listOf(build),
            runs = mapOf(1 to ValidationRunTimes(now.minusMinutes(10))),
            starts = mapOf(1 to ValidationStartTime(now.minusMinutes(20))),
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun `The limit of a started stamp is learned from its starts`() {
        // 20 min between start and run -> limit of 30 min from the start
        val running = history(count = 10, latestStartAgeMinutes = 30).getValue(10).single()
        assertEquals(ValidationExpectationState.RUNNING, running.state)
        assertEquals(ValidationExpectationLimitFrom.START, running.limitFrom)
        assertEquals(30, running.limitMinutes)
        assertEquals(9, running.limitBuilds)
        assertEquals(30, running.elapsedMinutes)
        val stuck = history(count = 10, latestStartAgeMinutes = 31).getValue(10).single()
        assertEquals(ValidationExpectationState.STUCK, stuck.state)
        assertEquals(ValidationExpectationStuckReason.LIMIT, stuck.stuckReason)
        assertEquals(now.minusMinutes(31), stuck.startedAt)
    }

    @Test
    fun `With fewer than 5 started builds, the limit and the clock come from the creation of the build`() {
        // 4 started builds; from the creation of the builds, 50 min -> limit of 75 min
        val expectation = history(count = 10, latestAgeMinutes = 60, startedBuilds = { it > 5 })
            .getValue(10).single()
        assertEquals(ValidationExpectationState.RUNNING, expectation.state)
        assertEquals(ValidationExpectationLimitFrom.BUILD, expectation.limitFrom)
        assertEquals(75, expectation.limitMinutes)
        assertEquals(60, expectation.elapsedMinutes)
        val stuck = history(count = 10, latestAgeMinutes = 76, startedBuilds = { it > 5 }).getValue(10).single()
        assertEquals(ValidationExpectationState.STUCK, stuck.state)
    }

    @Test
    fun `A waiting stamp keeps the limit from the creation of the build`() {
        val expectation = history(count = 10, latestStartAgeMinutes = null).getValue(10).single()
        assertEquals(ValidationExpectationState.WAITING, expectation.state)
        assertEquals(ValidationExpectationLimitFrom.BUILD, expectation.limitFrom)
        assertEquals(75, expectation.limitMinutes)
    }

    @Test
    fun `A start newer than the run of the build is a re-run`() {
        val builds = (1..10).map { ValidationHistoryBuild(it, now.minusMinutes(60L * (11 - it))) }
        // 20 min between start and run on builds 1..9
        val runs = builds.associate { b ->
            b.id to ValidationRunTimes(b.creation.plusMinutes(20))
        }
        val starts = builds.dropLast(1).associate { b -> b.id to ValidationStartTime(b.creation) } +
                (10 to ValidationStartTime(now.minusMinutes(25)))
        val expectation = compute(builds, runs, starts).getValue(10).single()
        assertEquals(ValidationExpectationState.RUNNING, expectation.state)
        assertTrue(expectation.rerun)
        assertEquals(25, expectation.elapsedMinutes)
        assertEquals(ValidationExpectationLimitFrom.START, expectation.limitFrom)
        // Re-run beyond its limit of 30 min
        val stuck = compute(builds, runs, starts + (10 to ValidationStartTime(now.minusMinutes(31))))
            .getValue(10).single()
        assertEquals(ValidationExpectationState.STUCK, stuck.state)
        assertTrue(stuck.rerun)
    }

    @Test
    fun `A re-run without enough started builds keeps its clock from its start`() {
        val build = ValidationHistoryBuild(id = 1, creation = now.minusDays(2))
        val expectation = compute(
            builds = listOf(build),
            runs = mapOf(1 to ValidationRunTimes(now.minusDays(1))),
            starts = mapOf(1 to ValidationStartTime(now.minusMinutes(5))),
        ).getValue(1).single()
        assertEquals(ValidationExpectationState.RUNNING, expectation.state)
        assertTrue(expectation.rerun)
        assertEquals(5, expectation.elapsedMinutes)
        assertNull(expectation.limitMinutes)
    }

    @Test
    fun `A started continuous stamp which already ran is running, and stuck only by its missed runs`() {
        val schedule = ValidationSchedule.parse("*/15 * * * *")
        val build = ValidationHistoryBuild(id = 1, creation = now.minusHours(2))
        fun compute(lastRunMinutesAgo: Long) = compute(
            builds = listOf(build),
            runs = mapOf(1 to ValidationRunTimes(now.minusHours(2), now.minusMinutes(lastRunMinutesAgo))),
            starts = mapOf(1 to ValidationStartTime(now.minusMinutes(3))),
            stamp = ExpectedStamp(id = 100, schedule = schedule),
        ).getValue(1).single()
        assertEquals(ValidationExpectationState.RUNNING, compute(14).state)
        val stuck = compute(16)
        assertEquals(ValidationExpectationState.STUCK, stuck.state)
        assertEquals(ValidationExpectationStuckReason.MISSED_SCHEDULED_RUNS, stuck.stuckReason)
    }

    @Test
    fun `A start does not prevent the end of tracking`() {
        val builds = listOf(
            ValidationHistoryBuild(1, now.minusHours(2)),
            ValidationHistoryBuild(2, now.minusHours(1)),
        )
        val result = compute(
            builds = builds,
            runs = mapOf(2 to ValidationRunTimes(now.minusMinutes(30))),
            starts = mapOf(1 to ValidationStartTime(now.minusHours(1))),
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun `A started stamp required by a promotion is superseded when a newer build has a run (#2294)`() {
        val builds = listOf(
            ValidationHistoryBuild(1, now.minusHours(2)),
            ValidationHistoryBuild(2, now.minusHours(1)),
        )
        val result = compute(
            builds = builds,
            runs = mapOf(2 to ValidationRunTimes(now.minusMinutes(30))),
            starts = mapOf(1 to ValidationStartTime(now.minusHours(1))),
            stamp = ExpectedStamp(id = 100, requiredBy = listOf("SILVER")),
        )
        val superseded = result.getValue(1).single()
        assertEquals(ValidationExpectationState.SUPERSEDED, superseded.state)
        assertNull(superseded.startedAt)
    }
}

/**
 * Validations which only run on a schedule, on the latest build of the branch (#2284).
 */
class ScheduledValidationExpectationsTest {

    private val now: LocalDateTime = LocalDateTime.of(2026, 12, 22, 12, 0)

    /** Every day at 02:00 UTC */
    private val nightly = ValidationSchedule.parse("0 2 * * *")

    private val stamp = ExpectedStamp(
        id = 100,
        schedule = nightly,
        runsOn = ValidationScheduleRunsOn.LATEST_BUILD,
    )

    private fun compute(
        builds: List<ValidationHistoryBuild>,
        runs: Map<Int, ValidationRunTimes> = emptyMap(),
        stamps: List<ExpectedStamp> = listOf(stamp),
    ) = ValidationExpectations.compute(now, builds, mapOf(100 to runs), stamps)

    private fun build(id: Int, creation: LocalDateTime) = ValidationHistoryBuild(id, creation, name = "b$id")

    @Test
    fun `The latest build waiting for the next scheduled run is scheduled`() {
        val result = compute(listOf(build(1, now.minusHours(1))))
        val expectation = result.getValue(1).single()
        assertEquals(ValidationExpectationState.SCHEDULED, expectation.state)
        assertEquals(LocalDateTime.of(2026, 12, 23, 2, 0), expectation.scheduledRun)
        assertEquals(LocalDateTime.of(2026, 12, 23, 2, 0), expectation.nextRun)
        assertNull(expectation.stuckReason)
        assertNull(expectation.typicalDurationMinutes)
    }

    @Test
    fun `An older build without a run is superseded`() {
        val result = compute(
            builds = listOf(
                build(1, now.minusDays(3)),
                build(2, now.minusDays(2).minusHours(1)),
                build(3, now.minusHours(1)),
            ),
            // The run of the night before went to build 2
            runs = mapOf(2 to ValidationRunTimes(now.minusDays(1).withHour(2).plusMinutes(40))),
        )
        val superseded = result.getValue(1).single()
        assertEquals(ValidationExpectationState.SUPERSEDED, superseded.state)
        assertEquals(2, superseded.supersededByBuildId)
        assertEquals("b2", superseded.supersededByBuildName)
        assertNull(superseded.lastRunBuildId, "The last run is only given to the latest build")
        assertFalse(result.containsKey(2), "A build with a run shows its result")
        assertEquals(ValidationExpectationState.SCHEDULED, result.getValue(3).single().state)
        assertEquals(2, result.getValue(3).single().lastRunBuildId)
    }

    @Test
    fun `An older build is superseded even when no newer build has a run yet`() {
        val result = compute(
            builds = listOf(build(1, now.minusDays(3)), build(2, now.minusDays(2)), build(3, now.minusHours(1))),
            runs = mapOf(1 to ValidationRunTimes(now.minusDays(3).withHour(2).plusMinutes(30))),
        )
        val superseded = result.getValue(2).single()
        assertEquals(ValidationExpectationState.SUPERSEDED, superseded.state)
        assertNull(superseded.supersededByBuildId)
    }

    @Test
    fun `Older builds are not superseded before the stamp has any run`() {
        val result = compute(listOf(build(1, now.minusDays(2)), build(2, now.minusHours(1))))
        assertFalse(result.containsKey(1))
        assertEquals(ValidationExpectationState.SCHEDULED, result.getValue(2).single().state)
    }

    @Test
    fun `A run reported later on an older build wins over superseded`() {
        val result = compute(
            builds = listOf(build(1, now.minusDays(1)), build(2, now.minusMinutes(30))),
            runs = mapOf(1 to ValidationRunTimes(now.minusMinutes(5))),
        )
        assertFalse(result.containsKey(1))
    }

    /**
     * Builds 1..[count], one per day at 01:00, each with a run [minutes] after the 02:00 run started,
     * and a latest build [latest] created at [latestCreation].
     */
    private fun withHistory(count: Int, minutes: (Int) -> Long, latestCreation: LocalDateTime) =
        compute(
            builds = (1..count).map { build(it, now.minusDays((count - it + 2).toLong()).withHour(1)) } +
                    build(count + 1, latestCreation),
            runs = (1..count).associateWith { id ->
                val creation = now.minusDays((count - id + 2).toLong()).withHour(2)
                ValidationRunTimes(creation.plusMinutes(minutes(id)))
            },
        ).getValue(count + 1).single()

    @Test
    fun `The typical duration is the median over the runs`() {
        // 20, 30, 40, 50, 60 -> 40
        val expectation = withHistory(5, { 10L + it * 10 }, latestCreation = now.minusHours(1))
        assertEquals(40, expectation.typicalDurationMinutes)
        assertEquals(60, expectation.limitMinutes)
        assertEquals(5, expectation.limitBuilds)
    }

    @Test
    fun `No typical duration with fewer than 5 runs`() {
        val expectation = withHistory(4, { 30 }, latestCreation = now.minusHours(1))
        assertNull(expectation.typicalDurationMinutes)
        assertEquals(4, expectation.limitBuilds)
    }

    @Test
    fun `Late after 1,5 times the typical duration of the scheduled run`() {
        // Created yesterday at 23:00, the run of 02:00 should have reported by 03:00
        val expectation = withHistory(5, { 10L + it * 10 }, latestCreation = now.minusDays(1).withHour(23))
        assertEquals(ValidationExpectationState.STUCK, expectation.state)
        assertEquals(ValidationExpectationStuckReason.SCHEDULED_RUN_MISSED, expectation.stuckReason)
        assertEquals(LocalDateTime.of(2026, 12, 22, 2, 0), expectation.scheduledRun)
        assertEquals(LocalDateTime.of(2026, 12, 23, 2, 0), expectation.nextRun)
    }

    @Test
    fun `Not late within the limit after the scheduled run`() {
        val expectation = withHistory(5, { 10L + it * 10 }, latestCreation = now.minusHours(1).minusMinutes(30))
        // Created at 10:30, next run tomorrow at 02:00
        assertEquals(ValidationExpectationState.SCHEDULED, expectation.state)
        val running = compute(
            builds = listOf(build(1, now.minusDays(1)), build(2, LocalDateTime.of(2026, 12, 22, 1, 0))),
            runs = mapOf(1 to ValidationRunTimes(now.minusDays(1).plusHours(1))),
        )
        // No typical duration: late only after the next fire time, tomorrow at 02:00
        val waiting = running.getValue(2).single()
        assertEquals(ValidationExpectationState.SCHEDULED, waiting.state)
        assertEquals(LocalDateTime.of(2026, 12, 22, 2, 0), waiting.scheduledRun)
        assertEquals(24 * 60L, waiting.limitMinutes)
    }

    @Test
    fun `The late limit is at least 15 minutes`() {
        val expectation = withHistory(5, { 2 }, latestCreation = now.minusHours(1))
        assertEquals(15, expectation.limitMinutes)
    }

    @Test
    fun `Late after the next fire time when no duration is learned`() {
        val result = compute(listOf(build(1, now.minusDays(2))))
        val expectation = result.getValue(1).single()
        assertEquals(ValidationExpectationState.STUCK, expectation.state)
        assertEquals(ValidationExpectationStuckReason.SCHEDULED_RUN_MISSED, expectation.stuckReason)
    }

    @Test
    fun `A scheduled stamp is never in flight by the rules of promotions and history`() {
        val required = stamp.copy(requiredBy = listOf("SILVER"))
        val result = compute(
            builds = (1..10).map { build(it, now.minusDays(11L - it).withHour(1)) } + build(11, now.minusMinutes(5)),
            runs = (1..10).associateWith { ValidationRunTimes(now.minusDays(11L - it).withHour(2).plusMinutes(30)) },
            stamps = listOf(required),
        )
        val expectation = result.getValue(11).single()
        assertEquals(ValidationExpectationState.SCHEDULED, expectation.state)
        assertEquals(listOf("SILVER"), expectation.requiredBy)
    }

    @Test
    fun `A scheduled stamp which ran on the latest build is not expected again`() {
        val result = compute(
            builds = listOf(build(1, now.minusDays(3))),
            runs = mapOf(1 to ValidationRunTimes(now.minusDays(3).plusHours(2))),
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun `A continuous stamp is unchanged by the runs-on field`() {
        val continuous = ExpectedStamp(id = 100, schedule = ValidationSchedule.parse("*/15 * * * *"))
        assertEquals(ValidationScheduleRunsOn.SAME_BUILD, continuous.runsOn)
        val result = compute(listOf(build(1, now.minusHours(1))), stamps = listOf(continuous))
        assertTrue(result.isEmpty())
    }
}
