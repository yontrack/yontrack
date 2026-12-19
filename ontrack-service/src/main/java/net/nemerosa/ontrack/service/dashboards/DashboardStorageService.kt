package net.nemerosa.ontrack.service.dashboards

import net.nemerosa.ontrack.model.dashboards.Dashboard
import net.nemerosa.ontrack.model.structure.ID

interface DashboardStorageService {

    fun findDashboardByUuid(uuid: String): Dashboard?

    fun findDashboardsByUser(id: ID): List<Dashboard>

    fun findSharedDashboards(): List<Dashboard>

    /**
     * Counts the dashboards having a widget definition in one of their configurable widgets,
     * whatever their scope and whoever they belong to.
     *
     * @param id ID of the widget definition
     */
    fun countDashboardsUsingWidgetDefinition(id: String): Int

    fun saveDashboard(dashboard: Dashboard): Dashboard

    fun deleteDashboard(uuid: String)

    fun ownDashboard(uuid: String, userId: ID): Boolean

    /**
     * Migrating all existing dashboards
     */
    fun migrateDashboards(migration: (Dashboard) -> Dashboard)

}