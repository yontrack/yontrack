package net.nemerosa.ontrack.model.dashboards

import com.fasterxml.jackson.annotation.JsonIgnore
import net.nemerosa.ontrack.model.dashboards.widgets.ConfigurableWidget
import net.nemerosa.ontrack.model.dashboards.widgets.ConfigurableWidgetConfig
import tools.jackson.databind.JsonNode

/**
 * A _widget instance_ is the association of a _widget_ and its _configuration_.
 *
 * @property uuid Unique ID of this widget instance (since several widgets of the same type/key)
 * can be present in a dashboard.
 * @property key Identifier of the widget _type_
 * @property config Configuration for this widget inside the dashboard.
 * @property layout Position of the widget instead the dashboard
 */
data class WidgetInstance(
    val uuid: String,
    val key: String,
    val config: JsonNode,
    val layout: WidgetLayout,
) {

    /**
     * For a [configurable widget][ConfigurableWidget], the ID of the widget definition it
     * displays. `null` for any other widget, and when its configuration holds no definition.
     */
    @get:JsonIgnore
    val widgetDefinitionId: String?
        get() = if (key == ConfigurableWidget.KEY) ConfigurableWidgetConfig.definitionIdOf(config) else null

    fun adaptLayout(migration: (WidgetLayout) -> WidgetLayout) =
        WidgetInstance(
            uuid = uuid,
            key = key,
            config = config,
            layout = migration(layout),
        )

    fun adaptConfig(migration: (JsonNode) -> JsonNode) =
        WidgetInstance(
            uuid = uuid,
            key = key,
            config = migration(this.config),
            layout = layout,
        )
}
