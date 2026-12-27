package net.nemerosa.ontrack.extension.ai.agent

import net.nemerosa.ontrack.extension.ai.tool.AIToolOutcome
import tools.jackson.databind.JsonNode

/**
 * What a channel knows of a call, beyond the security context.
 *
 * @property clientName Name of the client, when known
 */
data class AgentActionContext(
    val clientName: String? = null,
)

/**
 * Outcome of a write asked for through [AgentActionService.run].
 *
 * @property outcome Result of the tool, or the reason of its failure or of its refusal, meant for
 * the caller
 * @property actionId ID of the recorded action, null when the write was refused before being
 * recorded - the mode does not allow it, no such tool, an invalid input
 */
data class AgentActionResult(
    val outcome: AIToolOutcome,
    val actionId: String?,
)

/**
 * The only entry point for running a [write tool][net.nemerosa.ontrack.extension.ai.tool.AIWriteTool]
 * (ADR 0026): it resolves the write mode of the caller, records the [agent action][AgentAction], runs
 * it as the caller - not narrowed to read-only - and records its outcome, posting its event.
 */
interface AgentActionService {

    /**
     * Runs a write tool for the current user.
     *
     * In `auto` mode, the action is recorded, run, then marked `EXECUTED` or `FAILED`. In any other
     * mode - `confirm` included, until its own issue - the write is refused, and nothing is recorded.
     *
     * @param channel Channel of the call
     * @param tool Name of the write tool
     * @param arguments Input of the call
     * @param context What the channel knows of the call
     * @return Outcome of the write, never throwing for a refusal or a failure of the tool
     */
    fun run(channel: AgentChannel, tool: String, arguments: JsonNode, context: AgentActionContext): AgentActionResult

    /**
     * Deletes the actions older than the retention period
     * (`ontrack.config.extension.ai.agent-actions.retention`).
     *
     * @return Number of actions deleted
     */
    fun purge(): Int
}
