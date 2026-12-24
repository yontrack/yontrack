package net.nemerosa.ontrack.extension.ai.tool

import net.nemerosa.ontrack.common.BaseException
import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.provider.AIToolCall
import net.nemerosa.ontrack.extension.ai.provider.AIToolResult
import net.nemerosa.ontrack.extension.ai.session.AIAssistantDefinition
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.security.SecurityService
import org.slf4j.LoggerFactory
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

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
 *
 * Each call runs on a virtual thread of its own, carrying the security context of the caller, and
 * is given [AIConfigProperties.toolTimeout] to answer (#2276). A call taking longer is interrupted
 * and abandoned - a tool ignoring the interruption may run on, read-only, its result discarded - and
 * the model is told the tool did not answer in time: a tool which never returns does not hold the
 * turn, nor the lock on its session. The caller interrupted while it waits cancels the call, and
 * the interruption is rethrown.
 */
@Component
class AIToolExecutor(
    private val toolRegistry: AIToolRegistry,
    private val securityService: SecurityService,
    private val config: AIConfigProperties,
) {

    private val logger = LoggerFactory.getLogger(AIToolExecutor::class.java)

    /**
     * Runs one tool call.
     *
     * @param definition Assistant whose model called the tool
     * @param call Call of the tool
     * @param sessionId ID of the session whose turn calls the tool, for the logs
     * @return Result of the call, truncated
     */
    fun execute(definition: AIAssistantDefinition, call: AIToolCall, sessionId: String): AIToolResult {
        val content = runWithTimeout(definition, call, sessionId)
        return AIToolResult(
            toolCallId = call.id,
            name = call.name,
            content = truncate(content, config.toolResultMaxSize),
        )
    }

    /**
     * Runs the call on a virtual thread, as the current user, waiting for it at most
     * [AIConfigProperties.toolTimeout].
     *
     * @throws InterruptedException When the calling thread is interrupted while it waits: left to
     * the engine, for the redelivery to resume the turn
     */
    private fun runWithTimeout(definition: AIAssistantDefinition, call: AIToolCall, sessionId: String): String {
        // Created on the calling thread, to carry its security context
        val runner = securityService.runner { _: Unit -> run(definition, call) }
        val task = FutureTask { runner(Unit) }
        Thread.ofVirtual().name("ai-tool").start(task)
        return try {
            task.get(config.toolTimeout.toNanos(), TimeUnit.NANOSECONDS)
        } catch (_: TimeoutException) {
            task.cancel(true)
            logger.warn("The AI tool `${call.name}` of the session $sessionId did not answer within ${config.toolTimeout}: abandoned")
            errorContent(timeoutMessage(call.name, config.toolTimeout))
        } catch (ex: ExecutionException) {
            when (val cause = ex.cause) {
                is Exception -> errorContent(errorMessage(call, cause))
                null -> throw ex
                else -> throw cause
            }
        } catch (ex: InterruptedException) {
            task.cancel(true)
            throw ex
        }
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
         * What the model is told of a call which did not answer in time.
         */
        private fun timeoutMessage(tool: String, timeout: Duration): String =
            "The tool `$tool` did not answer within ${describe(timeout)}. " +
                    "Call it with a narrower input, or answer without it."

        private fun describe(timeout: Duration): String {
            val seconds = timeout.seconds
            return when {
                timeout.toMillis() % 1000 != 0L -> "${timeout.toMillis()} milliseconds"
                seconds == 1L -> "1 second"
                else -> "$seconds seconds"
            }
        }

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
