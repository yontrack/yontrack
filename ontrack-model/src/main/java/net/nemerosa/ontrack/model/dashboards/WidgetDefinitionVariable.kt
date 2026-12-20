package net.nemerosa.ontrack.model.dashboards

import com.fasterxml.jackson.annotation.JsonInclude
import tools.jackson.databind.JsonNode

/**
 * A variable declared by a [widget definition][WidgetDefinition]. Its value is set for each widget
 * using the definition.
 *
 * The value of an entity variable is stored **by name**, never by ID, so that a definition works on
 * another Yontrack instance: a project as its name, a branch as its project and its name, a promotion
 * level or a validation stamp as its project, its branch and its name. Such a value is an object
 * with the `project`, `branch` and `name` fields its type needs, and the [targets] say which
 * variable of the GraphQL query receives each of them.
 *
 * @property name Name of the variable. For any type but an entity, this is also the name of the
 * variable of the GraphQL query which receives the value.
 * @property label Display name of the variable
 * @property type Type of the variable
 * @property required If a value is required
 * @property default Default value, if any
 * @property choices For a [choice][WidgetDefinitionVariableType.CHOICE], the values to choose from
 * @property targets For an entity type, the variables of the GraphQL query receiving each part of
 * the value
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class WidgetDefinitionVariable(
    val name: String,
    val label: String,
    val type: WidgetDefinitionVariableType,
    val required: Boolean = false,
    val default: JsonNode? = null,
    val choices: List<String>? = null,
    val targets: WidgetDefinitionVariableTargets? = null,
)

/**
 * Names of the variables of the GraphQL query which receive each part of the value of an entity
 * [variable][WidgetDefinitionVariable].
 *
 * @property project Variable receiving the name of the project
 * @property branch Variable receiving the name of the branch (not for a project)
 * @property name Variable receiving the name of the promotion level or of the validation stamp
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class WidgetDefinitionVariableTargets(
    val project: String? = null,
    val branch: String? = null,
    val name: String? = null,
)
