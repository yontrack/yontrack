package net.nemerosa.ontrack.extension.general

import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * When a stuck validation is alerted (#2293): when it became stuck, the latest activity of the stamp on the
 * build, and the decision taken for it.
 */
class ValidationStuckAlertsTest {

    private val now: LocalDateTime = LocalDateTime.of(2026, 12, 22, 12, 0)

    /**
     * 10 builds one hour apart, the newest created [latestAgeMinutes] ago, stamp 100 reporting 20 min after the
     * creation of each of the 9 first ones: a learned limit of 30 min.
     */
    private fun stuckByLimit(latestAgeMinutes: Long = 90): ValidationExpectation {
        val builds = (1..10).map { id -> ValidationHistoryBuild(id, now.minusMinutes(latestAgeMinutes + 60L * (10 - id))) }
        val runs = mapOf(100 to builds.dropLast(1).associate { it.id to ValidationRunTimes(it.creation.plusMinutes(20)) })
        return ValidationExpectations.compute(now, builds, runs, listOf(ExpectedStamp(id = 100))).getValue(10).single()
    }

    @Test
    fun `A validation stuck by its learned limit is stuck since the creation of the build plus its limit`() {
        val expectation = stuckByLimit()
        assertEquals(ValidationExpectationState.STUCK, expectation.state)
        assertEquals(now.minusMinutes(90).plusMinutes(30), expectation.stuckSince)
        assertNull(expectation.lastActivity)
    }

    @Test
    fun `A started validation stuck by its timeout is stuck since its start plus its timeout`() {
        val build = ValidationHistoryBuild(1, now.minusHours(2))
        val start = now.minusMinutes(25)
        val expectation = ValidationExpectations.compute(
            now = now,
            builds = listOf(build),
            runs = emptyMap(),
            stamps = listOf(ExpectedStamp(id = 100, timeoutMinutes = 10)),
            starts = mapOf(100 to mapOf(1 to ValidationStartTime(start))),
        ).getValue(1).single()
        assertEquals(ValidationExpectationState.STUCK, expectation.state)
        assertEquals(ValidationExpectationLimitFrom.TIMEOUT, expectation.limitFrom)
        assertEquals(start.plusMinutes(10), expectation.stuckSince)
        assertEquals(start, expectation.lastActivity)
    }

    @Test
    fun `A continuous stamp is stuck since its second missed scheduled run`() {
        val lastRun = now.minusMinutes(16)
        val expectation = ValidationExpectations.compute(
            now = now,
            builds = listOf(ValidationHistoryBuild(1, now.minusHours(2))),
            runs = mapOf(100 to mapOf(1 to ValidationRunTimes(now.minusHours(2), lastRun))),
            stamps = listOf(ExpectedStamp(id = 100, schedule = ValidationSchedule.parse("*/15 * * * *"))),
        ).getValue(1).single()
        assertEquals(ValidationExpectationStuckReason.MISSED_SCHEDULED_RUNS, expectation.stuckReason)
        // Last run at 11:44, missed 11:45 and 12:00
        assertEquals(LocalDateTime.of(2026, 12, 22, 12, 0), expectation.stuckSince)
        assertEquals(lastRun, expectation.lastActivity)
    }

    @Test
    fun `A scheduled run which has not reported is stuck since the scheduled run plus its limit`() {
        // Created two days ago at 12:00, nightly at 02:00, no typical duration: limit up to the next fire time
        val expectation = ValidationExpectations.compute(
            now = now,
            builds = listOf(ValidationHistoryBuild(1, now.minusDays(2))),
            runs = emptyMap(),
            stamps = listOf(
                ExpectedStamp(
                    id = 100,
                    schedule = ValidationSchedule.parse("0 2 * * *"),
                    runsOn = ValidationScheduleRunsOn.LATEST_BUILD,
                )
            ),
        ).getValue(1).single()
        assertEquals(ValidationExpectationStuckReason.SCHEDULED_RUN_MISSED, expectation.stuckReason)
        // Scheduled run of the 21st at 02:00, allowed up to the next one
        assertEquals(LocalDateTime.of(2026, 12, 22, 2, 0), expectation.stuckSince)
    }

    @Test
    fun `A validation which is not stuck has no stuck time`() {
        val expectation = stuckByLimit(latestAgeMinutes = 10)
        assertEquals(ValidationExpectationState.WAITING, expectation.state)
        assertNull(expectation.stuckSince)
    }

    private fun alert(recordedAt: LocalDateTime, notified: Boolean = true) = ValidationStuckAlert(
        buildId = 10,
        validationStampId = 100,
        reason = ValidationExpectationStuckReason.LIMIT,
        recordedAt = recordedAt,
        notified = notified,
    )

    @Test
    fun `A validation which became stuck within 24 hours is notified`() {
        assertEquals(ValidationStuckAlertDecision.NOTIFY, ValidationStuckAlerts.decide(now, stuckByLimit(), null))
    }

    @Test
    fun `A validation which is not stuck is left alone`() {
        assertEquals(
            ValidationStuckAlertDecision.NONE,
            ValidationStuckAlerts.decide(now, stuckByLimit(latestAgeMinutes = 10), null),
        )
    }

    @Test
    fun `A validation stuck for more than 24 hours is recorded without being notified`() {
        // Created 25 h ago, stuck since 24 h 30 min
        val expectation = stuckByLimit(latestAgeMinutes = 25 * 60)
        assertEquals(ValidationStuckAlertDecision.RECORD, ValidationStuckAlerts.decide(now, expectation, null))
    }

    @Test
    fun `A validation already alerted is not alerted again`() {
        assertEquals(
            ValidationStuckAlertDecision.NONE,
            ValidationStuckAlerts.decide(now, stuckByLimit(), alert(recordedAt = now.minusMinutes(5))),
        )
    }

    @Test
    fun `A validation recorded silently is not alerted later`() {
        assertEquals(
            ValidationStuckAlertDecision.NONE,
            ValidationStuckAlerts.decide(now, stuckByLimit(), alert(recordedAt = now.minusMinutes(5), notified = false)),
        )
    }

    @Test
    fun `A run or a start newer than the alert re-arms it`() {
        val expectation = stuckByLimit().copy(lastActivity = now.minusMinutes(3))
        assertEquals(
            ValidationStuckAlertDecision.NOTIFY,
            ValidationStuckAlerts.decide(now, expectation, alert(recordedAt = now.minusMinutes(5))),
        )
        assertEquals(
            ValidationStuckAlertDecision.NONE,
            ValidationStuckAlerts.decide(now, expectation, alert(recordedAt = now.minusMinutes(2))),
        )
    }

    @Test
    fun `A job re-started on a build stuck for more than 24 hours is notified`() {
        // Stuck since 24 h 30 min by the clock of its build, started again 3 min ago
        val expectation = stuckByLimit(latestAgeMinutes = 25 * 60).copy(lastActivity = now.minusMinutes(3))
        assertEquals(
            ValidationStuckAlertDecision.NOTIFY,
            ValidationStuckAlerts.decide(now, expectation, alert(recordedAt = now.minusHours(1), notified = false)),
        )
    }

    @Test
    fun `Durations for humans`() {
        assertEquals("0 min", ValidationStuckAlerts.duration(0))
        assertEquals("45 min", ValidationStuckAlerts.duration(45))
        assertEquals("1 h", ValidationStuckAlerts.duration(60))
        assertEquals("2 h 10 min", ValidationStuckAlerts.duration(130))
        assertEquals("1 d 2 h", ValidationStuckAlerts.duration(26 * 60 + 5))
    }

    @Test
    fun `Reasons in plain words`() {
        assertEquals(
            "not reported after 1 h 30 min, over its usual duration of 30 min",
            ValidationStuckAlerts.reason(stuckByLimit()),
        )
        assertEquals(
            "not reported after 1 h 30 min, over its timeout of 30 min",
            ValidationStuckAlerts.reason(stuckByLimit().copy(limitFrom = ValidationExpectationLimitFrom.TIMEOUT)),
        )
        assertEquals(
            "missed 2 scheduled runs since its last run",
            ValidationStuckAlerts.reason(
                stuckByLimit().copy(
                    stuckReason = ValidationExpectationStuckReason.MISSED_SCHEDULED_RUNS,
                    missedScheduledRuns = 2,
                )
            ),
        )
        assertEquals(
            "its scheduled run of 2026-12-21 02:00 UTC never reported, 45 min allowed",
            ValidationStuckAlerts.reason(
                stuckByLimit().copy(
                    stuckReason = ValidationExpectationStuckReason.SCHEDULED_RUN_MISSED,
                    scheduledRun = LocalDateTime.of(2026, 12, 21, 2, 0),
                    limitMinutes = 45,
                    limitFrom = null,
                )
            ),
        )
    }
}
