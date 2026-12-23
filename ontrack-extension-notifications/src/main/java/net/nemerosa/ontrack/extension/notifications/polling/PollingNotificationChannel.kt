package net.nemerosa.ontrack.extension.notifications.polling

import net.nemerosa.ontrack.extension.notifications.channels.NotificationChannel
import net.nemerosa.ontrack.extension.notifications.channels.NotificationResult
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecord

/**
 * Channel whose notifications finish in the background, by polling (#2157).
 *
 * Its [publish][NotificationChannel.publish] sends the initial request once, and returns an
 * [asynchronous][NotificationResult.async] result whose output holds a [NotificationPollingState] in
 * its [polling][NotificationPollingState.FIELD] field. The `notification.polling` queue then calls
 * [poll] once per message, until the result is no longer asynchronous or the deadline is passed. No
 * queue consumer is held between two polls, and a restart does not send the initial request again.
 *
 * Without a polling state in its output, an asynchronous result is not polled.
 */
interface PollingNotificationChannel<C, R> : NotificationChannel<C, R> {

    /**
     * Performs one poll.
     *
     * The deadline is checked before the call, and the polling state of the output is maintained by the
     * caller: this function only performs the poll.
     *
     * @param record Record of the notification, whose output is the one of the last poll
     * @return An [asynchronous][NotificationResult.async] result when still pending, with the output
     * updated by this poll, or a final result (`OK`, `ERROR`...)
     */
    fun poll(record: NotificationRecord): NotificationResult<R>

}
