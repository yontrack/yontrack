package net.nemerosa.ontrack.extension.mcp

import io.modelcontextprotocol.common.McpTransportContext
import io.modelcontextprotocol.server.McpStatelessServerFeatures
import io.modelcontextprotocol.spec.McpSchema
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteMode
import net.nemerosa.ontrack.json.asJson

/**
 * The adapter of the [tool layer][MCPTools] to the **2025** protocol (#2303): the stateless server
 * of the MCP Java SDK, for the clients which `initialize`. A pending write gets the `pending`
 * response of #2305: there is no approval in the client on this era (ADR 0027).
 */
class MCP2025Adapter(
    private val tools: MCPTools,
) {

    /**
     * The MCP tools
     *
     * @throws IllegalStateException When a tool of the server is not registered
     */
    fun specifications(): List<McpStatelessServerFeatures.SyncToolSpecification> =
        tools.definitions().map { definition ->
            McpStatelessServerFeatures.SyncToolSpecification(
                McpSchema.Tool.builder()
                    .name(definition.name)
                    .description(definition.description)
                    .inputSchema(definition.inputSchema)
                    .annotations(
                        if (definition.readOnly) {
                            McpSchema.ToolAnnotations(null, true, null, null, null, null)
                        } else {
                            McpSchema.ToolAnnotations(null, false, definition.destructive, null, null, null)
                        }
                    )
                    .build()
            ) { context, request ->
                result(
                    tools.call(
                        name = definition.name,
                        arguments = (request.arguments() ?: emptyMap<String, Any>()).asJson(),
                        clientName = context.get(MCPTools.CONTEXT_CLIENT_NAME) as? String,
                    )
                )
            }
        }

    /**
     * Whether a tool is listed for a request, see [MCPTools.isVisible]
     */
    fun isVisible(context: McpTransportContext, tool: McpSchema.Tool): Boolean =
        tools.isVisible(tool.name(), context.get(MCPTools.CONTEXT_WRITE_MODE) as? AgentWriteMode)

    /**
     * The resources: `yontrack://schema` and the pages of the documentation
     */
    fun resources(): List<McpStatelessServerFeatures.SyncResourceSpecification> =
        tools.resources().map { definition ->
            McpStatelessServerFeatures.SyncResourceSpecification(
                McpSchema.Resource.builder()
                    .uri(definition.uri)
                    .name(definition.name)
                    .title(definition.title)
                    .description(definition.description)
                    .mimeType(definition.mimeType)
                    .build()
            ) { _, request ->
                McpSchema.ReadResourceResult(
                    listOf(
                        McpSchema.TextResourceContents(
                            request.uri(),
                            definition.mimeType,
                            tools.readResource(request.uri()) ?: "",
                        )
                    )
                )
            }
        }

    private fun result(result: MCPToolResult): McpSchema.CallToolResult =
        McpSchema.CallToolResult.builder()
            .apply {
                result.contents.forEach { content ->
                    when (content) {
                        is MCPContent.Text -> addTextContent(content.text)
                        is MCPContent.Image -> addContent(McpSchema.ImageContent(null, content.data, content.mimeType))
                    }
                }
                if (result.error) isError(true)
            }
            .build()
}
