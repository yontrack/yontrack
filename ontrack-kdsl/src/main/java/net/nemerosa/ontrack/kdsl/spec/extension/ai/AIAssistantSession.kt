package net.nemerosa.ontrack.kdsl.spec.extension.ai

import net.nemerosa.ontrack.kdsl.connector.Connected
import net.nemerosa.ontrack.kdsl.connector.Connector
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.fragment.AIAssistantSessionFragment
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.AIAssistantCap
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.AIAssistantSessionState
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.AIAssistantSessionStepKind
import tools.jackson.databind.JsonNode
import java.time.Duration

/**
 * Whether the assistant is available to the current user, and with which models.
 */
data class AIAssistantAvailability(
    val available: Boolean,
    val models: List<String>,
    val defaultModel: String?,
)

/**
 * Daily token budget of the current user, across all their sessions.
 *
 * @property resetsAt Next midnight UTC, ISO 8601
 */
data class AIAssistantDailyBudget(
    val budget: Int,
    val used: Int,
    val remaining: Int,
    val exhausted: Boolean,
    val resetsAt: String,
)

/**
 * What a session is about: a type, and an ID within that type.
 */
data class AIAssistantSessionContext(
    val type: String,
    val id: String,
)

/**
 * A session of the current user, as it was when it was read: [refresh] reads it again.
 *
 * @property steps All the steps of the session, by turn, then by number
 */
class AIAssistantSession(
    connector: Connector,
    val id: String,
    val assistant: String,
    val model: String,
    val state: AIAssistantSessionState,
    val created: String,
    val lastActivity: String,
    val inputTokens: Int,
    val outputTokens: Int,
    val totalTokens: Int,
    val title: String?,
    val context: AIAssistantSessionContext?,
    val steps: List<AIAssistantSessionStep>,
) : Connected(connector) {

    /**
     * Sends a message: a new turn, processed in the background. Returns at once, with the session
     * running: [waitForIdle] waits for the end of the turn.
     */
    fun send(text: String, context: AIAssistantSessionContext? = null): AIAssistantSession =
        AIAssistantMgt(connector).sendMessage(id, text, context)

    /**
     * Sends a message, and waits for the end of its turn.
     *
     * @return The session once its turn is over, with its steps
     */
    fun sendAndWait(
        text: String,
        timeout: Duration = DEFAULT_TIMEOUT,
        context: AIAssistantSessionContext? = null,
    ): AIAssistantSession {
        send(text, context)
        return waitForIdle(timeout)
    }

    /**
     * The session as it is now, `null` when it is gone.
     */
    fun refresh(): AIAssistantSession? = AIAssistantMgt(connector).findSession(id)

    /**
     * Polls the session until no turn is being processed.
     *
     * @throws IllegalStateException When the session is gone, or still running after [timeout]
     */
    fun waitForIdle(timeout: Duration = DEFAULT_TIMEOUT): AIAssistantSession {
        val deadline = System.nanoTime() + timeout.toNanos()
        while (true) {
            val session = refresh() ?: error("The assistant session $id is gone")
            if (session.state == AIAssistantSessionState.IDLE) {
                return session
            }
            check(System.nanoTime() < deadline) {
                "The assistant session $id is still running after $timeout. Its steps: " +
                        session.steps.joinToString("; ") { "${it.turn}/${it.number} ${it.kind} ${it.text ?: ""}" }
            }
            Thread.sleep(POLL_INTERVAL.toMillis())
        }
    }

    /**
     * Steps of one turn.
     */
    fun turn(turn: Int): List<AIAssistantSessionStep> = steps.filter { it.turn == turn }

    /**
     * Deletes the session, with its steps. Its tokens stay in the daily budget of its owner.
     */
    fun delete() {
        AIAssistantMgt(connector).deleteSession(id)
    }

    companion object {
        /** Time a turn is given by default */
        val DEFAULT_TIMEOUT: Duration = Duration.ofSeconds(60)

        private val POLL_INTERVAL: Duration = Duration.ofMillis(250)
    }
}

/**
 * A step of a session.
 *
 * @property text Message of the user, text of the model reply, message of an error or of a cap
 * @property cap For a cap reached, which one
 * @property context For a message of the user, what it was sent about
 */
data class AIAssistantSessionStep(
    val number: Int,
    val turn: Int,
    val kind: AIAssistantSessionStepKind,
    val timestamp: String,
    val text: String?,
    val toolCalls: List<AIAssistantToolCall>,
    val toolResults: List<AIAssistantToolResult>,
    val inputTokens: Int,
    val outputTokens: Int,
    val cap: AIAssistantCap?,
    val context: AIAssistantSessionContext? = null,
)

/**
 * A call of a tool by the model.
 */
data class AIAssistantToolCall(
    val id: String,
    val name: String,
    val arguments: JsonNode?,
)

/**
 * The result of a tool call, as text - usually JSON.
 */
data class AIAssistantToolResult(
    val toolCallId: String,
    val name: String,
    val content: String,
)

internal fun AIAssistantSessionFragment.toSession(connector: Connector) = AIAssistantSession(
    connector = connector,
    id = id,
    assistant = assistant,
    model = model,
    state = state,
    created = created,
    lastActivity = lastActivity,
    inputTokens = inputTokens,
    outputTokens = outputTokens,
    totalTokens = totalTokens,
    title = title,
    context = context?.let { AIAssistantSessionContext(type = it.type, id = it.id) },
    steps = steps.map { step ->
        AIAssistantSessionStep(
            number = step.number,
            turn = step.turn,
            kind = step.kind,
            timestamp = step.timestamp,
            text = step.text,
            toolCalls = step.toolCalls.map { AIAssistantToolCall(id = it.id, name = it.name, arguments = it.arguments) },
            toolResults = step.toolResults.map {
                AIAssistantToolResult(toolCallId = it.toolCallId, name = it.name, content = it.content)
            },
            inputTokens = step.inputTokens,
            outputTokens = step.outputTokens,
            cap = step.cap,
            context = step.context?.let { AIAssistantSessionContext(type = it.type, id = it.id) },
        )
    },
)
