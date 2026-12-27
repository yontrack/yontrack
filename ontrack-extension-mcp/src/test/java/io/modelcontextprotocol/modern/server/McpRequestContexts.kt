package io.modelcontextprotocol.modern.server

import io.modelcontextprotocol.common.McpTransportContext
import io.modelcontextprotocol.modern.McpSchema

/**
 * Builds a [McpRequestContext] for the tests: its constructor is package-private in the SDK, which
 * builds one for each request it receives.
 */
object McpRequestContexts {

    fun toolCall(tool: String, transportContext: Map<String, Any>): McpRequestContext =
        McpRequestContext(
            1,
            McpSchema.METHOD_TOOLS_CALL,
            McpSchema.LATEST_PROTOCOL_VERSION,
            McpSchema.ClientCapabilities.NONE,
            null,
            null,
            tool,
            emptyMap(),
            McpTransportContext.create(transportContext),
            false,
            true,
        )
}
