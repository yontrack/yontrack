package net.nemerosa.ontrack.extension.ai.widgets

import net.nemerosa.ontrack.json.JsonParseException
import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblem
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblemCode
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionVariable
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionVariableType
import tools.jackson.databind.JsonNode

/**
 * What the tools taking a widget definition as input share: the proposal of the widget designer
 * ([WidgetProposeDefinitionAITool]) and the chart of the chat
 * ([RenderChartAITool][net.nemerosa.ontrack.extension.ai.chat.RenderChartAITool]).
 */
object WidgetDefinitionInput {

    /**
     * JSON schema of the `variables` of a definition, in the input of a tool.
     */
    val VARIABLES_SCHEMA = """
            {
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
            }
    """.trimIndent()

    /**
     * The `variables` of the input of a tool, each one which cannot be read being a problem.
     *
     * @return The variables which could be read, and the problems of the others
     */
    fun parseVariables(input: JsonNode): Pair<List<WidgetDefinitionVariable>, List<WidgetDefinitionProblem>> {
        val problems = mutableListOf<WidgetDefinitionProblem>()
        val variables = input.path("variables").mapIndexedNotNull { index, node ->
            try {
                node.parse<WidgetDefinitionVariable>()
            } catch (any: JsonParseException) {
                problems += WidgetDefinitionProblem(
                    location = "${WidgetDefinitionProblem.VARIABLES}/$index",
                    code = WidgetDefinitionProblemCode.VARIABLE_INVALID,
                    message = any.message ?: "The variable cannot be read.",
                )
                null
            }
        }
        return variables to problems
    }
}
