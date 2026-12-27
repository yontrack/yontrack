package net.nemerosa.ontrack.extension.ai.agent

import net.nemerosa.ontrack.model.security.Actor
import tools.jackson.databind.JsonNode
import java.time.LocalDateTime

/**
 * Status of an [agent action][AgentAction].
 *
 * In `auto` mode, an action is created [APPROVED] - by the mode itself, no one deciding - then run,
 * then marked [EXECUTED] or [FAILED]: an action left [APPROVED] was interrupted while it ran.
 *
 * In `confirm` mode (#2305), an action is created [PENDING], then decided once by its owner -
 * [APPROVED], then run and [EXECUTED] or [FAILED]; or [REJECTED] - or [EXPIRED] when no one decided
 * in time.
 */
enum class AgentActionStatus {
    /** Waiting for the approval of its requester (confirm mode) */
    PENDING,

    /** Approved, about to run */
    APPROVED,

    /** Rejected by its requester (confirm mode) */
    REJECTED,

    /** Not decided in time (confirm mode) */
    EXPIRED,

    /** Run, and succeeded */
    EXECUTED,

    /** Run, and failed */
    FAILED;

    /** Whether the action is over: nothing changes it any more */
    val final: Boolean get() = this != PENDING && this != APPROVED
}

/**
 * One write an agent asked for through a [channel][AgentChannel], recorded whatever the mode
 * (ADR 0026).
 *
 * @property id UUID of the action
 * @property accountId Account which called - the agent, or the person
 * @property ownerId Account accountable for it: the owner of the agent, or the account itself
 * @property channel Channel of the call
 * @property tool Name of the write tool
 * @property arguments Arguments of the call
 * @property hash SHA-256 of the tool and of its canonical arguments
 * @property summary The action, for a human
 * @property clientName Name of the client, when known
 * @property agentSession Agent session given by the agent, if any
 * @property agentSessionLink Link to the agent session, if any
 * @property projectId Project the arguments resolve to, if any
 * @property status Status
 * @property created When the action was asked for
 * @property decided When it was decided
 * @property decidedBy Who decided, null when the mode did (auto)
 * @property executed When it ran
 * @property result Result, truncated as the results of the tools are
 * @property error Error, truncated as well
 * @property expires When a [pending][AgentActionStatus.PENDING] action expires - null in `auto` mode
 * @property actor How the requester got in, which an approved action runs with - null for the
 * actions recorded before #2305
 */
data class AgentAction(
    val id: String,
    val accountId: Int,
    val ownerId: Int,
    val channel: AgentChannel,
    val tool: String,
    val arguments: JsonNode,
    val hash: String,
    val summary: String,
    val clientName: String?,
    val agentSession: String?,
    val agentSessionLink: String?,
    val projectId: Int?,
    val status: AgentActionStatus,
    val created: LocalDateTime,
    val decided: LocalDateTime?,
    val decidedBy: Int?,
    val executed: LocalDateTime?,
    val result: String?,
    val error: String?,
    val expires: LocalDateTime? = null,
    val actor: Actor? = null,
)

/**
 * An [agent action][AgentAction], with the names of the accounts and of the project it refers to,
 * as the pages of the agent actions show it.
 *
 * @property action The action
 * @property account Email of the account which asked for it - the agent, or the person
 * @property accountName Display name of that account
 * @property agent Whether that account is an agent
 * @property owner Email of the account accountable for it
 * @property decidedBy Email of the account which decided, null when the mode did, or no one yet
 * @property project Name of the project of the action, if any
 */
data class AgentActionRecord(
    val action: AgentAction,
    val account: String,
    val accountName: String,
    val agent: Boolean,
    val owner: String,
    val decidedBy: String?,
    val project: String?,
)

/**
 * Filter of the audit of the agent actions - every criterion optional.
 *
 * @property owner Part of the email or of the name of the account accountable for the actions
 * @property agent Part of the email or of the name of the agent which asked for them
 * @property status Status of the actions
 * @property project Name of the project of the actions
 */
data class AgentActionAuditFilter(
    val owner: String? = null,
    val agent: String? = null,
    val status: AgentActionStatus? = null,
    val project: String? = null,
)

/**
 * A page of agent actions.
 *
 * @property items The actions of the page, the most recent first
 * @property total Number of actions matching the filter
 */
data class AgentActionPage(
    val items: List<AgentActionRecord>,
    val total: Int,
)
