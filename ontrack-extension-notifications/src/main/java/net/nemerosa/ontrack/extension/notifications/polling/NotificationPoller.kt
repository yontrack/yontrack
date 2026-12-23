package net.nemerosa.ontrack.extension.notifications.polling

import net.nemerosa.ontrack.extension.notifications.channels.NotificationChannelRegistry
import net.nemerosa.ontrack.extension.notifications.channels.NotificationResult
import net.nemerosa.ontrack.extension.notifications.channels.NotificationResultType
import net.nemerosa.ontrack.extension.notifications.polling.NotificationPollingState.Companion.withPollingState
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecord
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecordResult
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecordingService
import net.nemerosa.ontrack.extension.notifications.recording.toNotificationRecordResult
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.tx.TransactionHelper
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.LocalDateTime

/**
 * Performs one poll of a notification record (#2157), and records its outcome.
 *
 * It carries no transaction of its own, so that no connection is held during the call of the channel:
 * the record is read and written in transactions of their own.
 */
@Component
class NotificationPoller(
    private val notificationRecordingService: NotificationRecordingService,
    private val notificationChannelRegistry: NotificationChannelRegistry,
    private val securityService: SecurityService,
    private val transactionHelper: TransactionHelper,
    private val clock: NotificationPollingClock,
) {

    private val logger: Logger = LoggerFactory.getLogger(NotificationPoller::class.java)

    /**
     * Polls a record once.
     *
     * @param recordId ID of the record to poll
     * @param expectedNextPollAt Time of the poll, as carried by the message. When the record expects
     * another one, the message is a stale one - redelivered after its successor was posted - and is
     * dropped, so that a wait never forks into two chains of polls. Null to poll whatever the record
     * expects.
     * @return The next poll to schedule, or null when the wait is over (or is not to be performed)
     */
    fun pollOnce(recordId: String, expectedNextPollAt: LocalDateTime? = null): NotificationPollingPayload? {
        val record = transactionHelper.inNewTransactionNullable {
            securityService.asAdmin { notificationRecordingService.findRecordById(recordId) }
        }
        // Deleted or cleaned up
            ?: return null
        // Already over: duplicate or redelivered message
        if (record.result.type != NotificationResultType.ASYNC) return null
        // Not a polled record
        val state = NotificationPollingState.of(record.result.output) ?: return null
        // Stale message
        if (expectedNextPollAt != null && expectedNextPollAt != state.nextPollAt) return null

        // A poll scheduled up to the deadline is performed, even when the queue delivers it a bit late:
        // only a poll coming well after the deadline (redelivered, or held up) is not performed
        val now = clock.now()
        if (now.isAfter(state.deadline.plusSeconds(NotificationPollingQueueProcessor.DELAY_SECONDS.toLong()))) {
            return finish(record, timedOut(record, state))
        }

        @Suppress("UNCHECKED_CAST")
        val channel = notificationChannelRegistry.findChannel(record.channel) as? PollingNotificationChannel<*, *>
            ?: return finish(
                record,
                NotificationRecordResult(
                    type = NotificationResultType.ERROR,
                    message = "Channel ${record.channel} cannot be polled.",
                    output = record.result.output,
                )
            )

        val result: NotificationResult<*> = try {
            channel.poll(record)
        } catch (any: Exception) {
            logger.error("Error while polling notification record $recordId", any)
            NotificationResult.error(any.message ?: any::class.java.name, record.result.output)
        }

        return if (result.type == NotificationResultType.ASYNC) {
            // Scheduled from the planned time of this poll, so that the delays of the queue do not add
            // up over the wait - but one interval from now when that time is already past
            val now = clock.now()
            val planned = state.nextPollAt.plusSeconds(state.intervalSeconds.toLong())
            val nextPollAt = if (planned.isAfter(now)) {
                planned
            } else {
                now.plusSeconds(state.intervalSeconds.toLong())
            }
            val output = result.output?.asJson()
            if (nextPollAt.isAfter(state.deadline)) {
                // Still pending, and no poll left before the deadline
                finish(
                    record,
                    timedOut(record.copy(result = record.result.copy(output = output)), state),
                )
            } else {
                val nextState = state.copy(nextPollAt = nextPollAt)
                update(
                    record,
                    NotificationRecordResult(
                        type = NotificationResultType.ASYNC,
                        message = result.message,
                        output = output.withPollingState(nextState),
                    )
                )
                NotificationPollingPayload(recordId = recordId, nextPollAt = nextPollAt)
            }
        } else {
            finish(record, result.toNotificationRecordResult())
        }
    }

    /**
     * Records the final result of a wait.
     */
    fun finish(record: NotificationRecord, result: NotificationRecordResult): NotificationPollingPayload? {
        update(record, result)
        return null
    }

    private fun update(record: NotificationRecord, result: NotificationRecordResult) {
        transactionHelper.inNewTransaction {
            notificationRecordingService.updateResult(record.id, result)
        }
    }

    private fun timedOut(record: NotificationRecord, state: NotificationPollingState) = NotificationRecordResult(
        type = NotificationResultType.ERROR,
        message = "Still pending, timed out after ${state.timeoutSeconds} s.",
        output = record.result.output,
    )

}
