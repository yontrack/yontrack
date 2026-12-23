package net.nemerosa.ontrack.extension.notifications.polling

import net.nemerosa.ontrack.extension.notifications.NotificationsConfigProperties
import net.nemerosa.ontrack.extension.queue.QueueAckMode
import net.nemerosa.ontrack.extension.queue.QueueConfigProperties
import net.nemerosa.ontrack.extension.queue.QueueMetadata
import net.nemerosa.ontrack.extension.queue.QueueProcessor
import net.nemerosa.ontrack.extension.queue.queueNamePrefix
import net.nemerosa.ontrack.extension.queue.queueRoutingPrefix
import org.springframework.amqp.core.BindingBuilder
import org.springframework.amqp.core.Declarable
import org.springframework.amqp.core.DirectExchange
import org.springframework.amqp.core.QueueBuilder
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component
import java.time.Duration
import kotlin.math.abs
import kotlin.reflect.KClass

/**
 * Polls the notifications which finish in the background (#2157), one poll per message.
 *
 * A message whose poll is not due yet goes to a delay queue, whose messages expire after a fixed time
 * and are dead-lettered back to their queue. There is one delay queue per queue of the processor and per
 * [delay][DELAYS]: the longest delay fitting before the poll is chosen, so that a wait goes round the
 * delay queues a few times per poll only. No plugin of the broker is needed, and since all the messages of
 * a delay queue have the same time to live, none waits behind a longer one. A message coming back before
 * its time goes round again, without polling.
 *
 * Synchronously (no queue metadata), the wait is performed in place.
 */
@Component
class NotificationPollingQueueProcessor(
    private val notificationPoller: NotificationPoller,
    private val clock: NotificationPollingClock,
    private val queueConfigProperties: QueueConfigProperties,
    @Lazy
    private val notificationPollingService: NotificationPollingService,
    notificationsConfigProperties: NotificationsConfigProperties,
) : QueueProcessor<NotificationPollingPayload> {

    override val id: String = ID

    override val payloadType: KClass<NotificationPollingPayload> = NotificationPollingPayload::class

    override val defaultScale: Int = notificationsConfigProperties.processing.queue.pollingQueues

    /**
     * A message in hand when the consumer stops is redelivered, and a poll is repeated, which is harmless.
     * A message redelivered after its successor was posted is dropped by the poller.
     */
    override val ackMode: QueueAckMode = QueueAckMode.END

    override fun isCancelled(payload: NotificationPollingPayload): String? = null

    override fun getRoutingIdentifier(payload: NotificationPollingPayload): String = payload.recordId

    /**
     * Not due yet: to the delay queue matching the queue of the record, for the longest delay fitting
     * before the poll.
     */
    override fun getSpecificRoutingKey(payload: NotificationPollingPayload): String? {
        val remaining = Duration.between(clock.now(), payload.nextPollAt)
        return if (remaining.isNegative || remaining.isZero) {
            null
        } else {
            "$queueRoutingPrefix.$DELAY.${delayFor(remaining)}.${index(payload)}"
        }
    }

    private fun index(payload: NotificationPollingPayload): Int {
        val scale = queueConfigProperties.getQueueProcessorScale(this)
        return if (scale > 1) {
            abs(payload.recordId.hashCode()) % scale
        } else {
            0
        }
    }

    override fun specificConfiguration(exchange: DirectExchange, declarables: MutableList<Declarable>) {
        val scale = queueConfigProperties.getQueueProcessorScale(this)
        DELAYS.forEach { delay ->
            (0 until scale).forEach { index ->
                val queue = QueueBuilder.durable("$queueNamePrefix.$DELAY.$delay.$index")
                    .ttl(delay * 1000)
                    .deadLetterExchange(exchange.name)
                    .deadLetterRoutingKey("$queueRoutingPrefix.$index")
                    .build()
                declarables += queue
                declarables += BindingBuilder.bind(queue).to(exchange)
                    .with("$queueRoutingPrefix.$DELAY.$delay.$index")
            }
        }
    }

    override fun process(payload: NotificationPollingPayload, queueMetadata: QueueMetadata?) {
        var current: NotificationPollingPayload? = payload
        while (current != null) {
            val now = clock.now()
            if (now.isBefore(current.nextPollAt)) {
                if (queueMetadata != null) {
                    // Through the queue, waits in the delay queue
                    notificationPollingService.schedule(current)
                    return
                } else {
                    // Synchronously, waits in place
                    clock.sleep(Duration.between(now, current.nextPollAt))
                }
            }
            current = notificationPoller.pollOnce(current.recordId, current.nextPollAt)
        }
    }

    companion object {
        const val ID = "notification.polling"

        /**
         * Name of the delay queues, after the prefix of the processor
         */
        const val DELAY = "delay"

        /**
         * Delays of the delay queues, in seconds, shortest first.
         */
        val DELAYS = listOf(5, 30, 300)

        /**
         * Shortest delay: the minimal interval between two polls, and the longest a poll can come late.
         */
        val DELAY_SECONDS = DELAYS.first()

        /**
         * Longest delay fitting in the remaining time (give or take a second), the shortest one otherwise.
         */
        fun delayFor(remaining: Duration): Int =
            DELAYS.lastOrNull { it <= remaining.seconds + 1 } ?: DELAY_SECONDS
    }
}
