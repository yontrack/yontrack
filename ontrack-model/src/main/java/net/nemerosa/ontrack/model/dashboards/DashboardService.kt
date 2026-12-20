package net.nemerosa.ontrack.model.dashboards

interface DashboardService {

    /**
     * Returns the default dashboard for the current user.
     */
    fun userDashboard(): Dashboard

    /**
     * Returns the list of dashboards which are accessible to the current user.
     */
    fun userDashboards(): List<Dashboard>

    /**
     * Saves a dashboard.
     *
     * A shared dashboard uses only shared widget definitions, and is never made private again.
     *
     * @throws DashboardPrivateWidgetDefinitionsException If a shared dashboard uses private definitions
     * @throws DashboardCannotUnshareException If a shared dashboard is saved as a private one
     */
    fun saveDashboard(input: SaveDashboardInput): Dashboard

    /**
     * Shares a private dashboard of the current user. This cannot be undone.
     *
     * A shared dashboard uses only shared widget definitions: the private definitions the dashboard
     * uses are shared in the same step when [ShareDashboardInput.shareWidgetDefinitions] is set, and
     * sharing is refused otherwise. Either everything is shared, or nothing is.
     *
     * @throws DashboardPrivateWidgetDefinitionsException If the dashboard uses private definitions
     * which are not to be shared
     */
    fun shareDashboard(input: ShareDashboardInput): Dashboard

    /**
     * Deletes a dashboard
     */
    fun deleteDashboard(uuid: String)

    /**
     * Selects a dashboard for the current user
     */
    fun selectDashboard(uuid: String)

    /**
     * Gets the private widget definitions a dashboard uses, sorted by name: the ones which must be
     * shared for the dashboard to be shared. They are the definitions of the current user, since
     * nobody places the private definition of another on a dashboard.
     */
    fun getPrivateWidgetDefinitions(dashboard: Dashboard): List<WidgetDefinition>

    /**
     * Gets the authorizations for a given dashboard
     */
    fun getAuthorizations(dashboard: Dashboard): DashboardAuthorizations

    /**
     * Finds a dashboard by UUID regardless of scope. Returns null if not found.
     */
    fun findDashboardByUuid(uuid: String): Dashboard?

    /**
     * Upserts a SHARED dashboard from a definition. Idempotent: matches by UUID then by name.
     * Generates a deterministic UUID from the name when none is supplied. Never deletes others.
     *
     * The widget definitions the definition embeds are imported first, as shared published ones
     * ([WidgetDefinitionService.importSharedDefinition]). A configurable widget refers to its
     * definition by name: one of the embedded ones, or else a published one the current user sees.
     *
     * @throws DashboardWidgetDefinitionInvalidException If an embedded widget definition has problems
     * @throws DashboardWidgetDefinitionDuplicateException If two embedded widget definitions have the same name
     * @throws DashboardWidgetDefinitionRequiredException If a configurable widget names no definition
     * @throws DashboardWidgetDefinitionNameNotFoundException If a configurable widget names a
     * definition which is neither embedded nor an existing published one the current user sees
     * @throws DashboardPrivateWidgetDefinitionsException If the dashboard uses private definitions
     * of the current user which are not embedded
     */
    fun upsertSharedDashboard(definition: DashboardDefinition): Dashboard

    /**
     * Applies a YAML list of dashboard definitions, creating or updating SHARED dashboards.
     * Requires [DashboardSharing] permission. Never deletes dashboards not in the list.
     *
     * The widget definitions the dashboards embed are created or updated as shared published
     * definitions, found by name (see [upsertSharedDashboard]). All of it or nothing: one refusal
     * leaves every dashboard and every definition as they were.
     */
    fun applyDashboards(yaml: String): List<Dashboard>

    /**
     * Serializes a dashboard to the YAML format accepted by [applyDashboards].
     *
     * The published widget definitions the dashboard uses, and which the current user sees, are
     * embedded, and its configurable widgets refer to them by name. No draft is ever exported.
     */
    fun dashboardAsYaml(dashboard: Dashboard): String

}