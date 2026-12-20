package net.nemerosa.ontrack.extension.ai.tool.core

import graphql.language.OperationDefinition
import graphql.parser.InvalidSyntaxException
import graphql.parser.Parser
import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.tool.AITool
import net.nemerosa.ontrack.extension.ai.tool.AIToolException
import net.nemerosa.ontrack.extension.ai.tool.AIToolResultTruncation
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.json.toObject
import net.nemerosa.ontrack.model.security.SecurityService
import org.springframework.beans.factory.ObjectProvider
import org.springframework.graphql.ExecutionGraphQlService
import org.springframework.graphql.support.DefaultExecutionGraphQlRequest
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import java.util.*

/**
 * Runs a GraphQL query, in-process, as the owner of the session narrowed to read-only.
 *
 * - A document holding a mutation or a subscription is refused before anything runs, whatever
 *   operation is selected. The read-only narrowing refuses the mutations as well
 *   (`ReadOnlyTokenInstrumentation`): this is a second lock, and a clearer message for the model.
 * - The query runs through [ExecutionGraphQlService], the same `GraphQlSource` as the `/graphql`
 *   endpoint: its instrumentations - the depth, complexity, alias and directive limits of
 *   `ontrack.config.graphql.limits`, the read-only check, the deprecation warnings - apply as for any
 *   request.
 * - The GraphQL errors are returned as they are, next to the data.
 * - The result is fitted to [AIConfigProperties.toolResultMaxSize] by [AIToolResultTruncation],
 *   flagged when it is truncated.
 *
 * The GraphQL service is looked up when the tool runs: the GraphQL schema is built from the
 * controllers, some of which reach the tools through the assistant sessions.
 */
@Component
class GraphQLRunQueryAITool(
    private val executionGraphQlService: ObjectProvider<ExecutionGraphQlService>,
    private val securityService: SecurityService,
    private val config: AIConfigProperties,
) : AITool {

    override val name = "graphql_run_query"

    override val description = """
        Runs a GraphQL query against Yontrack and returns its result, `data` and `errors`, as GraphQL
        returns them. The query runs as the user, read-only: it sees only what the user may see, and
        only queries are allowed - a mutation or a subscription is refused. Write the query from what
        `graphql_describe_type` says, starting from the `Query` type, and never use a deprecated field.
        Select only the fields you need and keep lists short (use the arguments limiting their size,
        such as `count`, `first` or `size`): the size of the result is capped, and a result too large
        comes back with `truncated: true` and its lists cut - narrow the query to get the rest. Limits
        on the depth, the complexity and the aliases of a query apply, an error saying which one was
        reached. Pass the values as `variables` rather than in the text of the query.
    """.trimIndent()

    override val inputSchema: JsonNode = """
        {
            "type": "object",
            "properties": {
                "query": {
                    "type": "string",
                    "minLength": 1,
                    "description": "GraphQL document: one or several queries"
                },
                "variables": {
                    "type": "object",
                    "description": "Values of the variables of the query, by name"
                },
                "operationName": {
                    "type": "string",
                    "description": "Query to run, when the document holds several"
                }
            },
            "required": ["query"],
            "additionalProperties": false
        }
    """.parseAsJson()

    override fun execute(input: JsonNode): JsonNode {
        val query = input.path("query").asString()
        val operationName = input.path("operationName").takeIf { it.isString }?.asString()

        @Suppress("UNCHECKED_CAST")
        val variables = (input.get("variables")?.takeIf { it.isObject }?.toObject() as Map<String, Any?>?)
            ?: emptyMap()

        // Refusing the mutations and the subscriptions before anything runs
        val document = try {
            Parser.parse(query)
        } catch (ex: InvalidSyntaxException) {
            return mapOf("errors" to listOf(ex.toInvalidSyntaxError().toSpecification())).asJson()
        }
        val refused = document.getDefinitionsOfType(OperationDefinition::class.java)
            .map { it.operation }
            .filter { it != OperationDefinition.Operation.QUERY }
            .distinct()
        if (refused.isNotEmpty()) {
            throw AIToolException(
                "Only queries can be run: the document holds a " +
                        refused.joinToString(" and a ") { it.name.lowercase() } +
                        ". Nothing was run."
            )
        }

        val response = securityService.asReadOnly {
            executionGraphQlService.getObject().execute(
                DefaultExecutionGraphQlRequest(
                    /* document = */ query,
                    /* operationName = */ operationName,
                    /* variables = */ variables,
                    /* extensions = */ null,
                    /* id = */ UUID.randomUUID().toString(),
                    /* locale = */ null,
                )
            ).block()
        } ?: throw AIToolException("The query returned no response.")

        return AIToolResultTruncation.truncate(response.toMap().asJson(), config.toolResultMaxSize)
    }
}
