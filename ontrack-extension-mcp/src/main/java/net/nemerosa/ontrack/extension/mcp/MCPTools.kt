package net.nemerosa.ontrack.extension.mcp

import graphql.schema.idl.SchemaPrinter
import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.agent.AgentActionAlreadyDecidedException
import net.nemerosa.ontrack.extension.ai.agent.AgentActionContext
import net.nemerosa.ontrack.extension.ai.agent.AgentActionExpiredException
import net.nemerosa.ontrack.extension.ai.agent.AgentActionPending
import net.nemerosa.ontrack.extension.ai.agent.AgentActionRecord
import net.nemerosa.ontrack.extension.ai.agent.AgentActionResult
import net.nemerosa.ontrack.extension.ai.agent.AgentActionService
import net.nemerosa.ontrack.extension.ai.agent.AgentActionServiceImpl
import net.nemerosa.ontrack.extension.ai.agent.AgentActionStatus
import net.nemerosa.ontrack.extension.ai.agent.AgentChannel
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteMode
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteModeService
import net.nemerosa.ontrack.extension.ai.docs.DocsCorpusProvider
import net.nemerosa.ontrack.extension.ai.docs.DocsReadAITool
import net.nemerosa.ontrack.extension.ai.docs.DocsSearchAITool
import net.nemerosa.ontrack.extension.ai.tool.AIToolExecutor
import net.nemerosa.ontrack.extension.ai.tool.AIToolOutcome
import net.nemerosa.ontrack.extension.ai.tool.AIToolRegistry
import net.nemerosa.ontrack.extension.ai.tool.AIWriteToolRegistry
import net.nemerosa.ontrack.extension.ai.tool.core.GraphQLSchemaReader
import net.nemerosa.ontrack.extension.ai.tool.yontrack.AIToolImage
import net.nemerosa.ontrack.extension.ai.tool.yontrack.GetPendingActionYontrackTool
import net.nemerosa.ontrack.json.toObject
import net.nemerosa.ontrack.model.exceptions.InputException
import net.nemerosa.ontrack.model.exceptions.NotFoundException
import net.nemerosa.ontrack.model.security.SecurityService
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode

/**
 * A content of a [tool result][MCPToolResult], whatever the protocol era
 */
sealed interface MCPContent {
    /** A text */
    data class Text(val text: String) : MCPContent

    /** An image, in base 64 */
    data class Image(val data: String, val mimeType: String) : MCPContent
}

/**
 * The result of an MCP tool call, protocol-neutral: each era's adapter maps it to its SDK types.
 *
 * @property contents Contents of the result
 * @property error Whether it is an error result (`isError`)
 * @property pending In `confirm` mode, the pending action the write recorded (#2305) - the
 * contents being the `pending` response
 */
data class MCPToolResult(
    val contents: List<MCPContent>,
    val error: Boolean = false,
    val pending: AgentActionPending? = null,
) {
    companion object {
        fun text(text: String, error: Boolean = false) = MCPToolResult(listOf(MCPContent.Text(text)), error)
    }
}

/**
 * The definition of an MCP tool, protocol-neutral.
 *
 * @property name Name of the tool
 * @property description Description, for the model
 * @property inputSchema JSON schema of its input
 * @property readOnly Whether it is a read tool (`readOnlyHint`)
 * @property destructive For a write tool, the `destructiveHint`
 */
data class MCPToolDefinition(
    val name: String,
    val description: String,
    val inputSchema: Map<String, Any>,
    val readOnly: Boolean,
    val destructive: Boolean?,
)

/**
 * The answer of a user to the approval of a pending action in its MCP client (#2306)
 */
enum class MCPApprovalAnswer {
    /** Approved: the action runs */
    ACCEPT,

    /** Rejected: the action never runs */
    DECLINE,

    /** No answer: the action stays pending */
    CANCEL,
}

/**
 * The tool layer of the MCP server, **protocol-neutral** (ADR 0027): the tools, the resource, the
 * calls and the approval of a pending action, defined once. Each protocol era has a thin adapter
 * mapping them to its SDK types - [MCP2025Adapter] for the stateless 2025 server, and
 * [net.nemerosa.ontrack.extension.mcp.modern.MCP2026Adapter] for the 2026-07-28 one.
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
 * - an error result holding the reason of a failure.
 *
 * The [write tools][net.nemerosa.ontrack.extension.ai.tool.AIWriteTool] named by [WRITE_TOOLS] are
 * listed only when the effective write mode of the caller allows writes - `confirm` or `auto` - see
 * [isVisible]. A write call runs through the [agent-action service][AgentActionService], never
 * directly: the mode is resolved again, the action recorded and, in `auto` (#2304), run as the caller
 * **not** narrowed, and its outcome recorded; a write the mode no longer allows is refused with an
 * error result. In `confirm` (#2305), nothing runs: the result is the pending action, as JSON,
 * followed by a text asking the model to have the user approve it in Yontrack and to check it with
 * `get_pending_action`. An adapter able to ask the user itself does so, and gives the answer to
 * [answer] (#2306).
 */
@Component
class MCPTools(
    private val toolRegistry: AIToolRegistry,
    private val toolExecutor: AIToolExecutor,
    private val writeToolRegistry: AIWriteToolRegistry,
    private val agentActionService: AgentActionService,
    private val writeModeService: AgentWriteModeService,
    private val securityService: SecurityService,
    private val schemaReader: GraphQLSchemaReader,
    private val config: AIConfigProperties,
    private val docsCorpusProvider: DocsCorpusProvider,
) {

    /**
     * The MCP tools, the read ones first
     *
     * @throws IllegalStateException When a tool of [TOOLS] or of [WRITE_TOOLS] is not registered
     */
    fun definitions(): List<MCPToolDefinition> =
        TOOLS.map { name ->
            val tool = toolRegistry.findTool(name)
                ?: throw IllegalStateException("The tool `$name` of the MCP server is not registered")
            MCPToolDefinition(tool.name, tool.description, schema(tool.inputSchema), readOnly = true, destructive = null)
        } + WRITE_TOOLS.map { name ->
            val tool = writeToolRegistry.findTool(name)
                ?: throw IllegalStateException("The write tool `$name` of the MCP server is not registered")
            MCPToolDefinition(tool.name, tool.description, schema(tool.inputSchema), readOnly = false, destructive = tool.destructive)
        }

    /**
     * Whether a tool is listed for a request: a read tool always, a write tool only when the
     * effective write mode of the caller - resolved for the request, see [CONTEXT_WRITE_MODE] -
     * allows writes.
     */
    fun isVisible(name: String, mode: AgentWriteMode?): Boolean =
        name !in WRITE_TOOLS || mode?.writes == true

    /**
     * Whether a tool is a write tool
     */
    fun isWrite(name: String): Boolean = name in WRITE_TOOLS

    /**
     * What the transport context of a request holds, resolved as the caller - both eras: its
     * effective write mode, for the tool list ([CONTEXT_WRITE_MODE]); its account, which the request
     * state is bound to ([CONTEXT_ACCOUNT_ID]); whether it is an agent ([CONTEXT_AGENT]); its
     * `User-Agent`, as the client name of the actions ([CONTEXT_CLIENT_NAME]).
     */
    fun transportContext(userAgent: String?): Map<String, Any> = buildMap {
        put(CONTEXT_WRITE_MODE, writeModeService.getEffectiveMode(AgentChannel.MCP))
        securityService.currentUser?.account?.let { account ->
            put(CONTEXT_ACCOUNT_ID, account.id().toString())
            put(CONTEXT_AGENT, account.isAgent)
        }
        userAgent?.let { put(CONTEXT_CLIENT_NAME, it) }
    }

    /**
     * Calls a tool: a read tool as the caller narrowed to read-only, a write tool through the
     * agent-action service
     *
     * @param name Name of the tool
     * @param arguments Input of the call
     * @param clientName Name of the client, for the agent actions
     */
    fun call(name: String, arguments: JsonNode, clientName: String?): MCPToolResult =
        if (isWrite(name)) {
            callWrite(name, arguments, clientName)
        } else {
            result(securityService.asReadOnly { toolExecutor.call(name, arguments) })
        }

    private fun callWrite(name: String, arguments: JsonNode, clientName: String?): MCPToolResult =
        agentActionService.run(
            channel = AgentChannel.MCP,
            tool = name,
            arguments = arguments,
            context = AgentActionContext(clientName = clientName),
        ).let { result ->
            if (result.pending) pendingResult(result) else result(result.outcome)
        }

    /**
     * The answer of the user to the approval of a pending action, in its MCP client (#2306): the
     * same path as the page of the agent actions.
     *
     * - The action must be one the caller asked for, for the same tool and arguments - else an error.
     * - An action not pending any more - decided, expired, executed - gives its status, as
     *   `get_pending_action` does: it never runs twice.
     * - [Accept][MCPApprovalAnswer.ACCEPT] approves it - the owner, the mode and the expiry checked -
     *   and returns its status once run, `executed` or `failed`, with its result or its error.
     * - [Decline][MCPApprovalAnswer.DECLINE] rejects it.
     * - [Cancel][MCPApprovalAnswer.CANCEL] leaves it pending: the `pending` response.
     *
     * @param actionId ID of the pending action, from the request state
     * @param tool Tool of the call
     * @param arguments Arguments of the call
     * @param answer Answer of the user
     */
    fun answer(actionId: String, tool: String, arguments: JsonNode, answer: MCPApprovalAnswer): MCPToolResult {
        val record = agentActionService.findRequestedAction(actionId)
        if (record == null ||
            record.action.tool != tool ||
            record.action.hash != AgentActionServiceImpl.hash(tool, arguments)
        ) {
            return MCPToolResult.text("This answer does not match any pending action of yours for this call.", error = true)
        }
        if (record.action.status != AgentActionStatus.PENDING) {
            return status(record)
        }
        return when (answer) {
            MCPApprovalAnswer.ACCEPT -> decide(actionId) { agentActionService.approve(actionId) }
            MCPApprovalAnswer.DECLINE -> decide(actionId) { agentActionService.reject(actionId) }
            MCPApprovalAnswer.CANCEL -> agentActionService.findPending(actionId)?.let { pendingResult(it) }
                ?: current(actionId)
        }
    }

    private fun decide(actionId: String, decision: () -> AgentActionRecord): MCPToolResult =
        try {
            status(decision())
        } catch (_: AgentActionAlreadyDecidedException) {
            // Decided meanwhile, on another replica or on the page
            current(actionId)
        } catch (_: AgentActionExpiredException) {
            current(actionId)
        } catch (e: InputException) {
            MCPToolResult.text(e.message ?: "The action cannot be decided.", error = true)
        } catch (e: NotFoundException) {
            MCPToolResult.text(e.message ?: "The action cannot be decided.", error = true)
        }

    private fun current(actionId: String): MCPToolResult =
        agentActionService.findRequestedAction(actionId)?.let { status(it) }
            ?: MCPToolResult.text("No agent action `$actionId` asked for by you.", error = true)

    /**
     * The status of an action, as `get_pending_action` gives it - an error result when it failed
     */
    private fun status(record: AgentActionRecord): MCPToolResult =
        MCPToolResult.text(
            GetPendingActionYontrackTool.toJson(record).toPrettyString(),
            error = record.action.status == AgentActionStatus.FAILED,
        )

    /**
     * The `pending` response of #2305: the action, and what the model is asked to do
     */
    private fun pendingResult(result: AgentActionResult): MCPToolResult {
        val outcome = result.outcome
        val json = if (outcome is AIToolOutcome.Success) outcome.result.toPrettyString() else ""
        return MCPToolResult(
            contents = listOf(MCPContent.Text(json), MCPContent.Text(result.instructions ?: "")),
            pending = result.pendingAction,
        )
    }

    private fun result(outcome: AIToolOutcome): MCPToolResult =
        when (outcome) {
            is AIToolOutcome.Failure -> MCPToolResult.text(outcome.message, error = true)

            is AIToolOutcome.Success -> {
                val image = AIToolImage.fromJson(outcome.result)
                if (image != null) {
                    MCPToolResult(listOf(MCPContent.Image(data = image.second, mimeType = image.first)))
                } else {
                    // A text result - the message of set_build_links - as it is, any other as JSON
                    val text = if (outcome.result.isString) outcome.result.asString() else outcome.result.toPrettyString()
                    MCPToolResult.text(AIToolExecutor.truncate(text, config.toolResultMaxSize))
                }
            }
        }

    /**
     * `yontrack://schema`: the GraphQL SDL of the running instance, with its extensions
     */
    fun schema(): String = SchemaPrinter().print(schemaReader.schema)

    @Suppress("UNCHECKED_CAST")
    private fun schema(schema: JsonNode): Map<String, Any> = schema.toObject() as Map<String, Any>

    /**
     * The resources of the server: `yontrack://schema`, then a `yontrack://docs/<path>` for each page of
     * the documentation of this version (#2313) - none when the instance has no documentation corpus
     */
    fun resources(): List<MCPResourceDefinition> =
        listOf(MCPResourceDefinition(SCHEMA_URI, SCHEMA_NAME, null, SCHEMA_DESCRIPTION, SCHEMA_MIME_TYPE)) +
                (docsCorpusProvider.corpus?.pages ?: emptyList()).map { page ->
                    MCPResourceDefinition(
                        uri = DOCS_URI_PREFIX + page.path,
                        name = page.path,
                        title = page.title,
                        description = "Yontrack documentation: " + (page.breadcrumb + page.title).joinToString(" > "),
                        mimeType = DOCS_MIME_TYPE,
                    )
                }

    /**
     * Content of a resource
     *
     * @param uri URI of the resource
     * @return Its text, `null` when there is no such resource
     */
    fun readResource(uri: String): String? =
        when {
            uri == SCHEMA_URI -> schema()
            uri.startsWith(DOCS_URI_PREFIX) ->
                docsCorpusProvider.corpus?.pages?.firstOrNull { it.path == uri.removePrefix(DOCS_URI_PREFIX) }?.markdown
            else -> null
        }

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
            // The documentation of this version (#2313)
            DocsSearchAITool.NAME,
            DocsReadAITool.NAME,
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
         * Key of the name of the client - its `User-Agent` - in the transport context of a request
         */
        const val CONTEXT_CLIENT_NAME = "yontrack.clientName"

        /**
         * Key of the ID of the account of the caller, as a string, in the transport context
         */
        const val CONTEXT_ACCOUNT_ID = "yontrack.accountId"

        /**
         * Key of whether the caller is an agent, in the transport context
         */
        const val CONTEXT_AGENT = "yontrack.agent"

        /**
         * URI of the GraphQL schema resource
         */
        const val SCHEMA_URI = "yontrack://schema"

        /**
         * Name of the GraphQL schema resource
         */
        const val SCHEMA_NAME = "yontrack-schema"

        /**
         * Description of the GraphQL schema resource
         */
        const val SCHEMA_DESCRIPTION = "GraphQL schema (SDL) of this Yontrack instance, to write queries for graphql_query"

        /**
         * MIME type of the GraphQL schema resource
         */
        const val SCHEMA_MIME_TYPE = "text/plain"

        /**
         * Prefix of the URIs of the pages of the documentation, followed by their path
         */
        const val DOCS_URI_PREFIX = "yontrack://docs/"

        /**
         * MIME type of the pages of the documentation
         */
        const val DOCS_MIME_TYPE = "text/markdown"
    }
}

/**
 * A resource of the MCP server, whatever the protocol era
 *
 * @property uri URI of the resource
 * @property name Name of the resource
 * @property title Title to display, if any
 * @property description What the resource is
 * @property mimeType MIME type of its content
 */
class MCPResourceDefinition(
    val uri: String,
    val name: String,
    val title: String?,
    val description: String,
    val mimeType: String,
)
