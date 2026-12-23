package net.nemerosa.ontrack.extension.notifications.polling

import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.JsonNodeFactory
import tools.jackson.databind.node.ObjectNode
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseOrNull
import net.nemerosa.ontrack.common.api.APIDescription
import net.nemerosa.ontrack.model.annotations.APILabel
import java.time.LocalDateTime

/**
 * Wait of a notification which finishes in the background (#2157).
 *
 * It is stored in the output of the notification record, under its [FIELD] field, which the output of a
 * [PollingNotificationChannel] declares: the record is the source of truth of the wait.
 */
data class NotificationPollingState(
    @APIDescription("Interval between two polls, in seconds")
    @APILabel("Interval")
    val intervalSeconds: Int,
    @APIDescription("Timeout of the wait, in seconds")
    @APILabel("Timeout")
    val timeoutSeconds: Int,
    @APIDescription("Time after which the notification is no longer polled, and is an error")
    @APILabel("Deadline")
    val deadline: LocalDateTime,
    @APIDescription("Time of the next poll")
    @APILabel("Next poll")
    val nextPollAt: LocalDateTime,
) {
    companion object {

        /**
         * Field of the output holding the state.
         */
        const val FIELD = "polling"

        /**
         * Starts a wait.
         *
         * @param now Current time
         * @param intervalSeconds Interval between two polls
         * @param timeoutSeconds Timeout of the wait
         * @param firstPollDelaySeconds Delay before the first poll, the interval by default
         */
        fun start(
            now: LocalDateTime,
            intervalSeconds: Int,
            timeoutSeconds: Int,
            firstPollDelaySeconds: Int = intervalSeconds,
        ) = NotificationPollingState(
            intervalSeconds = intervalSeconds,
            timeoutSeconds = timeoutSeconds,
            deadline = now.plusSeconds(timeoutSeconds.toLong()),
            nextPollAt = now.plusSeconds(firstPollDelaySeconds.toLong()),
        )

        /**
         * Reads the state from the output of a record, if any.
         */
        fun of(output: JsonNode?): NotificationPollingState? =
            output?.get(FIELD)?.takeIf { it.isObject }?.parseOrNull<NotificationPollingState>()

        /**
         * Sets the state into an output.
         */
        fun JsonNode?.withPollingState(state: NotificationPollingState): JsonNode {
            val node = (this?.deepCopy() as? ObjectNode) ?: JsonNodeFactory.instance.objectNode()
            node.set(FIELD, state.asJson())
            return node
        }
    }
}
