package net.nemerosa.ontrack.extension.ai.widgets

import net.nemerosa.ontrack.extension.ai.tool.AITool
import net.nemerosa.ontrack.json.JsonParseException
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionContent
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblem
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblemCode
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionValidationService
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionVariable
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionVariableType
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode

/**
 * The only output of the widget designer: a proposed definition - a query, its variables and a view.
 *
 * The proposal is checked by the [WidgetDefinitionValidationService], exactly as a publication is,
 * but for the name, which is the user's and not part of a proposal. Its problems are the result of
 * the call, for the model to fix them. A valid proposal is offered to the user and **never written**
 * to the draft: accepting it is the user's action.
 *
 * The proposal is the `arguments` of the call, stored in its `MODEL_REPLY` step; the result of a
 * valid one, `{"valid": true}`, in its `TOOL_RESULTS` step, says that it is valid. The proposal is
 * not repeated in the result, which is then never truncated, and costs no tokens twice.
 */
@Component
class WidgetProposeDefinitionAITool(
    private val widgetDefinitionValidationService: WidgetDefinitionValidationService,
) : AITool {

    override val name = NAME

    override val description = """
        Proposes a widget definition to the user: a GraphQL `query`, the `variables` it declares and a
        `view`. The proposal is validated exactly as a publication is. When it has problems, they are
        returned, each with its `location` (a JSON Pointer into the proposal, as in `/query` or
        `/view/blocks/0/options/title`), its `code` and a `message`: fix them and propose again. When
        it is valid (`valid: true`), it is shown to the user, who decides whether to accept it into
        their draft - it is never saved by you. Propose the whole definition every time, never a part
        of it.
    """.trimIndent()

    override val inputSchema: JsonNode = """
        {
            "type": "object",
            "properties": {
                "query": {
                    "type": "string",
                    "minLength": 1,
                    "description": "GraphQL query: exactly one operation, a query - never a mutation nor a subscription"
                },
                "variables": {
                    "type": "array",
                    "description": "Variables declared by the definition, whose values are set for each widget using it",
                    "items": {
                        "type": "object",
                        "properties": {
                            "name": {
                                "type": "string",
                                "description": "Name of the variable. For any type but an entity, also the name of the variable of the query receiving the value"
                            },
                            "label": {"type": "string", "description": "Display name of the variable"},
                            "type": {
                                "type": "string",
                                "enum": [${WidgetDefinitionVariableType.entries.joinToString(", ") { "\"${it.name}\"" }}],
                                "description": "Type of the variable. An entity (PROJECT, BRANCH, PROMOTION_LEVEL, VALIDATION_STAMP) is given by its names, through `targets`"
                            },
                            "required": {"type": "boolean", "description": "Whether a value is required"},
                            "default": {"description": "Default value, if any. For an entity, an object with the `project`, `branch` and `name` its type needs"},
                            "choices": {
                                "type": "array",
                                "items": {"type": "string"},
                                "description": "For a CHOICE, the values to choose from"
                            },
                            "targets": {
                                "type": "object",
                                "description": "For an entity, the variables of the query receiving the name of its project, of its branch, and its own name",
                                "properties": {
                                    "project": {"type": "string"},
                                    "branch": {"type": "string"},
                                    "name": {"type": "string"}
                                },
                                "additionalProperties": false
                            }
                        },
                        "required": ["name", "label", "type"],
                        "additionalProperties": false
                    }
                },
                "view": {
                    "type": "object",
                    "description": "The view: {\"version\": 1, \"blocks\": [...]}, made of the blocks given by `${WidgetListBlocksAITool.NAME}`"
                }
            },
            "required": ["query", "view"],
            "additionalProperties": false
        }
    """.parseAsJson()

    override fun execute(input: JsonNode): JsonNode {
        val variableProblems = mutableListOf<WidgetDefinitionProblem>()
        val variables = input.path("variables").mapIndexedNotNull { index, node ->
            try {
                node.parse<WidgetDefinitionVariable>()
            } catch (any: JsonParseException) {
                variableProblems += WidgetDefinitionProblem(
                    location = "${WidgetDefinitionProblem.VARIABLES}/$index",
                    code = WidgetDefinitionProblemCode.VARIABLE_INVALID,
                    message = any.message ?: "The variable cannot be read.",
                )
                null
            }
        }
        val problems = if (variableProblems.isNotEmpty()) {
            variableProblems
        } else {
            val content = WidgetDefinitionContent(
                // The name and the description are the user's: they are not proposed
                name = "",
                description = "",
                query = input.path("query").asString(),
                variables = variables,
                view = input.path("view"),
            )
            widgetDefinitionValidationService.validate(content)
                .filter { it.location != WidgetDefinitionProblem.NAME }
        }
        return if (problems.isEmpty()) {
            mapOf(
                "valid" to true,
                "message" to "The proposal is valid, and is shown to the user, who decides whether to accept it into the draft. It is not saved.",
            ).asJson()
        } else {
            mapOf(
                "valid" to false,
                "problems" to problems,
                "message" to "The proposal is not valid and is not shown to the user. Fix the problems and propose the whole definition again.",
            ).asJson()
        }
    }

    companion object {
        const val NAME = "widget_propose_definition"
    }
}
