package net.nemerosa.ontrack.extension.mcp

import net.nemerosa.ontrack.extension.support.AbstractExtensionFeature
import net.nemerosa.ontrack.model.extension.ExtensionFeatureOptions
import org.springframework.stereotype.Component

/**
 * The MCP server: Yontrack serves the Model Context Protocol itself, as the calling user (ADR 0026).
 *
 * The feature itself is always there; the server is behind [MCPConfigProperties.ENABLED], off by
 * default, and behind the licensed feature `extension.ai`.
 */
@Component
class MCPExtensionFeature : AbstractExtensionFeature(
    id = "mcp",
    name = "MCP server",
    description = "Model Context Protocol server, for the agents to read Yontrack as their users",
    options = ExtensionFeatureOptions.DEFAULT,
)
