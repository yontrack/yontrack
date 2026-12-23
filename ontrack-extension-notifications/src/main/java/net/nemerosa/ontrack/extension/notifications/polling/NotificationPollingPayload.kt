package net.nemerosa.ontrack.extension.notifications.polling

import java.time.LocalDateTime

/**
 * Message of the `notification.polling` queue: the record is the source of truth of the wait.
 *
 * @property recordId ID of the notification record to poll
 * @property nextPollAt Time before which the record must not be polled
 */
data class NotificationPollingPayload(
    val recordId: String,
    val nextPollAt: LocalDateTime,
)
