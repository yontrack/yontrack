package net.nemerosa.ontrack.extension.ai.agent

/**
 * Write mode of an account on a channel, as its profile shows it.
 *
 * @property channel Channel
 * @property mode Mode chosen by the account - for an agent, by its owner. [AgentWriteMode.READ_ONLY]
 * when none was chosen.
 * @property ceiling Ceiling of the channel, set by the administrators
 * @property effectiveMode Mode which applies: the lowest of the two. For the current user, always
 * [AgentWriteMode.READ_ONLY] when it is read-only (a read-only token).
 */
data class AgentWriteModeInfo(
    val channel: AgentChannel,
    val mode: AgentWriteMode,
    val ceiling: AgentWriteMode,
    val effectiveMode: AgentWriteMode,
)

/**
 * The [write modes][AgentWriteMode] of the accounts, per [channel][AgentChannel] (ADR 0026).
 *
 * The effective mode is computed on every call, from the ceiling (a global setting) and the mode
 * of the account (in the database): nothing is held between requests.
 */
interface AgentWriteModeService {

    /**
     * Ceiling of a channel
     */
    fun getCeiling(channel: AgentChannel): AgentWriteMode

    /**
     * Effective mode of the current user on a channel: the lowest of the ceiling and of its mode,
     * and [AgentWriteMode.READ_ONLY] for a read-only user or no user at all - or for an agent, on a
     * channel agents do not use.
     */
    fun getEffectiveMode(channel: AgentChannel): AgentWriteMode

    /**
     * Modes of the current user - or of one of the agents it manages - on every channel: for an agent,
     * on the [channels agents use][AgentChannel.agents] only.
     *
     * @param agentId ID of an agent owned by the current user, or any agent for an administrator.
     * Null for the current user itself.
     * @throws AgentWriteModeAgentNotFoundException When the agent is not visible to the current user
     */
    fun getWriteModes(agentId: Int? = null): List<AgentWriteModeInfo>

    /**
     * Sets the mode of the current user - or of one of the agents it manages - on a channel.
     *
     * An agent never sets its own mode: its owner, or an administrator, does.
     *
     * @param channel Channel
     * @param mode Mode, at most the ceiling of the channel
     * @param agentId ID of an agent owned by the current user, or any agent for an administrator.
     * Null for the current user itself.
     * @throws AgentWriteModeAboveCeilingException When the mode is above the ceiling
     * @throws AgentWriteModeAgentNotFoundException When the agent is not visible to the current user
     * @throws AgentWriteModeSelfAgentException When the current user is an agent setting its own mode
     * @throws AgentWriteModeAgentChannelException When the account is an agent, and the channel is not
     * one agents use
     */
    fun setWriteMode(channel: AgentChannel, mode: AgentWriteMode, agentId: Int? = null): AgentWriteModeInfo
}
