package net.nemerosa.ontrack.extension.ai.chat

import net.nemerosa.ontrack.json.toObject
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblem
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblemCode
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionVariable
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionVariableType
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.JsonNodeFactory

/**
 * A chart of the chat (#2310) is a widget definition - a query, its variables and a view - with a
 * title, whose view is **one** chart block. What is pure about it: the checks a widget definition
 * does not do, the values its query runs with, and what the model is told of its data.
 *
 * The checks of a widget definition themselves are the ones of the
 * [WidgetDefinitionValidationService][net.nemerosa.ontrack.model.dashboards.WidgetDefinitionValidationService],
 * run by [RenderChartAITool].
 */
object ChartDefinition {

    /** The blocks a chart can be */
    val CHART_BLOCKS = listOf("ChartLine", "ChartBar", "ChartPie")

    /** Location of the title, in the input of [RenderChartAITool] */
    const val TITLE = "/title"

    /** Number of items given to the model as a sample of the data */
    const val SAMPLE_SIZE = 5

    /**
     * The checks of a chart beyond the ones of a widget definition: a title, one block of the
     * [CHART_BLOCKS], and a default for every required variable - the chart runs with the defaults.
     *
     * @return The problems, none for a chart
     */
    fun check(title: String, variables: List<WidgetDefinitionVariable>, view: JsonNode): List<WidgetDefinitionProblem> {
        val problems = mutableListOf<WidgetDefinitionProblem>()
        if (title.isBlank()) {
            problems += WidgetDefinitionProblem(
                location = TITLE,
                code = WidgetDefinitionProblemCode.NAME_REQUIRED,
                message = "A chart has a title.",
            )
        }
        val blocks = view.path("blocks")
        if (blocks.isArray) {
            if (blocks.size() != 1) {
                problems += WidgetDefinitionProblem(
                    location = "${WidgetDefinitionProblem.VIEW}/blocks",
                    code = WidgetDefinitionProblemCode.VIEW_INVALID,
                    message = "A chart is exactly one block, not ${blocks.size()}.",
                )
            } else {
                val type = blocks.path(0).path("type")
                if (!type.isString || type.asString() !in CHART_BLOCKS) {
                    problems += WidgetDefinitionProblem(
                        location = "${WidgetDefinitionProblem.VIEW}/blocks/0/type",
                        code = WidgetDefinitionProblemCode.VIEW_INVALID,
                        message = "A chart is a ${CHART_BLOCKS.dropLast(1).joinToString(", ")} or ${CHART_BLOCKS.last()} block, not $type.",
                    )
                }
            }
        }
        // A view without blocks is a problem of the widget definition
        variables.forEachIndexed { index, variable ->
            if (variable.required && (variable.default == null || variable.default!!.isNull)) {
                problems += WidgetDefinitionProblem(
                    location = "${WidgetDefinitionProblem.VARIABLES}/$index/default",
                    code = WidgetDefinitionProblemCode.VARIABLE_INVALID,
                    message = "The chart runs with the defaults of its variables: the required variable `${variable.name}` needs one.",
                )
            }
        }
        return problems
    }

    /**
     * The variables of the GraphQL query, from the defaults of the variables of the chart: a value
     * under the name of its variable, and each part of an entity under the name its targets give -
     * as `graphQLVariables` does in the UI.
     */
    fun queryVariables(variables: List<WidgetDefinitionVariable>): Map<String, Any?> {
        val result = linkedMapOf<String, Any?>()
        variables.forEach { variable ->
            val value = variable.default?.takeIf { !it.isNull }
            val parts = ENTITY_PARTS[variable.type]
            if (parts != null) {
                parts.forEach { (part, target) ->
                    target(variable)?.let { name ->
                        result[name] = value?.path(part)?.takeIf { it.isString }?.asString()
                    }
                }
            } else {
                result[variable.name] = value?.toObject()
            }
        }
        return result
    }

    private val ENTITY_PARTS: Map<WidgetDefinitionVariableType, List<Pair<String, (WidgetDefinitionVariable) -> String?>>> = run {
        val project: Pair<String, (WidgetDefinitionVariable) -> String?> = "project" to { it.targets?.project }
        val branch: Pair<String, (WidgetDefinitionVariable) -> String?> = "branch" to { it.targets?.branch }
        val name: Pair<String, (WidgetDefinitionVariable) -> String?> = "name" to { it.targets?.name }
        mapOf(
            WidgetDefinitionVariableType.PROJECT to listOf(project),
            WidgetDefinitionVariableType.BRANCH to listOf(project, branch),
            WidgetDefinitionVariableType.PROMOTION_LEVEL to listOf(project, branch, name),
            WidgetDefinitionVariableType.VALIDATION_STAMP to listOf(project, branch, name),
        )
    }

    /**
     * What the `data` of the chart block reads in the result of the query, before any transform:
     * its path - followed through the datasets of the view - the number of items there and the first
     * of them.
     *
     * @param view View of the chart
     * @param data `data` of the result of the query
     * @param sampleSize Number of items in the sample
     */
    fun summary(view: JsonNode, data: JsonNode, sampleSize: Int = SAMPLE_SIZE): ChartSummary {
        var binding = view.path("blocks").path(0).path("options").path("data")
        var transformed = false
        var path: String? = null
        // Following the datasets, never looping
        val seen = mutableSetOf<String>()
        while (binding.isObject) {
            transformed = transformed || binding.path("transforms").let { it.isArray && it.size() > 0 }
            val direct = binding.path("\$path")
            val dataset = binding.path("\$data")
            if (direct.isString) {
                path = direct.asString()
                break
            } else if (dataset.isString && seen.add(dataset.asString())) {
                // `/name` is the dataset `name`, and what follows a path in it
                val pointer = dataset.asString().removePrefix("/")
                val name = pointer.substringBefore("/")
                binding = view.path("datasets").path(name)
            } else {
                break
            }
        }
        val items = path?.let { pointer ->
            runCatching { data.at(if (pointer == "/") "" else pointer) }.getOrNull()
        }?.takeIf { it.isArray }
        val sample = JsonNodeFactory.instance.arrayNode()
        items?.values()?.take(sampleSize)?.forEach { sample.add(it) }
        return ChartSummary(
            path = path,
            rows = items?.size(),
            sample = sample,
            transformed = transformed,
        )
    }
}

/**
 * What the data of a chart reads, before its transforms.
 *
 * @property path Path of its items in the result of the query, if any
 * @property rows Number of items there, `null` when the path reads no array
 * @property sample The first items
 * @property transformed Whether transforms apply to the items before they are drawn
 */
data class ChartSummary(
    val path: String?,
    val rows: Int?,
    val sample: JsonNode,
    val transformed: Boolean,
)
