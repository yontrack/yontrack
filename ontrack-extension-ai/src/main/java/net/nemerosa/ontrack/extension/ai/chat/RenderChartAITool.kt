package net.nemerosa.ontrack.extension.ai.chat

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.tool.AITool
import net.nemerosa.ontrack.extension.ai.tool.AIToolException
import net.nemerosa.ontrack.extension.ai.tool.AIToolResultTruncation
import net.nemerosa.ontrack.extension.ai.widgets.WidgetDefinitionInput
import net.nemerosa.ontrack.extension.ai.widgets.WidgetListBlocksAITool
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionContent
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblem
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblemCode
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionValidationService
import net.nemerosa.ontrack.model.security.SecurityService
import org.springframework.beans.factory.ObjectProvider
import org.springframework.graphql.ExecutionGraphQlService
import org.springframework.graphql.support.DefaultExecutionGraphQlRequest
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import java.util.*

/**
 * A live chart in a reply of the chat (#2310). Its input is a widget definition - a query, its
 * variables and a view of one chart block - and a title: never the data, which the UI reads by
 * running the query as the user viewing the conversation, each time it is shown.
 *
 * 1. The definition is checked by the [WidgetDefinitionValidationService], as a publication is -
 *    the title standing for the name - and by [ChartDefinition.check].
 * 2. The query is run as the user, read-only, with the defaults of the variables: a GraphQL error
 *    is a problem of the definition.
 * 3. A valid chart returns `{"valid": true}` with a summary of its data for the model to comment on
 *    - the number of items its block reads and the first of them - fitted to
 *    `ontrack.config.extension.ai.tool-result-max-size`. An invalid one returns its problems, for
 *    the model to fix them within its turn.
 *
 * The chart is the `arguments` of the call, stored in its `MODEL_REPLY` step; its `TOOL_RESULTS`
 * step says it is valid: the two make the chart step the UI renders. The data itself is not stored.
 */
@Component
class RenderChartAITool(
    private val widgetDefinitionValidationService: WidgetDefinitionValidationService,
    private val executionGraphQlService: ObjectProvider<ExecutionGraphQlService>,
    private val securityService: SecurityService,
    private val config: AIConfigProperties,
) : AITool {

    override val name = NAME

    override val description = """
        Shows the user a live chart, in your reply: a line chart for a trend over time, a bar chart to
        compare categories, a pie chart for the parts of a whole. A chart is a widget definition - a
        GraphQL `query`, the `variables` it declares and a `view` of exactly one block, `ChartLine`,
        `ChartBar` or `ChartPie` - with a `title`. Never put data in it: the query is run as the user
        each time the conversation is shown. Get the options of the chart blocks, and the arguments of
        the transforms you use (`bucket` and `group-by` with `aggregate` to count per day or per
        category), from `${WidgetListBlocksAITool.NAME}` before the first chart. A variable is run with
        its `default`: prefer literals in the query. The chart is validated, and its query run: when it
        has problems, they are returned with their `location` (a JSON Pointer into the input), `code`
        and `message` - fix them and call again. When it is valid (`valid: true`), it is shown to the
        user, and the result gives `rows`, the number of items its data reads before the transforms,
        and a `sample` of them: comment on the chart in a few words, never repeat its data as a table.
    """.trimIndent()

    override val inputSchema: JsonNode = """
        {
            "type": "object",
            "properties": {
                "title": {
                    "type": "string",
                    "minLength": 1,
                    "description": "Title of the chart, as in `Build duration - main, last 30 days`"
                },
                "query": {
                    "type": "string",
                    "minLength": 1,
                    "description": "GraphQL query: exactly one operation, a query - never a mutation nor a subscription"
                },
                "variables": ${WidgetDefinitionInput.VARIABLES_SCHEMA},
                "view": {
                    "type": "object",
                    "description": "The view: {\"version\": 1, \"blocks\": [<one ChartLine, ChartBar or ChartPie block>]}, with optional `datasets`"
                }
            },
            "required": ["title", "query", "view"],
            "additionalProperties": false
        }
    """.parseAsJson()

    override fun execute(input: JsonNode): JsonNode {
        val title = input.path("title").asString("")
        val query = input.path("query").asString("")
        val view = input.path("view")
        val (variables, variableProblems) = WidgetDefinitionInput.parseVariables(input)
        if (variableProblems.isNotEmpty()) {
            return invalid(variableProblems)
        }
        val content = WidgetDefinitionContent(
            name = title,
            description = "",
            query = query,
            variables = variables,
            view = view,
        )
        val problems = widgetDefinitionValidationService.validate(content)
            // The title is the name
            .filter { it.location != WidgetDefinitionProblem.NAME } +
                ChartDefinition.check(title, variables, view)
        if (problems.isNotEmpty()) {
            return invalid(problems)
        }

        val response = securityService.asReadOnly {
            executionGraphQlService.getObject().execute(
                DefaultExecutionGraphQlRequest(
                    /* document = */ query,
                    /* operationName = */ null,
                    /* variables = */ ChartDefinition.queryVariables(variables),
                    /* extensions = */ null,
                    /* id = */ UUID.randomUUID().toString(),
                    /* locale = */ null,
                )
            ).block()
        } ?: throw AIToolException("The query of the chart returned no response.")

        if (response.errors.isNotEmpty()) {
            return invalid(
                response.errors.map { error ->
                    WidgetDefinitionProblem(
                        location = WidgetDefinitionProblem.QUERY,
                        code = WidgetDefinitionProblemCode.QUERY_INVALID,
                        message = error.message ?: "The query failed.",
                    )
                }
            )
        }
        val data = (response.getData<Any>() ?: emptyMap<String, Any>()).asJson()
        val summary = ChartDefinition.summary(view, data)
        val message = when {
            summary.rows == null -> "The chart is shown to the user, but its data reads nothing at `${summary.path}` " +
                    "in the result of the query: either there is nothing to show, or the path is wrong. " +
                    "Check the path against the result, or tell the user there is no data."

            summary.rows == 0 -> "The chart is shown to the user, without any item to draw. Tell the user there is no data."
            summary.transformed -> "The chart is shown to the user. `rows` and `sample` are the items before the " +
                    "transforms of the view, which the UI applies. Comment on the chart in a few words."

            else -> "The chart is shown to the user. Comment on it in a few words."
        }
        val result = mapOf(
            "valid" to true,
            "rows" to summary.rows,
            "sample" to summary.sample,
            "message" to message,
        ).asJson()
        return AIToolResultTruncation.truncate(result, config.toolResultMaxSize)
    }

    private fun invalid(problems: List<WidgetDefinitionProblem>): JsonNode = mapOf(
        "valid" to false,
        "problems" to problems,
        "message" to "The chart is not valid and is not shown to the user. Fix the problems and call again with the whole chart.",
    ).asJson()

    companion object {
        const val NAME = "render_chart"
    }
}
