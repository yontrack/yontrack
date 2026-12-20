package net.nemerosa.ontrack.extension.ai.tool

import net.nemerosa.ontrack.common.BaseException
import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.provider.AIToolCall
import net.nemerosa.ontrack.extension.ai.provider.AIToolResult
import net.nemerosa.ontrack.extension.ai.session.AIAssistantDefinition
import net.nemerosa.ontrack.json.asJson
import org.slf4j.LoggerFactory
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Component

/**
 * Runs the tool calls of the model, for the engine.
 *
 * Never throws for a call: whatever happens - a tool the assistant does not list, an invalid input,
 * a tool error, a refused write - is a result returned to the model, `{"error": "..."}`, so that it
 * can carry on. Every result, an error or not, is truncated to
 * [AIConfigProperties.toolResultMaxSize] characters.
 *
 * It runs the tool as the current user: the engine calls it within the turn, as the owner of the
 * session narrowed to read-only.
 */
@Component
class AIToolExecutor(
    private val toolRegistry: AIToolRegistry,
    private val config: AIConfigProperties,
) {

    private val logger = LoggerFactory.getLogger(AIToolExecutor::class.java)

    /**
     * Runs one tool call.
     *
     * @param definition Assistant whose model called the tool
     * @param call Call of the tool
     * @return Result of the call, truncated
     */
    fun execute(definition: AIAssistantDefinition, call: AIToolCall): AIToolResult {
        val content = try {
            run(definition, call)
        } catch (any: Exception) {
            if (any is InterruptedException || Thread.currentThread().isInterrupted) {
                // Left to the engine, for the redelivery to resume the turn
                throw any
            }
            errorContent(errorMessage(call, any))
        }
        return AIToolResult(
            toolCallId = call.id,
            name = call.name,
            content = truncate(content, config.toolResultMaxSize),
        )
    }

    private fun run(definition: AIAssistantDefinition, call: AIToolCall): String {
        val tool = call.name.takeIf { it in definition.tools }?.let { toolRegistry.findTool(it) }
            ?: return errorContent("The tool `${call.name}` is not available to this assistant.")
        val problems = toolRegistry.validateInput(tool.name, call.arguments)
        if (problems.isNotEmpty()) {
            return errorContent("Invalid input for the tool `${tool.name}`: ${problems.joinToString("; ")}")
        }
        return tool.execute(call.arguments).toString()
    }

    /**
     * The messages of our own exceptions, and of the refusals, are meant for the model. Any other is
     * logged, and not sent.
     */
    private fun errorMessage(call: AIToolCall, any: Exception): String =
        when (any) {
            is BaseException, is AccessDeniedException -> any.message ?: any::class.java.simpleName
            else -> {
                logger.error("The AI tool `${call.name}` failed", any)
                "The tool `${call.name}` failed on an unexpected error."
            }
        }

    private fun errorContent(message: String): String = mapOf("error" to message).asJson().toString()

    companion object {

        /**
         * Truncates the content of a result to [maxSize] characters, telling the model so.
         */
        fun truncate(content: String, maxSize: Int): String =
            if (content.length <= maxSize) {
                content
            } else {
                content.take(maxSize) + "\n[Truncated: the first $maxSize of ${content.length} characters]"
            }
    }
}
