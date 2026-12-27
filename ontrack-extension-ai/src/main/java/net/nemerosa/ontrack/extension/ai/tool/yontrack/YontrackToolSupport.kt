package net.nemerosa.ontrack.extension.ai.tool.yontrack

import net.nemerosa.ontrack.extension.ai.tool.AIToolException
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.ui.controller.UILocations
import org.springframework.beans.factory.ObjectProvider
import org.springframework.graphql.ExecutionGraphQlService
import org.springframework.graphql.support.DefaultExecutionGraphQlRequest
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.JsonNodeFactory
import tools.jackson.databind.node.ObjectNode
import java.util.*

/**
 * What the Yontrack tools - the tool set of the `yontrack-mcp` sidecar, served by the MCP server of
 * Yontrack itself (#2303) - share: running their GraphQL queries in-process, and the links to the UI.
 *
 * Each tool runs the query the sidecar sends to the GraphQL API, and shapes its data the same way:
 * the outputs are those of the sidecar, for the clients written against it.
 *
 * The GraphQL service is looked up when a tool runs: the GraphQL schema is built from the
 * controllers, some of which reach the tools through the assistant sessions.
 */
@Component
class YontrackToolSupport(
    private val executionGraphQlService: ObjectProvider<ExecutionGraphQlService>,
    private val securityService: SecurityService,
    private val uiLocations: UILocations,
) {

    /**
     * Runs a GraphQL document as the current user, narrowed to read-only.
     *
     * @param query GraphQL document
     * @param variables Values of its variables - a null one is left out, as the sidecar leaves out
     * an undefined one
     * @param operationName Operation to run, when the document holds several
     * @return The GraphQL response, `data` and `errors`, as GraphQL returns it
     */
    fun execute(query: String, variables: Map<String, Any?>, operationName: String? = null): JsonNode =
        securityService.asReadOnly { run(query, variables, operationName) }

    private fun run(query: String, variables: Map<String, Any?>, operationName: String?): JsonNode {
        val response = executionGraphQlService.getObject().execute(
            DefaultExecutionGraphQlRequest(
                /* document = */ query,
                /* operationName = */ operationName,
                /* variables = */ variables.filterValues { it != null },
                /* extensions = */ null,
                /* id = */ UUID.randomUUID().toString(),
                /* locale = */ null,
            )
        ).block() ?: throw AIToolException("The query returned no response.")
        return response.toMap().asJson()
    }

    /**
     * Runs a GraphQL mutation as the current user, **not** narrowed to read-only: what the write
     * tools do (#2304), only ever through the agent-action service. The permissions - and, for an
     * agent, the agent policy - apply as for any GraphQL mutation.
     *
     * @param mutation GraphQL document
     * @param variables Values of its variables - a null one is left out
     * @param field Field of the mutation, whose payload carries the user errors
     * @return The payload of the mutation, as the GraphQL client of the sidecar gets it
     * @throws AIToolException With the messages of the GraphQL errors, or of the user errors of the
     * payload, as the sidecar joins them
     */
    fun mutate(mutation: String, variables: Map<String, Any?>, field: String): JsonNode {
        val response = run(mutation, variables, null)
        val errors = response.path("errors")
        if (errors.isArray && errors.size() > 0) {
            throw AIToolException(errors.values().joinToString("; ") { it.path("message").asString() })
        }
        val payload = response.path("data").path(field)
        val userErrors = payload.path("errors")
        if (userErrors.isArray && userErrors.size() > 0) {
            throw AIToolException(userErrors.values().joinToString(", ") { it.path("message").asString() })
        }
        return payload
    }

    /**
     * Runs a GraphQL query and returns its `data`, as the GraphQL client of the sidecar does.
     *
     * @throws AIToolException With the messages of the GraphQL errors, if any
     */
    fun query(query: String, variables: Map<String, Any?> = emptyMap()): JsonNode {
        val response = execute(query, variables)
        val errors = response.path("errors")
        if (errors.isArray && errors.size() > 0) {
            throw AIToolException(errors.values().joinToString("; ") { it.path("message").asString() })
        }
        return response.path("data")
    }

    /**
     * Link to a page of the Yontrack UI, from the configured UI URL (`ontrack.config.url`)
     */
    fun uiLink(path: String): String = uiLocations.page(path)

    /**
     * Link to a slot
     */
    fun slotLink(slotId: String): String = uiLink("extension/environments/slot/$slotId")

    /**
     * Link to a slot pipeline
     */
    fun pipelineLink(pipelineId: String): String = uiLink("extension/environments/pipeline/$pipelineId")

    /**
     * A build as the agent-context tools give it: `name`, `displayName` and a `link` to its page
     */
    fun compactBuild(build: JsonNode): ObjectNode = JsonNodeFactory.instance.objectNode()
        .put("name", build.path("name").asString())
        .put("displayName", build.path("displayName").asString())
        .put("link", uiLink("build/${build.path("id").asString()}"))

    companion object {

        /**
         * First item of a list, or a missing node
         */
        fun JsonNode.first(): JsonNode = path(0)

        /**
         * The node, or an empty array when it is not one
         */
        fun JsonNode.arrayOrEmpty(): JsonNode =
            if (isArray) this else JsonNodeFactory.instance.arrayNode()

        /**
         * Text of an optional input, null when missing
         */
        fun JsonNode.optionalText(name: String): String? =
            get(name)?.takeIf { it.isString }?.asString()

        /**
         * Integer of an optional input, [default] when missing
         */
        fun JsonNode.optionalInt(name: String, default: Int): Int =
            get(name)?.takeIf { it.isNumber }?.asInt() ?: default
    }
}
