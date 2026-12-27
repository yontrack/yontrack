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
import tools.jackson.databind.JsonNode
import java.time.Duration
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Outcome of a tool called by its name, [AIToolExecutor.call].
 */
sealed interface AIToolOutcome {

    /**
     * The tool returned its [result]
     */
    data class Success(val result: JsonNode) : AIToolOutcome

    /**
     * The call failed, for a reason meant for the caller: a tool error, an invalid input, a refused
     * access, a timeout. An unexpected error is logged, and only said to have happened.
     */
    data class Failure(val message: String) : AIToolOutcome
}

/**
 * Runs the tool calls of the model, for the engine - and of the MCP server, by name.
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
        val content = if (call.name in definition.tools) {
            when (val outcome = run(call.name, "of the session $sessionId") { runTool(call.name, call.arguments) }) {
                is AIToolOutcome.Success -> outcome.result.toString()
                is AIToolOutcome.Failure -> errorContent(outcome.message)
            }
        } else {
            errorContent("The tool `${call.name}` is not available to this assistant.")
        }
        return AIToolResult(
            toolCallId = call.id,
            name = call.name,
            content = truncate(content, config.toolResultMaxSize),
        )
    }

    /**
     * Calls a registered tool by its name, outside of any assistant: what the MCP server does
     * (#2303). The tool runs as the current user - the caller narrows it to read-only - with the
     * same validation of its input and the same timeout as for an assistant. The result is not
     * truncated: the caller fits it to [AIConfigProperties.toolResultMaxSize] in its own format.
     *
     * @param name Name of the tool
     * @param arguments Input of the call
     * @return Result of the call, or the reason of its failure, meant for the caller
     * @throws InterruptedException When the calling thread is interrupted while it waits
     */
    fun call(name: String, arguments: JsonNode): AIToolOutcome =
        run(name, "called by its name") { runTool(name, arguments) }

    /**
     * Runs a [write tool][AIWriteTool] as the current user, **not** narrowed to read-only, with the
     * same timeout as a read tool (#2304). Its input must have been validated.
     *
     * Only for the [agent-action service][net.nemerosa.ontrack.extension.ai.agent.AgentActionService],
     * which records the action before and its outcome after: never call it from an adapter. A write
     * which does not answer in time is abandoned, and said to have failed - it may still complete.
     *
     * @param tool Write tool
     * @param arguments Valid input of the call
     * @return Result of the call, or the reason of its failure, meant for the caller
     * @throws InterruptedException When the calling thread is interrupted while it waits
     */
    fun callWrite(tool: AIWriteTool, arguments: JsonNode): AIToolOutcome =
        run(tool.name, "(write)") { AIToolOutcome.Success(tool.execute(arguments)) }

    /**
     * Runs the call on a virtual thread, as the current user, waiting for it at most
     * [AIConfigProperties.toolTimeout].
     *
     * @param origin Where the call comes from, for the logs
     * @throws InterruptedException When the calling thread is interrupted while it waits: left to
     * the engine, for the redelivery to resume the turn
     */
    private fun run(name: String, origin: String, code: () -> AIToolOutcome): AIToolOutcome {
        // Created on the calling thread, to carry its security context
        val runner = securityService.runner { _: Unit -> code() }
        val task = FutureTask { runner(Unit) }
        Thread.ofVirtual().name("ai-tool").start(task)
        return try {
            task.get(config.toolTimeout.toNanos(), TimeUnit.NANOSECONDS)
        } catch (_: TimeoutException) {
            task.cancel(true)
            logger.warn("The AI tool `$name` $origin did not answer within ${config.toolTimeout}: abandoned")
            AIToolOutcome.Failure(timeoutMessage(name, config.toolTimeout))
        } catch (ex: ExecutionException) {
            when (val cause = ex.cause) {
                is Exception -> AIToolOutcome.Failure(errorMessage(name, cause))
                null -> throw ex
                else -> throw cause
            }
        } catch (ex: InterruptedException) {
            task.cancel(true)
            throw ex
        }
    }

    private fun runTool(name: String, arguments: JsonNode): AIToolOutcome {
        val tool = toolRegistry.findTool(name)
            ?: return AIToolOutcome.Failure("No tool named `$name`.")
        val problems = toolRegistry.validateInput(tool.name, arguments)
        if (problems.isNotEmpty()) {
            return AIToolOutcome.Failure("Invalid input for the tool `${tool.name}`: ${problems.joinToString("; ")}")
        }
        return AIToolOutcome.Success(tool.execute(arguments))
    }

    /**
     * The messages of our own exceptions, and of the refusals, are meant for the model. Any other is
     * logged, and not sent.
     */
    private fun errorMessage(name: String, any: Exception): String =
        when (any) {
            is BaseException, is AccessDeniedException -> any.message ?: any::class.java.simpleName
            else -> {
                logger.error("The AI tool `$name` failed", any)
                "The tool `$name` failed on an unexpected error."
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
