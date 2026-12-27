package net.nemerosa.ontrack.extension.mcp

import net.nemerosa.ontrack.extension.ai.agent.AgentChannel
import net.nemerosa.ontrack.extension.ai.agent.AgentChannelAvailability
import net.nemerosa.ontrack.extension.ai.license.AILicense
import org.springframework.stereotype.Component

/**
 * The MCP channel is available when the MCP server is enabled
 * (`ontrack.config.extension.mcp.enabled`) and the licence has the `extension.ai` feature (#2305).
 * Whatever the permissions of the current user: the pages of the agent actions show their own.
 */
@Component
class MCPChannelAvailability(
    private val mcpConfigProperties: MCPConfigProperties,
    private val aiLicense: AILicense,
) : AgentChannelAvailability {

    override val channel: AgentChannel = AgentChannel.MCP

    override val available: Boolean
        get() = mcpConfigProperties.enabled && aiLicense.aiEnabled
}
