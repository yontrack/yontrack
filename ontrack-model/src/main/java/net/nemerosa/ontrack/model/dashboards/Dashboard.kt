package net.nemerosa.ontrack.model.dashboards

import com.fasterxml.jackson.annotation.JsonIgnore

/**
 * A _dashboard_ is a _layout_ associated to a list of widgets.
 *
 * @property uuid ID of the dashboard
 * @property name Display name for the dashboard
 * @property userScope Private or shared dashboard
 * @property layoutKey ID of the layout to use (no configuration needed)
 * @property widgets List of widgets in this dashboard
 */
data class Dashboard(
    val uuid: String,
    val name: String,
    val userScope: DashboardContextUserScope,
    val widgets: List<WidgetInstance>,
) {

    /**
     * IDs of the widget definitions that the configurable widgets of this dashboard display.
     */
    @get:JsonIgnore
    val widgetDefinitionIds: List<String>
        get() = widgets.mapNotNull { it.widgetDefinitionId }.distinct()

    fun share() = Dashboard(
        uuid = uuid,
        name = name,
        userScope = DashboardContextUserScope.SHARED,
        widgets = widgets
    )

    /**
     * Migrating all the widgets
     */
    fun migrateWidgets(migration: (WidgetInstance) -> WidgetInstance) =
        Dashboard(
            uuid = uuid,
            name = name,
            userScope = userScope,
            widgets = widgets.map { migration(it) },
        )
}
