package net.nemerosa.ontrack.extension.notifications.polling

import net.nemerosa.ontrack.extension.queue.dispatching.QueueDispatcher
import org.springframework.stereotype.Service

/**
 * Starting the background wait of notifications (#2157).
 */
interface NotificationPollingService {

    /**
     * Schedules a poll of a record.
     *
     * Synchronously, the whole wait is performed before returning.
     */
    fun schedule(payload: NotificationPollingPayload)

}

@Service
class NotificationPollingServiceImpl(
    private val queueDispatcher: QueueDispatcher,
    private val notificationPollingQueueProcessor: NotificationPollingQueueProcessor,
) : NotificationPollingService {

    override fun schedule(payload: NotificationPollingPayload) {
        queueDispatcher.dispatch(
            queueProcessor = notificationPollingQueueProcessor,
            payload = payload,
            source = null,
        )
    }
}
