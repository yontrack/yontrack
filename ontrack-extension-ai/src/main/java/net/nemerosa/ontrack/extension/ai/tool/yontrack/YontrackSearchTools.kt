package net.nemerosa.ontrack.extension.ai.tool.yontrack

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.tool.AIToolException
import net.nemerosa.ontrack.extension.ai.tool.AIToolResultTruncation
import net.nemerosa.ontrack.extension.ai.tool.yontrack.YontrackToolSupport.Companion.optionalInt
import net.nemerosa.ontrack.extension.ai.tool.yontrack.YontrackToolSupport.Companion.optionalText
import net.nemerosa.ontrack.json.toObject
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.JsonNodeFactory

/**
 * Searches as the sidecar does on Yontrack 6: one `search(query, types)` request, mapped to the page
 * shape of its outputs - `pageItems`, `pageInfo.totalSize`, `capped` and `message`.
 */
private fun YontrackToolSupport.search(query: String, type: String?, size: Int): JsonNode {
    val search = query(
        """
            query SearchResults(${'$'}query: String!, ${'$'}types: [String!], ${'$'}size: Int) {
                search(query: ${'$'}query, types: ${'$'}types, size: ${'$'}size) {
                    items { type { id name description } title description accuracy data }
                    total
                    capped
                    message
                }
            }
        """,
        mapOf(
            "query" to query,
            "types" to type?.let { listOf(it) },
            "size" to size,
        ),
    ).path("search")
    return JsonNodeFactory.instance.objectNode().apply {
        set("pageItems", search.path("items").takeIf { it.isArray } ?: JsonNodeFactory.instance.arrayNode())
        putObject("pageInfo").put("totalSize", search.path("total").asInt(0))
        put("capped", search.path("capped").asBoolean(false))
        set("message", search.path("message").takeIf { !it.isMissingNode } ?: JsonNodeFactory.instance.nullNode())
    }
}

private val SIZE = intProperty("size", "Max number of results", 10)

@Component
class SearchYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackTool(
    name = "search",
    description = "Full-text search across all Yontrack entities (projects, branches, builds, etc.)",
    schema = objectSchema(
        stringProperty("token", "Search query") + ", " +
                stringProperty("type", "Type of result to search for (e.g. 'project', 'build'); all types when omitted") + ", " +
                SIZE,
        "token",
    ),
) {
    override fun execute(input: JsonNode): JsonNode =
        support.search(input.path("token").asString(), input.optionalText("type"), input.optionalInt("size", 10))
}

@Component
class SearchCommitsYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackTool(
    name = "search_commits",
    description = "Search for SCM commits by keyword or commit message",
    schema = objectSchema(stringProperty("token", "Search query (keyword or commit message fragment)") + ", " + SIZE, "token"),
) {
    override fun execute(input: JsonNode): JsonNode =
        support.search(input.path("token").asString(), "scm-commit", input.optionalInt("size", 10))
}

@Component
class SearchIssuesYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackTool(
    name = "search_issues",
    description = "Search for SCM issues by keyword or issue key",
    schema = objectSchema(stringProperty("token", "Search query (keyword or issue key)") + ", " + SIZE, "token"),
) {
    override fun execute(input: JsonNode): JsonNode =
        support.search(input.path("token").asString(), "scm-issue", input.optionalInt("size", 10))
}

/**
 * The raw GraphQL query of the sidecar, always run as the user narrowed to read-only: a mutation is
 * refused by the read-only narrowing (`ReadOnlyTokenInstrumentation`), whatever precedes it in the
 * document - never by inspecting its text.
 *
 * As the GraphQL client of the sidecar, it returns the `data` of the response, and fails with the
 * messages of its errors. The result is fitted to `tool-result-max-size` by
 * [AIToolResultTruncation], flagged when truncated.
 */
@Component
class GraphQLQueryYontrackTool(
    private val support: YontrackToolSupport,
    private val config: AIConfigProperties,
) : AbstractYontrackTool(
    name = "graphql_query",
    description = "Execute a raw GraphQL query against the Yontrack API. Prefer this over the simpler tools whenever: (1) no existing tool covers the exact data needed, (2) the task would otherwise require calling simpler tools in a loop (N+1 pattern — e.g. fetching validation runs for each of N builds), or (3) multiple related entities can be retrieved in a single round-trip (e.g. builds with their promotion runs and build links). Read the yontrack://schema resource first to understand available types and fields.",
    schema = objectSchema(
        stringProperty("query", "GraphQL query string") + ", " +
                """"variables": {"type": "object", "description": "Query variables"}""",
        "query",
    ),
) {
    override fun execute(input: JsonNode): JsonNode {
        @Suppress("UNCHECKED_CAST")
        val variables = (input.get("variables")?.takeIf { it.isObject }?.toObject() as Map<String, Any?>?)
            ?: emptyMap()
        val response = support.execute(input.path("query").asString(), variables)
        val errors = response.path("errors")
        if (errors.isArray && errors.size() > 0) {
            throw AIToolException(errors.values().joinToString("; ") { it.path("message").asString() })
        }
        return AIToolResultTruncation.truncate(response.path("data"), config.toolResultMaxSize)
    }
}
