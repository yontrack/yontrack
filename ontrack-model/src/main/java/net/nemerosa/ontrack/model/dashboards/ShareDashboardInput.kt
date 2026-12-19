package net.nemerosa.ontrack.model.dashboards

/**
 * @property uuid UUID of the dashboard to share
 * @property shareWidgetDefinitions Shares, in the same step, the private widget definitions the
 * dashboard uses. Without it, sharing a dashboard which uses private definitions is refused.
 */
data class ShareDashboardInput(
    val uuid: String,
    val shareWidgetDefinitions: Boolean = false,
)
