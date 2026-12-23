package net.nemerosa.ontrack.extension.notifications.polling

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.nemerosa.ontrack.extension.notifications.NotificationsConfigProperties
import net.nemerosa.ontrack.extension.queue.QueueConfigProperties
import net.nemerosa.ontrack.extension.queue.QueueMetadata
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.amqp.core.Binding
import org.springframework.amqp.core.Declarable
import org.springframework.amqp.core.DirectExchange
import org.springframework.amqp.core.Queue
import java.time.Duration
import java.time.LocalDateTime
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NotificationPollingQueueProcessorTest {

    private val start: LocalDateTime = LocalDateTime.of(2026, 12, 1, 10, 0, 0)

    private lateinit var time: FakeNotificationPollingTime
    private lateinit var poller: NotificationPoller
    private lateinit var pollingService: NotificationPollingService
    private lateinit var processor: NotificationPollingQueueProcessor

    private val prefix = "ontrack.queue.notification.polling"
    private val routingPrefix = "$prefix.routing"

    @BeforeEach
    fun before() {
        time = FakeNotificationPollingTime(start)
        val clock = NotificationPollingClock().apply { this.time = this@NotificationPollingQueueProcessorTest.time }
        poller = mockk()
        pollingService = mockk(relaxed = true)
        processor = NotificationPollingQueueProcessor(
            notificationPoller = poller,
            clock = clock,
            queueConfigProperties = QueueConfigProperties(),
            notificationPollingService = pollingService,
            notificationsConfigProperties = NotificationsConfigProperties(),
        )
    }

    private fun payload(recordId: String = "record", nextPollAt: LocalDateTime) =
        NotificationPollingPayload(recordId = recordId, nextPollAt = nextPollAt)

    @Test
    fun `Delay routing key when the poll is not due`() {
        val index = abs("record".hashCode()) % 5
        assertEquals("$routingPrefix.delay.5.$index", processor.getSpecificRoutingKey(payload(nextPollAt = start.plusSeconds(1))))
        assertEquals("$routingPrefix.delay.5.$index", processor.getSpecificRoutingKey(payload(nextPollAt = start.plusSeconds(10))))
        assertEquals("$routingPrefix.delay.30.$index", processor.getSpecificRoutingKey(payload(nextPollAt = start.plusSeconds(30))))
        assertEquals("$routingPrefix.delay.30.$index", processor.getSpecificRoutingKey(payload(nextPollAt = start.plusSeconds(29).plusNanos(500_000_000))))
        assertEquals("$routingPrefix.delay.30.$index", processor.getSpecificRoutingKey(payload(nextPollAt = start.plusSeconds(298))))
        assertEquals("$routingPrefix.delay.300.$index", processor.getSpecificRoutingKey(payload(nextPollAt = start.plusSeconds(3600))))
    }

    @Test
    fun `Default routing key when the poll is due`() {
        assertNull(processor.getSpecificRoutingKey(payload(nextPollAt = start)))
        assertNull(processor.getSpecificRoutingKey(payload(nextPollAt = start.minusSeconds(1))))
    }

    @Test
    fun `Delay queues dead-lettering back to their queue`() {
        val exchange = DirectExchange(prefix)
        val declarables = mutableListOf<Declarable>()
        processor.specificConfiguration(exchange, declarables)

        val queues = declarables.filterIsInstance<Queue>()
        val bindings = declarables.filterIsInstance<Binding>()
        assertEquals(15, queues.size)
        assertEquals(15, bindings.size)
        NotificationPollingQueueProcessor.DELAYS.forEach { delay ->
            (0 until 5).forEach { index ->
                val queue = queues.single { it.name == "$prefix.delay.$delay.$index" }
                assertEquals(true, queue.isDurable)
                assertEquals(delay * 1000, queue.arguments["x-message-ttl"])
                assertEquals(prefix, queue.arguments["x-dead-letter-exchange"])
                assertEquals("$routingPrefix.$index", queue.arguments["x-dead-letter-routing-key"])
                val binding = bindings.single { it.destination == queue.name }
                assertEquals(prefix, binding.exchange)
                assertEquals("$routingPrefix.delay.$delay.$index", binding.routingKey)
            }
        }
    }

    @Test
    fun `Through the queue, a poll not due is rescheduled without polling`() {
        val payload = payload(nextPollAt = start.plusSeconds(10))
        processor.process(payload, QueueMetadata(queueName = "$prefix.0"))
        verify(exactly = 1) { pollingService.schedule(payload) }
        verify(exactly = 0) { poller.pollOnce(any(), any()) }
        assertEquals(emptyList(), time.sleeps)
    }

    @Test
    fun `Through the queue, a due poll is performed and the next one is scheduled`() {
        val payload = payload(nextPollAt = start)
        val next = payload(nextPollAt = start.plusSeconds(10))
        every { poller.pollOnce("record", any()) } returns next
        processor.process(payload, QueueMetadata(queueName = "$prefix.0"))
        verify(exactly = 1) { poller.pollOnce("record", any()) }
        verify(exactly = 1) { pollingService.schedule(next) }
        assertEquals(emptyList(), time.sleeps)
    }

    @Test
    fun `Synchronously, the wait is performed in place`() {
        val payload = payload(nextPollAt = start.plusSeconds(10))
        every { poller.pollOnce("record", any()) } returnsMany listOf(
            payload(nextPollAt = start.plusSeconds(20)),
            null,
        )
        processor.process(payload, null)
        verify(exactly = 2) { poller.pollOnce("record", any()) }
        verify(exactly = 0) { pollingService.schedule(any()) }
        assertEquals(listOf(Duration.ofSeconds(10), Duration.ofSeconds(10)), time.sleeps)
        assertEquals(start.plusSeconds(20), time.current)
    }

    @Test
    fun `Synchronously, a due poll is performed without waiting`() {
        every { poller.pollOnce("record", any()) } returns null
        processor.process(payload(nextPollAt = start.minusSeconds(5)), null)
        verify(exactly = 1) { poller.pollOnce("record", any()) }
        assertEquals(emptyList(), time.sleeps)
    }
}
