package net.nemerosa.ontrack.model.dashboards

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonInclude
import tools.jackson.databind.JsonNode

@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
data class DashboardDefinition(
    val uuid: String? = null,
    val name: String,
    val widgets: List<DashboardDefinitionWidget> = emptyList(),
)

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
