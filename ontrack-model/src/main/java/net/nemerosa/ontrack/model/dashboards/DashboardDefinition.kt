package net.nemerosa.ontrack.model.dashboards

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonInclude
import tools.jackson.databind.JsonNode

/**
 * A dashboard in its YAML form.
 *
 * @property uuid ID of the dashboard, never exported
 * @property name Display name of the dashboard
 * @property widgetDefinitions The widget definitions the dashboard uses, so that the dashboard moves
 * between instances as one file. `null` when it uses none.
 * @property widgets Widgets of the dashboard. A configurable widget refers to its definition by
 * **name**, in the `definition` field of its configuration, and never by ID.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
data class DashboardDefinition(
    val uuid: String? = null,
    val name: String,
    val widgetDefinitions: List<DashboardDefinitionWidgetDefinition>? = null,
    val widgets: List<DashboardDefinitionWidget> = emptyList(),
)

/**
 * A [widget definition][WidgetDefinition] in the YAML form of a dashboard using it: what its author
 * wrote, and nothing which belongs to one instance - no ID, no owner, no scope, no state.
 *
 * @property name Name of the definition, which identifies it in the file and on the instance
 * @property description Description of the definition
 * @property query GraphQL query
 * @property variables Variables declared by the definition
 * @property view How the result of the query is displayed
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
data class DashboardDefinitionWidgetDefinition(
    val name: String,
    val description: String = "",
    val query: String,
    val variables: List<WidgetDefinitionVariable> = emptyList(),
    val view: JsonNode,
) {

    fun toContent() = WidgetDefinitionContent(
        name = name,
        description = description,
        query = query,
        variables = variables,
        view = view,
    )

    companion object {
        fun of(definition: WidgetDefinition) = DashboardDefinitionWidgetDefinition(
            name = definition.name,
            description = definition.description,
            query = definition.query,
            variables = definition.variables,
            view = definition.view,
        )
    }
}

/**
 * A widget of a dashboard in its YAML form. Not to be confused with a [WidgetDefinition], the
 * user-authored description of a widget.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
data class DashboardDefinitionWidget(
    val uuid: String? = null,
    val key: String,
    val layout: WidgetLayout,
    val config: JsonNode? = null,
)
