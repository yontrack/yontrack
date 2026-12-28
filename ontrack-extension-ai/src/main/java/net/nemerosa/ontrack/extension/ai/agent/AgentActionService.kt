package net.nemerosa.ontrack.extension.ai.agent

import net.nemerosa.ontrack.extension.ai.tool.AIToolOutcome
import tools.jackson.databind.JsonNode

/**
 * What a channel knows of a call, beyond the security context.
 *
 * @property clientName Name of the client, when known
 * @property agentSession Session the call belongs to, when the channel knows it - the conversation of
 * the chat (#2311). When null, the agent session of the actor, if any.
 * @property agentSessionLink Link to that session, if any
 */
data class AgentActionContext(
    val clientName: String? = null,
    val agentSession: String? = null,
    val agentSessionLink: String? = null,
)

/**
 * Told of every decision of a person on a pending [agent action][AgentAction] (#2311): its approval,
 * once the action ran, and its rejection - not its expiry, which no one decided. The chat starts a
 * follow-up turn of the conversation which asked for it.
 *
 * Called after the decision is committed, as the person who decided: a listener failing is logged,
 * and changes nothing of the decision.
 */
interface AgentActionDecisionListener {

    /**
     * An action was decided
     *
     * @param record The action, once run when approved: `EXECUTED`, `FAILED` or `REJECTED`
     */
    fun onDecided(record: AgentActionRecord)
}

/**
 * Outcome of a write asked for through [AgentActionService.run].
 *
 * @property outcome Result of the tool, or the reason of its failure or of its refusal, meant for
 * the caller. In `confirm` mode, the [pending action][AgentActionPending], as JSON.
 * @property actionId ID of the recorded action, null when the write was refused before being
 * recorded - the mode does not allow it, no such tool, an invalid input
 * @property pending Whether the write waits for an approval (`confirm` mode): the outcome is then the
 * pending action, and [instructions] tell the model what to do next
 * @property instructions What the caller - the model - is asked to do, for a pending action
 * @property pendingAction The pending action, for a channel which asks for the approval itself
 * (#2306) - null unless [pending]
 */
data class AgentActionResult(
    val outcome: AIToolOutcome,
    val actionId: String?,
    val pending: Boolean = false,
    val instructions: String? = null,
    val pendingAction: AgentActionPending? = null,
)

/**
 * What a write returns in `confirm` mode (#2305): the action waits for the approval of its owner,
 * in Yontrack.
 *
 * @property status Always `pending`
 * @property id ID of the action, for `get_pending_action`
 * @property summary The action, for a human
 * @property url Page of the agent actions in Yontrack, where the owner approves it
 * @property expiresAt When it expires: UTC, ISO 8601
 */
data class AgentActionPending(
    val status: String,
    val id: String,
    val summary: String,
    val url: String,
    val expiresAt: String,
)

/**
 * The only entry point for running a [write tool][net.nemerosa.ontrack.extension.ai.tool.AIWriteTool]
 * (ADR 0026): it resolves the write mode of the caller, records the [agent action][AgentAction], runs
 * it as the caller - not narrowed to read-only - and records its outcome, posting its event.
 *
 * In `confirm` mode, the action waits for its owner: [approve] runs the stored call, as its
 * requester; [reject] and the expiry close it without running it.
 */
interface AgentActionService {

    /**
     * Runs a write tool for the current user.
     *
     * In `auto` mode, the action is recorded, run, then marked `EXECUTED` or `FAILED`. In `confirm`
     * mode, it is recorded `PENDING`, and nothing runs. In `read-only` mode, the write is refused,
     * and nothing is recorded.
     *
     * @param channel Channel of the call
     * @param tool Name of the write tool
     * @param arguments Input of the call
     * @param context What the channel knows of the call
     * @return Outcome of the write, never throwing for a refusal or a failure of the tool
     */
    fun run(channel: AgentChannel, tool: String, arguments: JsonNode, context: AgentActionContext): AgentActionResult

    /**
     * Approves a pending action, and runs it: the stored call, with its stored arguments, as its
     * requester - narrowed by the agent policy for an agent - then marks it `EXECUTED` or `FAILED`.
     *
     * Only its owner decides: the requester, or the owner of the agent which asked for it - not an
     * administrator for someone else, never an agent nor a read-only caller. Once only.
     *
     * @param id ID of the action
     * @return The action, once run
     * @throws AgentActionNotFoundException When the action does not exist, or is not the current user's
     * @throws AgentActionDecisionByAgentException When the current user is an agent, or read-only
     * @throws AgentActionAlreadyDecidedException When the action is not pending any more
     * @throws AgentActionExpiredException When the action has expired
     * @throws AgentActionWritesNotEnabledException When the requester is now in `read-only` mode
     */
    fun approve(id: String): AgentActionRecord

    /**
     * Rejects a pending action: it never runs. Same rules as [approve].
     *
     * @param id ID of the action
     * @return The action, rejected
     */
    fun reject(id: String): AgentActionRecord

    /**
     * Marks expired the pending actions past their expiry, posting their events.
     *
     * @return Number of actions marked
     */
    fun expire(): Int

    /**
     * The pending response of an action the current user asked for, as [run] returned it - while the
     * action is still pending (#2306)
     *
     * @param id ID of the action
     * @return The pending response, null when the action does not exist, was asked for by someone
     * else, or is not pending any more
     */
    fun findPending(id: String): AgentActionResult?

    /**
     * An action the current user asked for - as an agent, or as a person
     *
     * @param id ID of the action
     * @return The action, null when it does not exist or was asked for by someone else
     */
    fun findRequestedAction(id: String): AgentActionRecord?

    /**
     * Pending actions of the current user, not expired: its own, and those of the agents it owns
     * (only its own for an agent), the most recent first
     */
    fun getPendingActions(): List<AgentActionRecord>

    /**
     * Number of [pending actions][getPendingActions] of the current user
     */
    fun getPendingCount(): Int

    /**
     * Actions of the current user - its own, and those of the agents it owns - over the last 7 days,
     * the most recent first
     *
     * @param status Only this status
     */
    fun getHistory(status: AgentActionStatus?): List<AgentActionRecord>

    /**
     * Every action kept, for the audit: needs the
     * [AgentActionsAudit][net.nemerosa.ontrack.extension.ai.security.AgentActionsAudit] function.
     *
     * @param filter Filter
     * @param offset Index of the first action
     * @param size Number of actions at most
     */
    fun audit(filter: AgentActionAuditFilter, offset: Int, size: Int): AgentActionPage

    /**
     * Deletes the actions older than the retention period
     * (`ontrack.config.extension.ai.agent-actions.retention`).
     *
     * @return Number of actions deleted
     */
    fun purge(): Int
}
