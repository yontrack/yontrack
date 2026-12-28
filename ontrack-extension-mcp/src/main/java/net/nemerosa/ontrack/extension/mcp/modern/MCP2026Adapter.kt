package net.nemerosa.ontrack.extension.mcp.modern

import io.modelcontextprotocol.json.schema.JsonSchemaValidator
import io.modelcontextprotocol.modern.McpSchema
import io.modelcontextprotocol.modern.server.InputResponses
import io.modelcontextprotocol.modern.server.McpRequestContext
import io.modelcontextprotocol.modern.server.McpSyncResponse
import io.modelcontextprotocol.modern.server.feature.McpSyncResource
import io.modelcontextprotocol.modern.server.feature.McpSyncResourceRepository
import io.modelcontextprotocol.modern.server.feature.McpSyncTool
import io.modelcontextprotocol.modern.server.feature.McpSyncToolRepository
import io.modelcontextprotocol.modern.server.feature.ResourcesFeature
import io.modelcontextprotocol.modern.server.feature.ResourcesPage
import io.modelcontextprotocol.modern.server.feature.ToolsFeature
import io.modelcontextprotocol.modern.server.feature.ToolsPage
import net.nemerosa.ontrack.extension.ai.agent.AgentActionPending
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteMode
import net.nemerosa.ontrack.extension.mcp.MCPApprovalAnswer
import net.nemerosa.ontrack.extension.mcp.MCPContent
import net.nemerosa.ontrack.extension.mcp.MCPJson
import net.nemerosa.ontrack.extension.mcp.MCPToolDefinition
import net.nemerosa.ontrack.extension.mcp.MCPToolResult
import net.nemerosa.ontrack.extension.mcp.MCPTools
import net.nemerosa.ontrack.json.asJson

/**
 * The adapter of the [tool layer][MCPTools] to the **2026-07-28** protocol (#2306, ADR 0027): the
 * same tools, filtered by the write mode of each request, the same resource and annotations as on
 * 2025 - and the approval in the client, through a multi round-trip request.
 *
 * The 2026-07-28 API of the MCP Java SDK is marked unstable until its 3.0: it is kept to this
 * package.
 *
 * In `confirm` mode, a write first records its pending action. When the client declares form
 * elicitation, the caller is not an agent and the [request state][MCPRequestStateCodec] can be
 * sealed, the call returns an `InputRequiredResult` with one form - the summary, the tool, the expiry,
 * the link to the action in Yontrack; accept or decline, no field - and the ID of the action as its
 * request state. Otherwise, the `pending` response of #2305. The client retries the same call with
 * the answer, on any replica: it goes to [MCPTools.answer].
 *
 * The handlers return their [result][McpSyncResponse.result] - never a stream - so that they run on
 * the thread of the request, as the caller.
 */
class MCP2026Adapter(
    private val tools: MCPTools,
    private val codec: MCPRequestStateCodec,
) {

    /**
     * `tools/list` and `tools/call`
     *
     * @throws IllegalStateException When a tool of the server is not registered
     */
    fun toolsFeature(): ToolsFeature {
        val definitions = tools.definitions()
        val byName = definitions.associate { it.name to McpSyncTool.of(tool(it), ::call) }
        val repository = object : McpSyncToolRepository {
            override fun list(ctx: McpRequestContext, cursor: String?): ToolsPage =
                ToolsPage.of(
                    definitions
                        .filter { tools.isVisible(it.name, ctx.transportContext().get(MCPTools.CONTEXT_WRITE_MODE) as? AgentWriteMode) }
                        .map { byName.getValue(it.name).definition() }
                )

            // A hidden write tool is still found: the agent-action service refuses it, as on 2025
            override fun find(ctx: McpRequestContext, name: String): McpSyncTool? = byName[name]
        }
        // The input is validated against the schemas by the tool layer
        return ToolsFeature.ofSync(repository, MCPJson.mapper, NO_VALIDATION, 0L, McpSchema.CacheScope.PRIVATE)
    }

    /**
     * The resources: `yontrack://schema` and the pages of the documentation
     */
    fun resourcesFeature(): ResourcesFeature {
        val definitions = tools.resources()
        val resources = definitions.map { definition ->
            McpSchema.Resource.builder(definition.uri, definition.name)
                .apply { definition.title?.let { title(it) } }
                .description(definition.description)
                .mimeType(definition.mimeType)
                .build()
        }
        val byUri = definitions.associateBy { it.uri }
        val repository = object : McpSyncResourceRepository {
            override fun list(ctx: McpRequestContext, cursor: String?): ResourcesPage = ResourcesPage.of(resources)
            override fun find(ctx: McpRequestContext, uri: String): McpSyncResource? {
                val definition = byUri[uri] ?: return null
                return McpSyncResource.of { _, request ->
                    McpSyncResponse.result(
                        McpSchema.ReadResourceResult.builder(
                            listOf(
                                McpSchema.TextResourceContents.builder(request.uri(), tools.readResource(request.uri()) ?: "")
                                    .mimeType(definition.mimeType)
                                    .build()
                            )
                        ).build()
                    )
                }
            }
        }
        return ResourcesFeature.ofSync(repository, MCPJson.mapper, 0L, McpSchema.CacheScope.PRIVATE)
    }

    private fun tool(definition: MCPToolDefinition): McpSchema.Tool =
        McpSchema.Tool.builder(definition.name, definition.inputSchema)
            .description(definition.description)
            .annotations(
                McpSchema.ToolAnnotations.builder()
                    .readOnlyHint(definition.readOnly)
                    .destructiveHint(definition.destructive)
                    .build()
            )
            .build()

    private fun call(ctx: McpRequestContext, request: McpSchema.CallToolRequest): McpSyncResponse<McpSchema.CallToolOutcome> {
        val name = request.name()
        val arguments = (request.arguments() ?: emptyMap<String, Any>()).asJson()
        // The retry of an approval: the request state, already opened, is the ID of the action
        val state = request.requestState()
        if (ctx.isRetry && state != null && tools.isWrite(name)) {
            val response = InputResponses.get(request.inputResponses(), APPROVAL, McpSchema.ElicitResult::class.java, MCPJson.mapper)
            val answer = when (response?.action()) {
                McpSchema.ElicitResult.Action.ACCEPT -> MCPApprovalAnswer.ACCEPT
                McpSchema.ElicitResult.Action.DECLINE -> MCPApprovalAnswer.DECLINE
                else -> MCPApprovalAnswer.CANCEL
            }
            return McpSyncResponse.result(result(tools.answer(state, name, arguments, answer)))
        }
        val result = tools.call(name, arguments, clientName(ctx))
        val pending = result.pending
        return if (pending != null && approvesInClient(ctx)) {
            McpSyncResponse.result(
                McpSchema.InputRequiredResult.builder()
                    .elicit(APPROVAL, form(name, pending))
                    .requestState(pending.id)
                    .build()
            )
        } else {
            McpSyncResponse.result(result(result))
        }
    }

    /**
     * Whether the approval is asked in the client: it declares form elicitation - never return an
     * elicitation to a client without it - the caller is not an agent (its owner approves in Yontrack),
     * and the request state can be sealed
     */
    private fun approvesInClient(ctx: McpRequestContext): Boolean =
        ctx.clientCapabilities().supportsElicitationForm() &&
                ctx.transportContext().get(MCPTools.CONTEXT_AGENT) != true &&
                codec.available

    /**
     * The client of the actions: the `clientInfo` of the request, else its `User-Agent`
     */
    private fun clientName(ctx: McpRequestContext): String? =
        ctx.clientInfo()?.let { info -> listOfNotNull(info.name(), info.version()).joinToString("/") }
            ?: ctx.transportContext().get(MCPTools.CONTEXT_CLIENT_NAME) as? String

    private fun form(tool: String, pending: AgentActionPending): McpSchema.ElicitFormRequest =
        McpSchema.ElicitFormRequest.builder(
            """
                |Yontrack asks you to approve this action of your agent:
                |
                |${pending.summary}
                |
                |Tool: $tool
                |Expires at: ${pending.expiresAt} (UTC)
                |
                |Accept to run it now, decline to reject it. You can also decide on the page of the action in Yontrack: ${pending.url}
            """.trimMargin(),
            // Accept or decline, no field
            mapOf("type" to "object", "properties" to emptyMap<String, Any>()),
        ).build()

    private fun result(result: MCPToolResult): McpSchema.CallToolResult =
        McpSchema.CallToolResult.builder()
            .apply {
                result.contents.forEach { content ->
                    when (content) {
                        is MCPContent.Text -> addContent(McpSchema.TextContent.builder(content.text).build())
                        is MCPContent.Image -> addContent(McpSchema.ImageContent.builder(content.data, content.mimeType).build())
                    }
                }
                if (result.error) isError(true)
            }
            .build()

    companion object {
        /**
         * Key of the approval in the input requests of a call
         */
        const val APPROVAL = "approval"

        /**
         * The input is validated by the tool layer, as on 2025
         */
        private val NO_VALIDATION = JsonSchemaValidator { _, _ -> JsonSchemaValidator.ValidationResponse.asValid(null) }
    }
}
