package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.extension.ai.provider.AIToolCall
import net.nemerosa.ontrack.extension.ai.provider.AIToolResult
import com.fasterxml.jackson.annotation.JsonIgnore
import java.time.LocalDateTime

/**
 * Assistant session: one conversation between a user and an AI assistant, made of turns. It is
 * stored, belongs to its user, and is visible to nobody else - not even an administrator.
 *
 * @property id Unique ID (a UUID)
 * @property accountId ID of the account owning the session
 * @property assistant ID of the [assistant definition][AIAssistantDefinition]
 * @property model Model the turns of the session call, one of the allowed models when it started
 * @property state Whether a turn is being processed
 * @property created When the session started
 * @property lastActivity Last message of the user, or last step stored
 * @property inputTokens Total of the input tokens of the calls to the model
 * @property outputTokens Total of the output tokens of the calls to the model
 * @property context What the session is about, if anything
 * @property lastTurn Number of the last turn, 0 when there is none
 * @property completedTurn Number of the last turn which is over
 * @property lastStep Number of the last step stored, 0 when there is none
 */
data class AIAssistantSession(
    val id: String,
    val accountId: Int,
    val assistant: String,
    val model: String,
    val state: AIAssistantSessionState,
    val created: LocalDateTime,
    val lastActivity: LocalDateTime,
    val inputTokens: Long,
    val outputTokens: Long,
    val context: AIAssistantSessionContext?,
    val lastTurn: Int,
    val completedTurn: Int,
    val lastStep: Int,
) {
    /** Total of the tokens of the calls to the model */
    val totalTokens: Long get() = inputTokens + outputTokens

    /** Number of the next turn to process, null when every turn is over */
    val pendingTurn: Int? get() = (completedTurn + 1).takeIf { it <= lastTurn }
}

/**
 * Link of a session to what it is about, kept generic: a type, owned by the feature which starts
 * the session (for example a draft of a widget definition), and an ID within that type. The engine
 * does not interpret it.
 *
 * @property type Type of what the session is about. At most 100 characters.
 * @property id ID of what the session is about, within the type. At most 200 characters.
 */
data class AIAssistantSessionContext(
    val type: String,
    val id: String,
)

/**
 * Whether a turn of a session is being processed.
 */
enum class AIAssistantSessionState {
    /** No turn being processed: the session waits for a message */
    IDLE,

    /** A turn is being processed, or waiting to be */
    RUNNING,
}

/**
 * Step of a session, stored as soon as it happens, so that the client sees the turn progress
 * by polling.
 *
 * @property number Order in which the step was stored, from 1, per session. A client polls the steps
 * after the last number it got.
 * @property turn Turn the step belongs to, from 1. Within a session, the steps are shown by turn,
 * then by number: the message of a turn sent while the previous one is processed is stored before
 * the reply to that previous one.
 * @property kind Kind of the step
 * @property timestamp When it was stored
 * @property text Message of the user, text of the model reply, message of an error
 * @property toolCalls Tools the model asked to call, for a model reply
 * @property toolResults Results of the tools, for tool results
 * @property inputTokens Input tokens of the call to the model, for a model reply
 * @property outputTokens Output tokens of the call to the model, for a model reply
 */
data class AIAssistantSessionStep(
    val number: Int,
    val turn: Int,
    val kind: AIAssistantSessionStepKind,
    val timestamp: LocalDateTime,
    val text: String?,
    val toolCalls: List<AIToolCall> = emptyList(),
    val toolResults: List<AIToolResult> = emptyList(),
    val inputTokens: Long = 0,
    val outputTokens: Long = 0,
)

/**
 * Kind of a [step][AIAssistantSessionStep].
 */
enum class AIAssistantSessionStepKind {
    /** Message of the user, the first step of a turn */
    USER_MESSAGE,

    /** Reply of the model to one call: a text, tool calls, or both */
    MODEL_REPLY,

    /** Results of the tools called by the previous model reply */
    TOOL_RESULTS,

    /** The turn failed: it is over */
    ERROR,
}

/**
 * Data of a step, as stored in its `DATA` column.
 */
data class AIAssistantSessionStepData(
    val toolCalls: List<AIToolCall> = emptyList(),
    val toolResults: List<AIToolResult> = emptyList(),
) {
    @JsonIgnore
    fun isEmpty() = toolCalls.isEmpty() && toolResults.isEmpty()
}
