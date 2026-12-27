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
 * An agent setting its own mode
 */
class AgentWriteModeSelfAgentException :
    InputException("An agent does not set its own write mode: its owner does, on the page of the agent.")
