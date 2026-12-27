package net.nemerosa.ontrack.extension.ai.agent

import tools.jackson.databind.JsonNode
import java.time.LocalDateTime

/**
 * Status of an [agent action][AgentAction].
 *
 * In `auto` mode, an action is created [APPROVED] - by the mode itself, no one deciding - then run,
 * then marked [EXECUTED] or [FAILED]: an action left [APPROVED] was interrupted while it ran. The
 * other statuses belong to the `confirm` mode, in its own issue.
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
    FAILED,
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
)
