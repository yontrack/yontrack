package net.nemerosa.ontrack.extension.mcp

import io.modelcontextprotocol.server.McpStatelessServerFeatures
import io.modelcontextprotocol.spec.McpSchema
import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.tool.AIToolExecutor
import net.nemerosa.ontrack.extension.ai.tool.AIToolOutcome
import net.nemerosa.ontrack.extension.ai.tool.AIToolRegistry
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
 */
@Component
class MCPToolAdapter(
    private val toolRegistry: AIToolRegistry,
    private val toolExecutor: AIToolExecutor,
    private val securityService: SecurityService,
    private val config: AIConfigProperties,
) {

    /**
     * The MCP tools
     *
     * @throws IllegalStateException When a tool of [TOOLS] is not registered
     */
    fun specifications(): List<McpStatelessServerFeatures.SyncToolSpecification> =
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

    /**
     * Calls a tool, as the caller narrowed to read-only
     */
    fun call(name: String, arguments: JsonNode): McpSchema.CallToolResult =
        when (val outcome = securityService.asReadOnly { toolExecutor.call(name, arguments) }) {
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
                    McpSchema.CallToolResult.builder()
                        .addTextContent(AIToolExecutor.truncate(outcome.result.toPrettyString(), config.toolResultMaxSize))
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
        )

        private val READ_ONLY = McpSchema.ToolAnnotations(null, true, null, null, null, null)
    }
}
