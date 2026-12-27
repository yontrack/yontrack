package net.nemerosa.ontrack.extension.mcp

import io.modelcontextprotocol.common.McpTransportContext
import io.modelcontextprotocol.server.McpStatelessServerFeatures
import io.modelcontextprotocol.spec.McpSchema
import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.agent.AgentActionContext
import net.nemerosa.ontrack.extension.ai.agent.AgentActionService
import net.nemerosa.ontrack.extension.ai.agent.AgentChannel
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteMode
import net.nemerosa.ontrack.extension.ai.tool.AIToolExecutor
import net.nemerosa.ontrack.extension.ai.tool.AIToolOutcome
import net.nemerosa.ontrack.extension.ai.tool.AIToolRegistry
import net.nemerosa.ontrack.extension.ai.tool.AIWriteToolRegistry
import net.nemerosa.ontrack.extension.ai.tool.yontrack.AIToolImage
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.toObject
import net.nemerosa.ontrack.model.security.SecurityService
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode

/**
 * Turns the [tools][net.nemerosa.ontrack.extension.ai.tool.AITool] of the tool layer into MCP
 * tools.
 *
 * Only the tools named by [TOOLS] are exposed - the tool set of the `yontrack-mcp` sidecar - not
 * every registered tool. A tool becomes an MCP tool with its name, description and input schema,
 * and the `readOnlyHint` annotation.
 *
 * A call runs through [AIToolExecutor.call] - the validation of the input against the schema, the
 * `tool-timeout` - as the caller, **always narrowed to read-only**. Its result is:
 *
 * - an image content, for an [image result][AIToolImage];
 * - otherwise a text content, the JSON of the result, pretty-printed as by the sidecar, and cut at
 *   `tool-result-max-size` characters;
 * - an error result (`isError`) holding the reason of a failure.
 *
 * The [write tools][net.nemerosa.ontrack.extension.ai.tool.AIWriteTool] named by [WRITE_TOOLS] are
 * listed only when the effective write mode of the caller allows writes - `confirm` or `auto` - see
 * [isVisible]. A write call runs through the [agent-action service][AgentActionService], never
 * directly: the mode is resolved again, the action recorded and, in `auto` (#2304), run as the caller
 * **not** narrowed, and its outcome recorded; a write the mode no longer allows is refused with an
 * error result. In `confirm` (#2305), nothing runs: the result is the pending action, as JSON,
 * followed by a text asking the model to have the user approve it in Yontrack and to check it with
 * `get_pending_action`.
 */
@Component
class MCPToolAdapter(
    private val toolRegistry: AIToolRegistry,
    private val toolExecutor: AIToolExecutor,
    private val writeToolRegistry: AIWriteToolRegistry,
    private val agentActionService: AgentActionService,
    private val securityService: SecurityService,
    private val config: AIConfigProperties,
) {

    /**
     * The MCP tools
     *
     * @throws IllegalStateException When a tool of [TOOLS] is not registered
     */
    fun specifications(): List<McpStatelessServerFeatures.SyncToolSpecification> =
        readSpecifications() + writeSpecifications()

    private fun readSpecifications(): List<McpStatelessServerFeatures.SyncToolSpecification> =
        TOOLS.map { name ->
            val tool = toolRegistry.findTool(name)
                ?: throw IllegalStateException("The tool `$name` of the MCP server is not registered")
            McpStatelessServerFeatures.SyncToolSpecification(
                McpSchema.Tool.builder()
                    .name(tool.name)
                    .description(tool.description)
                    .inputSchema(schema(tool.inputSchema))
                    .annotations(READ_ONLY)
                    .build()
            ) { _, request -> call(tool.name, (request.arguments() ?: emptyMap<String, Any>()).asJson()) }
        }

    private fun writeSpecifications(): List<McpStatelessServerFeatures.SyncToolSpecification> =
        WRITE_TOOLS.map { name ->
            val tool = writeToolRegistry.findTool(name)
                ?: throw IllegalStateException("The write tool `$name` of the MCP server is not registered")
            McpStatelessServerFeatures.SyncToolSpecification(
                McpSchema.Tool.builder()
                    .name(tool.name)
                    .description(tool.description)
                    .inputSchema(schema(tool.inputSchema))
                    .annotations(McpSchema.ToolAnnotations(null, false, tool.destructive, null, null, null))
                    .build()
            ) { context, request ->
                callWrite(
                    name = tool.name,
                    arguments = (request.arguments() ?: emptyMap<String, Any>()).asJson(),
                    clientName = context.get(CONTEXT_CLIENT_NAME) as? String,
                )
            }
        }

    /**
     * Whether a tool is listed for a request: a read tool always, a write tool only when the
     * effective write mode of the caller - resolved for the request, see [CONTEXT_WRITE_MODE] -
     * allows writes.
     */
    fun isVisible(context: McpTransportContext, tool: McpSchema.Tool): Boolean =
        tool.name() !in WRITE_TOOLS || (context.get(CONTEXT_WRITE_MODE) as? AgentWriteMode)?.writes == true

    /**
     * Calls a write tool, through the agent-action service
     */
    fun callWrite(name: String, arguments: JsonNode, clientName: String?): McpSchema.CallToolResult {
        val result = agentActionService.run(
            channel = AgentChannel.MCP,
            tool = name,
            arguments = arguments,
            context = AgentActionContext(clientName = clientName),
        )
        val outcome = result.outcome
        return if (result.pending && outcome is AIToolOutcome.Success) {
            // Pending: the action, and what the model is asked to do
            McpSchema.CallToolResult.builder()
                .addTextContent(outcome.result.toPrettyString())
                .addTextContent(result.instructions ?: "")
                .build()
        } else {
            result(outcome)
        }
    }

    /**
     * Calls a tool, as the caller narrowed to read-only
     */
    fun call(name: String, arguments: JsonNode): McpSchema.CallToolResult =
        result(securityService.asReadOnly { toolExecutor.call(name, arguments) })

    private fun result(outcome: AIToolOutcome): McpSchema.CallToolResult =
        when (outcome) {
            is AIToolOutcome.Failure -> McpSchema.CallToolResult.builder()
                .addTextContent(outcome.message)
                .isError(true)
                .build()

            is AIToolOutcome.Success -> {
                val image = AIToolImage.fromJson(outcome.result)
                if (image != null) {
                    McpSchema.CallToolResult.builder()
                        .addContent(McpSchema.ImageContent(null, image.second, image.first))
                        .build()
                } else {
                    // A text result - the message of set_build_links - as it is, any other as JSON
                    val text = if (outcome.result.isString) outcome.result.asString() else outcome.result.toPrettyString()
                    McpSchema.CallToolResult.builder()
                        .addTextContent(AIToolExecutor.truncate(text, config.toolResultMaxSize))
                        .build()
                }
            }
        }

    @Suppress("UNCHECKED_CAST")
    private fun schema(schema: JsonNode): Map<String, Any> = schema.toObject() as Map<String, Any>

    companion object {

        /**
         * The tools of the MCP server: those of the `yontrack-mcp` sidecar, read-only (#2303)
         */
        val TOOLS = listOf(
            "list_projects",
            "list_branches",
            "list_builds",
            "find_build",
            "get_build_duration",
            "list_validation_stamps",
            "get_validation_runs",
            "list_promotion_levels",
            "get_promotion_level_image",
            "get_promotion_runs",
            "get_build_links",
            "search",
            "search_commits",
            "search_issues",
            "build_readiness",
            "changes_since_deployed",
            "deployments",
            "dependency_builds_at_level",
            "agent_policy",
            "graphql_query",
            // What became of a write waiting for an approval (#2305)
            "get_pending_action",
        )

        /**
         * The write tools of the MCP server: the mutation tools of the `yontrack-mcp` sidecar (#2304)
         */
        val WRITE_TOOLS = listOf(
            "create_project",
            "create_branch",
            "create_build",
            "create_validation_stamp",
            "create_validation_run",
            "create_promotion_level",
            "promote_build",
            "set_build_links",
        )

        /**
         * Key of the effective write mode of the caller in the transport context of a request
         */
        const val CONTEXT_WRITE_MODE = "yontrack.writeMode"

        /**
         * Key of the name of the client in the transport context of a request
         */
        const val CONTEXT_CLIENT_NAME = "yontrack.clientName"

        private val READ_ONLY = McpSchema.ToolAnnotations(null, true, null, null, null, null)
    }
}
