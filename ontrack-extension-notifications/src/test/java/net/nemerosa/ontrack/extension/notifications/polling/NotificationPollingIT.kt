package net.nemerosa.ontrack.extension.notifications.polling

import net.nemerosa.ontrack.extension.notifications.AbstractNotificationTestSupport
import net.nemerosa.ontrack.extension.notifications.channels.NotificationResultType
import net.nemerosa.ontrack.extension.notifications.model.Notification
import net.nemerosa.ontrack.extension.notifications.polling.NotificationPollingState.Companion.withPollingState
import net.nemerosa.ontrack.extension.notifications.processing.NotificationProcessingResultService
import net.nemerosa.ontrack.extension.notifications.processing.NotificationProcessingService
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecord
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecordResult
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecordingService
import net.nemerosa.ontrack.it.AsAdminTest
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.model.tx.TransactionHelper
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.LocalDateTime
import java.util.*
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Generic polling of the notifications finishing in the background (#2157), through a test channel.
 *
 * The polling is synchronous in the integration tests, and runs on a fake time: no real wait happens.
 */
@AsAdminTest
class NotificationPollingIT : AbstractNotificationTestSupport() {

    @Autowired
    private lateinit var notificationProcessingService: NotificationProcessingService

    @Autowired
    private lateinit var notificationRecordingService: NotificationRecordingService

    @Autowired
    private lateinit var notificationProcessingResultService: NotificationProcessingResultService

    @Autowired
    private lateinit var mockPollingNotificationChannel: MockPollingNotificationChannel

    @Autowired
    private lateinit var notificationPoller: NotificationPoller

    @Autowired
    private lateinit var notificationPollingAbandonedJob: NotificationPollingAbandonedJob

    @Autowired
    private lateinit var clock: NotificationPollingClock

    @Autowired
    private lateinit var transactionHelper: TransactionHelper

    private val start: LocalDateTime = LocalDateTime.of(2026, 12, 1, 10, 0, 0)

    private fun <T> withFakeTime(code: (time: FakeNotificationPollingTime) -> T): T {
        val time = FakeNotificationPollingTime(start)
        return clock.withTime(time) { code(time) }
    }

    /**
     * Processes a notification on the mock polling channel.
     */
    private fun process(
        target: String,
        intervalSeconds: Int = 10,
        timeoutSeconds: Int = 60,
    ): Pair<String, NotificationResultType?> {
        val result = notificationProcessingService.process(
            item = Notification(
                source = null,
                channel = MockPollingNotificationChannel.TYPE,
                channelConfig = MockPollingNotificationChannelConfig(
                    target = target,
                    intervalSeconds = intervalSeconds,
                    timeoutSeconds = timeoutSeconds,
                ).asJson(),
                event = eventFactory.newProject(project()),
                template = null,
            ),
            context = emptyMap(),
        ) { _, _ -> }
        assertNotNull(result, "Notification processed")
        return result.recordId to result.result?.type
    }

    private fun record(recordId: String): NotificationRecord =
        assertNotNull(notificationRecordingService.findRecordById(recordId), "Record found")

    private fun NotificationRecord.mockOutput() =
        assertNotNull(result.output, "Record has an output").parse<MockPollingNotificationChannelOutput>()

    @Test
    fun `Polled notification ending OK after some pending polls`() {
        val target = uid("t-")
        mockPollingNotificationChannel.script(target) { poll ->
            if (poll < 3) MockPollingOutcome.Pending else MockPollingOutcome.Ok
        }
        withFakeTime { time ->
            val (recordId, type) = process(target)
            // The result returned by the processing is the asynchronous one
            assertEquals(NotificationResultType.ASYNC, type)
            // The record ends OK
            val record = record(recordId)
            assertEquals(NotificationResultType.OK, record.result.type)
            assertNull(record.result.message)
            val output = record.mockOutput()
            assertEquals(3, output.polls)
            // The output keeps the polling state, advanced to the last poll
            assertEquals(
                NotificationPollingState(
                    intervalSeconds = 10,
                    timeoutSeconds = 60,
                    deadline = start.plusSeconds(60),
                    nextPollAt = start.plusSeconds(30),
                ),
                output.polling
            )
            // Three polls, every 10 seconds, on the fake time
            assertEquals(start.plusSeconds(30), time.current)
            assertEquals(3, time.sleeps.size)
        }
    }

    @Test
    fun `Polled notification ending in error`() {
        val target = uid("t-")
        mockPollingNotificationChannel.script(target) { poll ->
            if (poll < 2) MockPollingOutcome.Pending else MockPollingOutcome.Error("Remote job failed")
        }
        withFakeTime {
            val (recordId, type) = process(target)
            assertEquals(NotificationResultType.ASYNC, type)
            val record = record(recordId)
            assertEquals(NotificationResultType.ERROR, record.result.type)
            assertEquals("Remote job failed", record.result.message)
            assertEquals(2, record.mockOutput().polls)
        }
    }

    @Test
    fun `Polled notification whose poll throws an exception`() {
        val target = uid("t-")
        mockPollingNotificationChannel.script(target) { MockPollingOutcome.Failure("Cannot reach the remote") }
        withFakeTime {
            val (recordId, type) = process(target)
            assertEquals(NotificationResultType.ASYNC, type)
            val record = record(recordId)
            assertEquals(NotificationResultType.ERROR, record.result.type)
            assertEquals("Cannot reach the remote", record.result.message)
            // The output is the one before the failed poll
            val output = record.mockOutput()
            assertEquals(0, output.polls)
            assertNotNull(output.polling, "Polling state kept")
        }
    }

    @Test
    fun `Polled notification still pending times out`() {
        val target = uid("t-")
        mockPollingNotificationChannel.script(target) { MockPollingOutcome.Pending }
        withFakeTime { time ->
            val (recordId, type) = process(target, intervalSeconds = 10, timeoutSeconds = 25)
            assertEquals(NotificationResultType.ASYNC, type)
            val record = record(recordId)
            assertEquals(NotificationResultType.ERROR, record.result.type)
            assertEquals("Still pending, timed out after 25 s.", record.result.message)
            // Polls at +10 and +20, the next one (+30) would be after the deadline (+25)
            assertEquals(2, record.mockOutput().polls)
            assertEquals(start.plusSeconds(20), time.current)
        }
    }

    @Test
    fun `Polling a record past its deadline times it out without polling`() {
        val target = uid("t-")
        mockPollingNotificationChannel.script(target) { error("Must not be polled") }
        val recordId = asyncRecord(target, deadline = start.plusSeconds(60))
        withFakeTime { time ->
            // Beyond the deadline and the delay of the delay queues
            time.current = start.plusSeconds(60 + NotificationPollingQueueProcessor.DELAY_SECONDS.toLong() + 1)
            assertNull(notificationPoller.pollOnce(recordId))
        }
        val record = record(recordId)
        assertEquals(NotificationResultType.ERROR, record.result.type)
        assertEquals("Still pending, timed out after 60 s.", record.result.message)
        assertEquals(0, record.mockOutput().polls)
    }

    @Test
    fun `A poll scheduled at the deadline is still performed`() {
        val target = uid("t-")
        mockPollingNotificationChannel.script(target) { MockPollingOutcome.Ok }
        val recordId = asyncRecord(target, deadline = start.plusSeconds(60))
        withFakeTime { time ->
            time.current = start.plusSeconds(60)
            assertNull(notificationPoller.pollOnce(recordId))
        }
        val record = record(recordId)
        assertEquals(NotificationResultType.OK, record.result.type)
        assertEquals(1, record.mockOutput().polls)
    }

    @Test
    fun `A poll delivered late, within the delay of the delay queues, is still performed`() {
        val target = uid("t-")
        mockPollingNotificationChannel.script(target) { MockPollingOutcome.Ok }
        val recordId = asyncRecord(target, deadline = start.plusSeconds(60))
        withFakeTime { time ->
            time.current = start.plusSeconds(60 + NotificationPollingQueueProcessor.DELAY_SECONDS.toLong())
            assertNull(notificationPoller.pollOnce(recordId))
        }
        val record = record(recordId)
        assertEquals(NotificationResultType.OK, record.result.type)
        assertEquals(1, record.mockOutput().polls)
    }

    @Test
    fun `A pending poll at the deadline times out`() {
        val target = uid("t-")
        mockPollingNotificationChannel.script(target) { MockPollingOutcome.Pending }
        val recordId = asyncRecord(target, deadline = start.plusSeconds(60))
        withFakeTime { time ->
            time.current = start.plusSeconds(60)
            assertNull(notificationPoller.pollOnce(recordId))
        }
        val record = record(recordId)
        assertEquals(NotificationResultType.ERROR, record.result.type)
        assertEquals("Still pending, timed out after 60 s.", record.result.message)
        // Polled once, its output kept
        assertEquals(1, record.mockOutput().polls)
    }

    @Test
    fun `One poll of a pending record returns the next poll`() {
        val target = uid("t-")
        mockPollingNotificationChannel.script(target) { MockPollingOutcome.Pending }
        val recordId = asyncRecord(target, deadline = start.plusSeconds(60))
        val next = withFakeTime { time ->
            time.current = start.plusSeconds(10)
            notificationPoller.pollOnce(recordId)
        }
        assertEquals(NotificationPollingPayload(recordId = recordId, nextPollAt = start.plusSeconds(20)), next)
        val record = record(recordId)
        assertEquals(NotificationResultType.ASYNC, record.result.type)
        val output = record.mockOutput()
        assertEquals(1, output.polls)
        assertEquals(start.plusSeconds(20), output.polling?.nextPollAt)
    }

    @Test
    fun `A poll delivered late schedules the next one from its planned time`() {
        val target = uid("t-")
        mockPollingNotificationChannel.script(target) { MockPollingOutcome.Pending }
        // Planned at +10
        val recordId = asyncRecord(target, deadline = start.plusSeconds(60))
        val next = withFakeTime { time ->
            // Delivered 3 seconds late
            time.current = start.plusSeconds(13)
            notificationPoller.pollOnce(recordId, start.plusSeconds(10))
        }
        assertEquals(NotificationPollingPayload(recordId = recordId, nextPollAt = start.plusSeconds(20)), next)
    }

    @Test
    fun `A poll delivered more than one interval late schedules the next one an interval later`() {
        val target = uid("t-")
        mockPollingNotificationChannel.script(target) { MockPollingOutcome.Pending }
        // Planned at +10
        val recordId = asyncRecord(target, deadline = start.plusSeconds(60))
        val next = withFakeTime { time ->
            time.current = start.plusSeconds(25)
            notificationPoller.pollOnce(recordId, start.plusSeconds(10))
        }
        assertEquals(NotificationPollingPayload(recordId = recordId, nextPollAt = start.plusSeconds(35)), next)
    }

    @Test
    fun `A stale poll message is dropped`() {
        val target = uid("t-")
        mockPollingNotificationChannel.script(target) { error("Must not be polled") }
        // The record expects a poll at +10
        val recordId = asyncRecord(target, deadline = start.plusSeconds(60))
        withFakeTime { time ->
            time.current = start.plusSeconds(10)
            // Message of an earlier poll, redelivered after its successor was posted
            assertNull(notificationPoller.pollOnce(recordId, start))
        }
        val record = record(recordId)
        assertEquals(NotificationResultType.ASYNC, record.result.type)
        assertEquals(0, record.mockOutput().polls)
        assertEquals(start.plusSeconds(10), record.mockOutput().polling?.nextPollAt)
    }

    @Test
    fun `Polling a finished record is a no-op`() {
        val target = uid("t-")
        mockPollingNotificationChannel.script(target) { error("Must not be polled") }
        val recordId = asyncRecord(target, deadline = start.plusSeconds(60), type = NotificationResultType.OK)
        val before = record(recordId)
        withFakeTime { time ->
            time.current = start.plusSeconds(10)
            assertNull(notificationPoller.pollOnce(recordId))
        }
        assertEquals(before, record(recordId))
    }

    @Test
    fun `Polling a deleted record is a no-op`() {
        withFakeTime {
            assertNull(notificationPoller.pollOnce(UUID.randomUUID().toString()))
        }
    }

    @Test
    fun `Polling a record of a channel which cannot be polled ends it in error`() {
        val recordId = asyncRecord(
            target = uid("t-"),
            deadline = start.plusSeconds(60),
            channel = mockNotificationChannel.type,
        )
        withFakeTime { time ->
            time.current = start.plusSeconds(10)
            assertNull(notificationPoller.pollOnce(recordId))
        }
        val record = record(recordId)
        assertEquals(NotificationResultType.ERROR, record.result.type)
        assertEquals("Channel mock cannot be polled.", record.result.message)
    }

    @Test
    fun `Updating the result of a record which is no longer running does nothing`() {
        val recordId = asyncRecord(uid("t-"), deadline = start, type = NotificationResultType.OK, commit = false)
        val before = record(recordId)
        val updated = notificationRecordingService.updateResult(
            recordId,
            NotificationRecordResult(type = NotificationResultType.ERROR, message = "Overwritten", output = null)
        )
        assertFalse(updated)
        assertEquals(before, record(recordId))
    }

    @Test
    fun `Updating the result of a running record`() {
        val recordId = asyncRecord(uid("t-"), deadline = start, commit = false)
        val updated = notificationRecordingService.updateResult(
            recordId,
            NotificationRecordResult(type = NotificationResultType.OK, message = null, output = null)
        )
        assertTrue(updated)
        assertEquals(NotificationResultType.OK, record(recordId).result.type)
    }

    @Test
    fun `Updating the result of a missing record does nothing`() {
        assertFalse(
            notificationRecordingService.updateResult(
                UUID.randomUUID().toString(),
                NotificationRecordResult(type = NotificationResultType.OK, message = null, output = null)
            )
        )
    }

    @Test
    fun `Finding the abandoned polled records`() {
        val limit = LocalDateTime.now().minusYears(1)
        val abandoned = asyncRecord(uid("t-"), deadline = limit.minusSeconds(10), commit = false)
        val notYet = asyncRecord(uid("t-"), deadline = limit.plusSeconds(10), commit = false)
        val notPolled = asyncRecord(uid("t-"), deadline = null, commit = false)
        val finished = asyncRecord(
            uid("t-"),
            deadline = limit.minusSeconds(10),
            type = NotificationResultType.OK,
            commit = false
        )

        val ids = notificationRecordingService.findAbandonedPolledRecords(limit).map { it.id }

        assertTrue(abandoned in ids, "Abandoned record found")
        assertFalse(notYet in ids, "Record whose deadline is not passed is not found")
        assertFalse(notPolled in ids, "Asynchronous record without polling state is not found")
        assertFalse(finished in ids, "Finished record is not found")
    }

    @Test
    fun `Abandoned polled records are marked as errors`() {
        val now = LocalDateTime.of(2001, 1, 1, 12, 0, 0)
        // Deadline passed, beyond the grace period
        val abandoned = asyncRecord(
            uid("t-"),
            deadline = now.minusSeconds(NotificationPollingAbandonedJob.GRACE_SECONDS + 60),
            commit = false
        )
        // Deadline passed, but within the grace period
        val inGrace = asyncRecord(
            uid("t-"),
            deadline = now.minusSeconds(NotificationPollingAbandonedJob.GRACE_SECONDS - 60),
            commit = false
        )
        val notPolled = asyncRecord(uid("t-"), deadline = null, commit = false)
        val finished = asyncRecord(
            uid("t-"),
            deadline = now.minusSeconds(NotificationPollingAbandonedJob.GRACE_SECONDS + 60),
            type = NotificationResultType.OK,
            commit = false
        )

        val count = clock.withTime(FakeNotificationPollingTime(now)) {
            notificationPollingAbandonedJob.abandon()
        }

        assertTrue(count >= 1, "At least one record abandoned")
        record(abandoned).let {
            assertEquals(NotificationResultType.ERROR, it.result.type)
            assertEquals(NotificationPollingAbandonedJob.MESSAGE, it.result.message)
            assertNotNull(it.result.output?.get(NotificationPollingState.FIELD), "Output kept")
        }
        assertEquals(NotificationResultType.ASYNC, record(inGrace).result.type)
        assertEquals(NotificationResultType.ASYNC, record(notPolled).result.type)
        assertEquals(NotificationResultType.OK, record(finished).result.type)
    }

    @Test
    fun `Actualized result of a polled record falls back to the stored record`() {
        val target = uid("t-")
        mockPollingNotificationChannel.script(target) { poll ->
            if (poll < 2) MockPollingOutcome.Pending else MockPollingOutcome.Error("Remote job failed")
        }
        val recordId = withFakeTime { process(target).first }
        val record = record(recordId)
        val result = notificationProcessingResultService.getActualizedResult(recordId)
        assertNotNull(result, "Actualized result") {
            assertEquals(NotificationResultType.ERROR, it.type)
            assertEquals("Remote job failed", it.message)
            assertEquals(record.result.output, it.output)
        }
    }

    /**
     * Creates a record of the mock polling channel.
     *
     * @param deadline Deadline of the polling state, `null` for no polling state
     * @param commit Whether the record must be visible to the other transactions (like the ones of the poller)
     */
    private fun asyncRecord(
        target: String,
        deadline: LocalDateTime?,
        type: NotificationResultType = NotificationResultType.ASYNC,
        channel: String = MockPollingNotificationChannel.TYPE,
        commit: Boolean = true,
    ): String {
        val id = UUID.randomUUID().toString()
        val output = MockPollingNotificationChannelOutput(target = target).asJson().let { output ->
            if (deadline != null) {
                output.withPollingState(
                    NotificationPollingState(
                        intervalSeconds = 10,
                        timeoutSeconds = 60,
                        deadline = deadline,
                        nextPollAt = deadline.minusSeconds(50),
                    )
                )
            } else {
                output
            }
        }
        val record = NotificationRecord(
            id = id,
            source = null,
            // Old records first, so that they are within the batch of the abandoned ones
            timestamp = LocalDateTime.of(2000, 1, 1, 0, 0, 0),
            channel = channel,
            channelConfig = MockPollingNotificationChannelConfig(target = target).asJson(),
            event = eventFactory.newProject(project()).asJson(),
            result = NotificationRecordResult(type = type, message = null, output = output),
        )
        if (commit) {
            transactionHelper.inNewTransaction { notificationRecordingService.record(record) }
        } else {
            notificationRecordingService.record(record)
        }
        return id
    }
}
