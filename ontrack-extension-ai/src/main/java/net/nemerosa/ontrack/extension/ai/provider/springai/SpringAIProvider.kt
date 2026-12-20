package net.nemerosa.ontrack.extension.ai.provider.springai

import net.nemerosa.ontrack.extension.ai.provider.AIAssistantMessage
import net.nemerosa.ontrack.extension.ai.provider.AIConversation
import net.nemerosa.ontrack.extension.ai.provider.AIMessage
import net.nemerosa.ontrack.extension.ai.provider.AIProvider
import net.nemerosa.ontrack.extension.ai.provider.AIProviderCallException
import net.nemerosa.ontrack.extension.ai.provider.AIProviderException
import net.nemerosa.ontrack.extension.ai.provider.AIReply
import net.nemerosa.ontrack.extension.ai.provider.AITokenUsage
import net.nemerosa.ontrack.extension.ai.provider.AIToolCall
import net.nemerosa.ontrack.extension.ai.provider.AIToolDeclaration
import net.nemerosa.ontrack.extension.ai.provider.AIToolResultMessage
import net.nemerosa.ontrack.extension.ai.provider.AIUserMessage
import net.nemerosa.ontrack.json.parseAsJson
import org.slf4j.LoggerFactory
import org.springframework.ai.chat.messages.AssistantMessage
import org.springframework.ai.chat.messages.Message
import org.springframework.ai.chat.messages.SystemMessage
import org.springframework.ai.chat.messages.ToolResponseMessage
import org.springframework.ai.chat.messages.UserMessage
import org.springframework.ai.chat.messages.part.ToolResultPart
import org.springframework.ai.chat.model.ChatModel
import org.springframework.ai.chat.model.ChatResponse
import org.springframework.ai.chat.prompt.ChatOptions
import org.springframework.ai.chat.prompt.Prompt
import org.springframework.ai.tool.ToolCallback
import org.springframework.ai.tool.definition.ToolDefinition
import tools.jackson.databind.JsonNode

/**
 * What a provider kind gives to [SpringAIProvider]: the options of one call.
 */
fun interface SpringAIOptionsFactory {
    /**
     * @param model Model to call
     * @param tools Tools declared to the model, never executed by Spring AI
     * @param outputSchema JSON schema of the final answer, if any
     */
    fun options(model: String, tools: List<ToolCallback>, outputSchema: String?): ChatOptions
}

/**
 * An [AIProvider] on a Spring AI [ChatModel], built by the factory of its kind: the mapping of our
 * conversation to Spring AI's messages, and of its response to our reply, is the same for every
 * kind.
 *
 * One call is one `ChatModel.call`: in Spring AI 2.x the model does not execute the tools, it
 * returns the calls. The text and the tool calls are read from every generation of the response,
 * never from the first one only, and the token usage from its metadata
 * (`doc/dev-guide/backend/ai-spring-ai.md`).
 *
 * @property kind Kind of the provider
 * @property chatModel Model, built by the factory
 * @property optionsFactory Options of a call
 * @property errors Mapping of the errors of the SDK
 * @property resources Clients to close with the provider
 */
class SpringAIProvider(
    override val kind: String,
    private val chatModel: ChatModel,
    private val optionsFactory: SpringAIOptionsFactory,
    private val errors: AIProviderErrors,
    private val resources: List<AutoCloseable> = emptyList(),
) : AIProvider, AutoCloseable {

    private val logger = LoggerFactory.getLogger(SpringAIProvider::class.java)

    override fun call(model: String, conversation: AIConversation): AIReply {
        val prompt = Prompt(
            messages(conversation),
            optionsFactory.options(
                model = model,
                tools = conversation.tools.map { DeclaredTool(it) },
                outputSchema = conversation.outputSchema?.toString(),
            )
        )
        val response = try {
            chatModel.call(prompt)
        } catch (ex: AIProviderException) {
            throw ex
        } catch (ex: Exception) {
            throw errors.map(model, ex)
        }
        return reply(response)
    }

    private fun messages(conversation: AIConversation): List<Message> =
        listOfNotNull(conversation.systemPrompt.takeIf { it.isNotBlank() }?.let { SystemMessage(it) }) +
                conversation.messages.map { message(it) }

    private fun message(message: AIMessage): Message = when (message) {
        is AIUserMessage -> UserMessage(message.text)

        // Built once: in Spring AI 2.1, these setters replace the parts of their type
        is AIAssistantMessage -> AssistantMessage.builder()
            .content(message.text)
            .toolCalls(message.toolCalls.map {
                AssistantMessage.ToolCall(it.id, TOOL_CALL_TYPE, it.name, it.arguments.toString())
            })
            .build()

        is AIToolResultMessage -> ToolResponseMessage.builder()
            .results(message.results.map {
                ToolResultPart.of(ToolResponseMessage.ToolResponse(it.toolCallId, it.name, it.content))
            })
            .build()
    }

    private fun reply(response: ChatResponse): AIReply {
        val outputs = response.results.map { it.output }
        val text = outputs.mapNotNull { it.text }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .ifEmpty { null }
        val toolCalls = outputs.flatMap { it.toolCalls }.map {
            AIToolCall(id = it.id(), name = it.name(), arguments = arguments(it))
        }
        val usage = response.metadata.usage
        return AIReply(
            text = text,
            toolCalls = toolCalls,
            usage = AITokenUsage(
                inputTokens = usage?.promptTokens?.toLong() ?: 0,
                outputTokens = usage?.completionTokens?.toLong() ?: 0,
            ),
        )
    }

    private fun arguments(call: AssistantMessage.ToolCall): JsonNode {
        val arguments = call.arguments()
        return if (arguments.isNullOrBlank()) {
            "{}".parseAsJson()
        } else {
            try {
                arguments.parseAsJson()
            } catch (ex: Exception) {
                throw AIProviderCallException(kind, null, ex)
            }
        }
    }

    override fun close() {
        resources.forEach {
            try {
                it.close()
            } catch (ex: Exception) {
                logger.warn("Could not close a client of the {} provider", kind, ex)
            }
        }
    }

    /**
     * A tool declared to the model. Spring AI never calls it: the engine runs the tools.
     */
    private class DeclaredTool(declaration: AIToolDeclaration) : ToolCallback {
        private val definition: ToolDefinition = ToolDefinition.builder()
            .name(declaration.name)
            .description(declaration.description)
            .inputSchema(declaration.inputSchema.toString())
            .build()

        override fun getToolDefinition(): ToolDefinition = definition

        override fun call(toolInput: String): String =
            throw IllegalStateException("The tools are run by the engine, never by Spring AI")
    }

    companion object {
        private const val TOOL_CALL_TYPE = "function"
    }
}
