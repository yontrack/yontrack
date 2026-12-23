package net.nemerosa.ontrack.extension.notifications.polling

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.nemerosa.ontrack.extension.notifications.channels.NotificationChannel
import net.nemerosa.ontrack.extension.notifications.channels.NotificationChannelRegistry
import net.nemerosa.ontrack.extension.notifications.channels.NotificationResult
import net.nemerosa.ontrack.extension.notifications.channels.NotificationResultType
import net.nemerosa.ontrack.extension.notifications.channels.ValidatedNotificationChannelConfig
import net.nemerosa.ontrack.extension.notifications.model.Notification
import net.nemerosa.ontrack.extension.notifications.processing.DefaultNotificationProcessingService
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecordingService
import net.nemerosa.ontrack.it.MockSecurityService
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.events.Event
import net.nemerosa.ontrack.model.events.SimpleEventType
import net.nemerosa.ontrack.model.events.emptyEventContext
import net.nemerosa.ontrack.model.tx.TransactionHelper
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals

/**
 * Scheduling of the first poll by the processing of a notification (#2157).
 */
class NotificationProcessingSchedulePollingTest {

    private val start: LocalDateTime = LocalDateTime.of(2026, 12, 1, 10, 0, 0)

    private lateinit var pollingService: NotificationPollingService
    private lateinit var channelRegistry: NotificationChannelRegistry
    private lateinit var service: DefaultNotificationProcessingService

    private val notification = Notification(
        source = null,
        channel = "test",
        channelConfig = "config".asJson(),
        event = Event(
            eventType = SimpleEventType(
                id = "test_event",
                template = "Test event",
                description = "Test event",
                context = emptyEventContext(),
            ),
            signature = null,
            entities = emptyMap(),
            extraEntities = emptyMap(),
            ref = null,
            values = emptyMap(),
        ),
        template = null,
    )

    private val pollingState = NotificationPollingState.start(
        now = start,
        intervalSeconds = 10,
        timeoutSeconds = 60,
        firstPollDelaySeconds = 5,
    )

    data class Output(
        val text: String,
        val polling: NotificationPollingState? = null,
    )

    @BeforeEach
    fun before() {
        val transactionHelper = mockk<TransactionHelper>()
        every { transactionHelper.inNewTransaction(any<() -> Any>()) } answers {
            @Suppress("UNCHECKED_CAST")
            (it.invocation.args[0] as () -> Any).invoke()
        }
        pollingService = mockk(relaxed = true)
        channelRegistry = mockk()
        service = DefaultNotificationProcessingService(
            notificationChannelRegistry = channelRegistry,
            notificationRecordingService = mockk<NotificationRecordingService>(relaxed = true),
            meterRegistry = SimpleMeterRegistry(),
            transactionHelper = transactionHelper,
            securityService = MockSecurityService(),
            notificationPollingService = pollingService,
        )
    }

    private fun pollingChannel(result: NotificationResult<Output>) {
        val channel = mockk<PollingNotificationChannel<String, Output>>()
        every { channel.validate(any()) } returns ValidatedNotificationChannelConfig.config("config")
        every { channel.publish(any(), any(), any(), any(), any(), any()) } returns result
        every { channelRegistry.findChannel("test") } returns channel
    }

    private fun plainChannel(result: NotificationResult<Output>) {
        val channel = mockk<NotificationChannel<String, Output>>()
        every { channel.validate(any()) } returns ValidatedNotificationChannelConfig.config("config")
        every { channel.publish(any(), any(), any(), any(), any(), any()) } returns result
        every { channelRegistry.findChannel("test") } returns channel
    }

    private fun process() = service.process(notification, emptyMap()) { _, _ -> }

    @Test
    fun `First poll scheduled for an asynchronous result with a polling state`() {
        pollingChannel(NotificationResult.async(Output("sent", pollingState)))
        val result = process()
        val payload = slot<NotificationPollingPayload>()
        verify(exactly = 1) { pollingService.schedule(capture(payload)) }
        assertEquals(result?.recordId, payload.captured.recordId)
        assertEquals(start.plusSeconds(5), payload.captured.nextPollAt)
    }

    @Test
    fun `A failure to schedule the first poll does not fail the processing`() {
        pollingChannel(NotificationResult.async(Output("sent", pollingState)))
        every { pollingService.schedule(any()) } throws RuntimeException("Broker unavailable")
        val result = process()
        assertEquals(NotificationResultType.ASYNC, result?.result?.type)
    }

    @Test
    fun `No poll for an asynchronous result without polling state`() {
        pollingChannel(NotificationResult.async(Output("sent")))
        process()
        verify(exactly = 0) { pollingService.schedule(any()) }
    }

    @Test
    fun `No poll for a final result of a polling channel`() {
        pollingChannel(NotificationResult.ok(Output("sent", pollingState)))
        process()
        verify(exactly = 0) { pollingService.schedule(any()) }
    }

    @Test
    fun `No poll for a channel which cannot be polled`() {
        plainChannel(NotificationResult.async(Output("sent", pollingState)))
        process()
        verify(exactly = 0) { pollingService.schedule(any()) }
    }

    @Test
    fun `No poll when the channel fails`() {
        val channel = mockk<PollingNotificationChannel<String, Output>>()
        every { channel.validate(any()) } returns ValidatedNotificationChannelConfig.config("config")
        every { channel.publish(any(), any(), any(), any(), any(), any()) } throws RuntimeException("Failed")
        every { channelRegistry.findChannel("test") } returns channel
        process()
        verify(exactly = 0) { pollingService.schedule(any()) }
    }
}
