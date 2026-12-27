package net.nemerosa.ontrack.extension.mcp

import net.nemerosa.ontrack.common.api.APIDescription
import net.nemerosa.ontrack.common.api.APIName
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.stereotype.Component

/**
 * Static configuration of the MCP server (ADR 0026).
 *
 * Independent of the AI assistant (`ontrack.config.extension.ai.enabled`): the MCP server calls no
 * model, and needs no provider. The limits of the tool calls are those of the assistant,
 * `ontrack.config.extension.ai.tool-timeout` and `ontrack.config.extension.ai.tool-result-max-size`.
 */
@Component
@ConfigurationProperties(prefix = MCPConfigProperties.PREFIX)
@APIName("MCP server configuration")
@APIDescription(
    "Configuration of the MCP server, through which the MCP clients - the agents - read Yontrack " +
            "as their users."
)
class MCPConfigProperties {

    @APIDescription(
        "Enables the MCP server, on `POST /mcp`, with its OAuth discovery metadata on " +
                "`/.well-known/oauth-protected-resource`. Disabled by default: neither exists. It " +
                "needs no model provider, and is covered by the `extension.ai` licensed feature."
    )
    var enabled: Boolean = false

    @APIDescription(
        "Origins, besides the UI URL (`ontrack.config.url`), from which a browser may call the MCP " +
                "server - for a browser-based MCP client, as `https://host[:port]`. A request with " +
                "any other `Origin` header is forbidden (`403`), against DNS rebinding; a request " +
                "without one - a non-browser client - is not concerned. Empty by default."
    )
    var allowedOrigins: List<String> = emptyList()

    companion object {
        /**
         * Prefix of the properties
         */
        const val PREFIX = "ontrack.config.extension.mcp"

        /**
         * Enabling the server
         */
        const val ENABLED = "$PREFIX.enabled"
    }
}
