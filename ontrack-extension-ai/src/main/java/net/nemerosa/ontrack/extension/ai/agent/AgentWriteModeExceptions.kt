package net.nemerosa.ontrack.extension.ai.agent

import net.nemerosa.ontrack.model.exceptions.InputException
import net.nemerosa.ontrack.model.exceptions.NotFoundException

/**
 * A mode above the ceiling of its channel
 */
class AgentWriteModeAboveCeilingException(channel: AgentChannel, mode: AgentWriteMode, ceiling: AgentWriteMode) :
    InputException(
        "The write mode ${mode.label} is above the ceiling of the ${channel.name} channel (${ceiling.label}), " +
                "set by the administrators."
    )

/**
 * An agent not visible to the current user, or no agent at all
 */
class AgentWriteModeAgentNotFoundException(agentId: Int) :
    NotFoundException("Agent not found or not yours: $agentId")

/**
 * A mode set for an agent on a channel agents do not use - the chat (#2311)
 */
class AgentWriteModeAgentChannelException(channel: AgentChannel) :
    InputException("An agent does not use the ${channel.name} channel: it has no write mode for it.")

/**
 * An agent setting its own mode
 */
class AgentWriteModeSelfAgentException :
    InputException("An agent does not set its own write mode: its owner does, on the page of the agent.")

/**
 * An agent action which does not exist, or which the current user may not see or decide: an
 * administrator does not decide for someone else (#2305)
 */
class AgentActionNotFoundException(id: String) :
    NotFoundException("Agent action not found or not yours: $id")

/**
 * An agent action decided by an agent, or by a read-only caller: only a person, in Yontrack,
 * decides
 */
class AgentActionDecisionByAgentException :
    InputException("An agent action is approved or rejected by its owner, a person, in Yontrack - not by an agent nor through a read-only token.")

/**
 * An agent action already decided
 */
class AgentActionAlreadyDecidedException(status: AgentActionStatus) :
    InputException("The agent action is already ${status.name.lowercase()}: it is decided once only.")

/**
 * An agent action decided after its expiry
 */
class AgentActionExpiredException :
    InputException("The agent action has expired: it can no longer be approved. Ask the agent to do it again.")

/**
 * An agent action approved after the write mode of its requester was lowered to read-only
 */
class AgentActionWritesNotEnabledException(mode: AgentWriteMode) :
    InputException("Writes are no longer enabled for the requester of the action (mode: ${mode.label}): it cannot run.")
