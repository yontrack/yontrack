package net.nemerosa.ontrack.extension.ai.agent

import org.springframework.beans.factory.ObjectProvider

/**
 * Whether a [channel][AgentChannel] is served by this instance - contributed by the module serving
 * it, as a bean: the MCP server by `ontrack-extension-mcp`, when it is enabled and licensed (#2305).
 *
 * The pages of the agent actions, their badge and their menu entry show only when a channel is
 * available.
 */
interface AgentChannelAvailability {

    /** The channel */
    val channel: AgentChannel

    /** Whether the channel is served now: computed on every call, never kept */
    val available: Boolean
}

/**
 * Whether any agent channel is available - none when no module serves one
 */
fun ObjectProvider<AgentChannelAvailability>.anyAvailable(): Boolean = stream().anyMatch { it.available }
