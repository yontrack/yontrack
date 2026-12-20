package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.extension.queue.QueueAckMode
import net.nemerosa.ontrack.extension.queue.QueueMetadata
import net.nemerosa.ontrack.extension.queue.QueueProcessor
import org.springframework.stereotype.Component
import kotlin.reflect.KClass

/**
 * Message posted when the user sends a message to a session: the pending turns of the session are
 * to be processed.
 *
 * @property sessionId ID of the session
 */
data class AIAssistantSessionQueuePayload(
    val sessionId: String,
)

/**
 * Processes the turns of the assistant sessions, on any replica (ADR 0021).
 *
 * Keyed by session: the messages of a session go to the same queue, and are processed under an
 * advisory lock on the session ([AIAssistantSessionEngine]), so that the turns of a session never
 * run concurrently, across the replicas.
 *
 * Acked at the end of the processing, so that a message in hand when its replica stops is
 * redelivered to another one, which resumes the turn from its stored steps.
 *
 * The message is processed as the user who sent it, the owner of the session; the turn narrows it
 * to read-only.
 */
@Component
class AIAssistantSessionQueueProcessor(
    private val engine: AIAssistantSessionEngine,
) : QueueProcessor<AIAssistantSessionQueuePayload> {

    override val id: String = "ai-assistant-session"

    override val payloadType: KClass<AIAssistantSessionQueuePayload> = AIAssistantSessionQueuePayload::class

    override val ackMode: QueueAckMode = QueueAckMode.END

    /**
     * Four queues, so that four sessions are processed in parallel on each replica, while a session
     * always goes to the same queue.
     */
    override val defaultScale: Int = 4

    override fun isCancelled(payload: AIAssistantSessionQueuePayload): String? = null

    override fun getRoutingIdentifier(payload: AIAssistantSessionQueuePayload): String = payload.sessionId

    override fun process(payload: AIAssistantSessionQueuePayload, queueMetadata: QueueMetadata?) {
        engine.processTurns(payload.sessionId)
    }
}
