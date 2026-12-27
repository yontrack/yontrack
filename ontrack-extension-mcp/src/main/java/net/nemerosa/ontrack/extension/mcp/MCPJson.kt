package net.nemerosa.ontrack.extension.mcp

import io.modelcontextprotocol.json.McpJsonMapper
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper
import tools.jackson.databind.json.JsonMapper

/**
 * The JSON mapper of the MCP SDK, for both protocol eras: never the one the SDK finds by itself.
 */
object MCPJson {
    val mapper: McpJsonMapper = JacksonMcpJsonMapper(JsonMapper.builder().build())
}
