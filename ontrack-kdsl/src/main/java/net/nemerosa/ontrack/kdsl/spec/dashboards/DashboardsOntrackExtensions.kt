package net.nemerosa.ontrack.kdsl.spec.dashboards

import com.apollographql.apollo.api.Optional
import tools.jackson.databind.JsonNode
import net.nemerosa.ontrack.kdsl.connector.graphql.convert
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.ApplyDashboardsMutation
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.DeleteDashboardMutation
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.SaveDashboardMutation
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.ShareDashboardMutation
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.UserDashboardDetailsQuery
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.UserDashboardsYamlQuery
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.UserDashboardsQuery
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.DashboardContextUserScope
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.WidgetInstanceInput
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.WidgetLayoutInput
import net.nemerosa.ontrack.kdsl.connector.graphqlConnector
import net.nemerosa.ontrack.kdsl.spec.Ontrack

/**
 * Saves a dashboard, creating it or replacing the one already carrying [uuid].
 *
 * Yontrack refuses a second dashboard with the same name unless the UUID matches, so
 * passing a stable UUID is what makes saving the same dashboard twice an update.
 */
fun Ontrack.saveDashboard(
    uuid: String,
    name: String,
    widgets: List<DashboardWidget>,
    userScope: DashboardContextUserScope = DashboardContextUserScope.SHARED,
) {
    graphqlConnector.mutate(
        SaveDashboardMutation(
            uuid = uuid,
            name = name,
            userScope = userScope,
            widgets = widgets.map {
                WidgetInstanceInput(
                    uuid = Optional.presentIfNotNull(it.uuid),
                    key = it.key,
                    config = it.config,
                    layout = WidgetLayoutInput(
                        x = it.layout.x,
                        y = it.layout.y,
                        w = it.layout.w,
                        h = it.layout.h,
                    ),
                )
            },
        )
    ) { it?.saveDashboard?.payloadInterfaceUserErrors?.convert() }
}

/**
 * One widget on a dashboard.
 *
 * @property uuid Kept across saves, so that a re-saved dashboard keeps the same widgets
 * rather than a new set of them.
 * @property key Widget type, such as `home/LastActiveProjects`.
 * @property config Widget configuration, whose shape depends on [key].
 */
data class DashboardWidget(
    val uuid: String,
    val key: String,
    val config: JsonNode,
    val layout: DashboardWidgetLayout,
)

/**
 * Where a widget sits on the dashboard grid, which is 12 columns wide.
 */
data class DashboardWidgetLayout(
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
)

/**
 * The dashboards this account can see: the built-in one, the shared ones, and its own
 * private ones. Another account's private dashboards are not visible and cannot be listed.
 */
fun Ontrack.dashboards(): List<Dashboard> =
    graphqlConnector.query(UserDashboardsQuery())
        ?.userDashboards
        ?.map {
            Dashboard(
                uuid = it.uuid,
                name = it.name,
                userScope = it.userScope,
            )
        }
        ?: emptyList()

/**
 * What a dashboard holds, `null` when this account cannot see it: its widgets, and the private
 * widget definitions its configurable widgets use.
 */
fun Ontrack.findDashboard(uuid: String): DashboardDetails? =
    graphqlConnector.query(UserDashboardDetailsQuery())
        ?.userDashboards
        ?.find { it.uuid == uuid }
        ?.let { dashboard ->
            DashboardDetails(
                uuid = dashboard.uuid,
                name = dashboard.name,
                userScope = dashboard.userScope,
                widgets = dashboard.widgets.map {
                    DashboardWidget(
                        uuid = it.uuid,
                        key = it.key,
                        config = it.config,
                        layout = DashboardWidgetLayout(
                            x = it.layout.x,
                            y = it.layout.y,
                            w = it.layout.w,
                            h = it.layout.h,
                        ),
                    )
                },
                privateWidgetDefinitions = dashboard.privateWidgetDefinitions.map {
                    DashboardWidgetDefinition(id = it.id, name = it.name)
                },
            )
        }

/**
 * Shares a private dashboard with every user. This cannot be undone.
 *
 * @param shareWidgetDefinitions Shares the private widget definitions the dashboard uses in the
 * same step. Without it, sharing a dashboard which uses private definitions is refused.
 */
fun Ontrack.shareDashboard(uuid: String, shareWidgetDefinitions: Boolean = false) {
    graphqlConnector.mutate(
        ShareDashboardMutation(
            uuid = uuid,
            shareWidgetDefinitions = shareWidgetDefinitions,
        )
    ) { it?.shareDashboard?.payloadInterfaceUserErrors?.convert() }
}

/**
 * Exports a dashboard as YAML, ready for [applyDashboards]. The widget definitions it uses are
 * embedded, and referred to by name: no identifier of this instance is exported.
 *
 * @return The YAML, `null` when this account cannot see the dashboard
 */
fun Ontrack.exportDashboard(uuid: String): String? =
    graphqlConnector.query(UserDashboardsYamlQuery())
        ?.userDashboards
        ?.find { it.uuid == uuid }
        ?.asYaml

/**
 * Imports dashboards from YAML, as shared ones, found by name. The widget definitions embedded in
 * a dashboard are created or updated as shared published definitions, found by name too.
 *
 * @return The dashboards which were created or updated
 */
fun Ontrack.applyDashboards(yaml: String): List<Dashboard> =
    graphqlConnector.mutate(
        ApplyDashboardsMutation(yaml)
    ) { it?.applyDashboards?.payloadInterfaceUserErrors?.convert() }
        ?.applyDashboards
        ?.dashboards
        ?.map {
            Dashboard(
                uuid = it.uuid,
                name = it.name,
                userScope = it.userScope,
            )
        }
        ?: emptyList()

/**
 * Deletes a dashboard. The built-in one cannot be deleted.
 */
fun Ontrack.deleteDashboard(uuid: String) {
    graphqlConnector.mutate(
        DeleteDashboardMutation(uuid)
    ) { it?.deleteDashboard?.payloadInterfaceUserErrors?.convert() }
}

data class Dashboard(
    val uuid: String,
    val name: String,
    val userScope: DashboardContextUserScope,
)

/**
 * A dashboard with its content.
 *
 * @property privateWidgetDefinitions The private widget definitions the dashboard uses, sorted by
 * name. They are what stands in the way of sharing it.
 */
data class DashboardDetails(
    val uuid: String,
    val name: String,
    val userScope: DashboardContextUserScope,
    val widgets: List<DashboardWidget>,
    val privateWidgetDefinitions: List<DashboardWidgetDefinition>,
)

/**
 * A widget definition as a dashboard refers to it.
 */
data class DashboardWidgetDefinition(
    val id: String,
    val name: String,
)
