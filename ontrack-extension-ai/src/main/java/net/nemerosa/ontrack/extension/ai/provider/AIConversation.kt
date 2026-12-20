package net.nemerosa.ontrack.extension.ai.provider

import com.fasterxml.jackson.annotation.JsonIgnore
import tools.jackson.databind.JsonNode

/**
 * What is sent to a model in one call.
 *
 * @property systemPrompt System prompt
 * @property messages Messages of the conversation, oldest first
 * @property tools Tools the model may call
 * @property outputSchema JSON schema the final answer must follow, if any
 */
data class AIConversation(
    val systemPrompt: String,
    val messages: List<AIMessage>,
    val tools: List<AIToolDeclaration> = emptyList(),
    val outputSchema: JsonNode? = null,
)

/**
 * Message of a conversation.
 */
sealed interface AIMessage

/**
 * Message written by the user.
 */
data class AIUserMessage(
    val text: String,
) : AIMessage

/**
 * Earlier reply of the model, sent back as part of the history: its text and the tools it called.
 */
data class AIAssistantMessage(
    val text: String?,
    val toolCalls: List<AIToolCall> = emptyList(),
) : AIMessage

/**
 * Results of the tools called by the previous [AIAssistantMessage].
 */
data class AIToolResultMessage(
    val results: List<AIToolResult>,
) : AIMessage

/**
 * Tool a model may call.
 *
 * @property name Name of the tool
 * @property description What the tool does, for the model
 * @property inputSchema JSON schema of the arguments of the tool
 */
data class AIToolDeclaration(
    val name: String,
    val description: String,
    val inputSchema: JsonNode,
)

/**
 * Call of a tool by the model.
 *
 * @property id ID given by the model, which the result refers to
 * @property name Name of the tool
 * @property arguments Arguments of the call, as JSON
 */
data class AIToolCall(
    val id: String,
    val name: String,
    val arguments: JsonNode,
)

/**
 * Result of a tool call.
 *
 * @property toolCallId ID of the [AIToolCall]
 * @property name Name of the tool
 * @property content Result, as text (usually JSON)
 */
data class AIToolResult(
    val toolCallId: String,
    val name: String,
    val content: String,
)

/**
 * Reply of a model to one call: a text, tool calls, or both.
 *
 * @property text Text of the reply, if any
 * @property toolCalls Tools the model asks to call - none for a final answer
 * @property usage Tokens used by this call
 */
data class AIReply(
    val text: String? = null,
    val toolCalls: List<AIToolCall> = emptyList(),
    val usage: AITokenUsage = AITokenUsage(),
)

/**
 * Tokens used by one call.
 *
 * @property inputTokens Tokens of the request (prompt)
 * @property outputTokens Tokens of the reply (completion)
 */
data class AITokenUsage(
    val inputTokens: Long = 0,
    val outputTokens: Long = 0,
) {
    /**
     * Total of the input and output tokens.
     */
    @get:JsonIgnore
    val totalTokens: Long
        get() = inputTokens + outputTokens
}
