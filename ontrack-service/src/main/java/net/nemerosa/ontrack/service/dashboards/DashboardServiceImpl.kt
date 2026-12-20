package net.nemerosa.ontrack.service.dashboards

import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.NullNode
import tools.jackson.databind.node.ObjectNode
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.model.dashboards.*
import net.nemerosa.ontrack.model.dashboards.widgets.ConfigurableWidget
import net.nemerosa.ontrack.model.dashboards.widgets.ConfigurableWidgetConfig
import net.nemerosa.ontrack.model.preferences.PreferencesService
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.security.isGlobalFunctionGranted
import net.nemerosa.ontrack.yaml.Yaml
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.*

@Service
class DashboardServiceImpl(
    private val securityService: SecurityService,
    private val preferencesService: PreferencesService,
    private val dashboardStorageService: DashboardStorageService,
    private val widgetDefinitionService: WidgetDefinitionService,
) : DashboardService {

    override fun userDashboard(): Dashboard {
        val account = securityService.currentUser?.account
            ?: return DefaultDashboards.defaultDashboard
        val selectedUuid = preferencesService.getPreferences(account).dashboardUuid
            ?: return DefaultDashboards.defaultDashboard
        return dashboardStorageService.findDashboardByUuid(selectedUuid)
            ?: return DefaultDashboards.defaultDashboard
    }

    override fun userDashboards(): List<Dashboard> {
        val list = mutableListOf<Dashboard>()
        // Built-in dashboards
        list.addAll(DefaultDashboards.defaultDashboards)
        // Private dashboards
        securityService.currentUser?.account?.let {
            list.addAll(dashboardStorageService.findDashboardsByUser(it.id))
        }
        // Shared dashboards
        list.addAll(dashboardStorageService.findSharedDashboards())
        // Storing by name
        list.sortBy { it.name }
        // OK
        return list
    }

    @Transactional
    override fun shareDashboard(input: ShareDashboardInput): Dashboard {
        // Checking the rights
        securityService.checkGlobalFunction(DashboardSharing::class.java)
        val userId = securityService.currentUser?.account?.id!!
        // Gets the existing dashboard
        val existing = dashboardStorageService.findDashboardsByUser(userId)
            .find { it.uuid == input.uuid }
            ?: throw DashboardUuidNotFoundException(input.uuid)
        // Checks the scope is private
        check(existing.userScope == DashboardContextUserScope.PRIVATE) {
            "Expected private dashboard."
        }
        // A shared dashboard uses only shared definitions
        val privateDefinitions = getPrivateWidgetDefinitions(existing)
        if (privateDefinitions.isNotEmpty()) {
            if (input.shareWidgetDefinitions) {
                privateDefinitions.forEach { widgetDefinitionService.share(it.id) }
            } else {
                throw DashboardPrivateWidgetDefinitionsException(privateDefinitions.map { it.name })
            }
        }
        // Updating
        return dashboardStorageService.saveDashboard(existing.share())
    }

    override fun getPrivateWidgetDefinitions(dashboard: Dashboard): List<WidgetDefinition> =
        if (dashboard.userScope == DashboardContextUserScope.PRIVATE) {
            privateWidgetDefinitions(dashboard.widgetDefinitionIds)
        } else {
            // A shared dashboard uses only shared definitions, and a built-in one uses none
            emptyList()
        }

    /**
     * Among some widget definitions, the private ones. What the current user cannot see is left
     * out: a private definition is seen by its owner only.
     */
    private fun privateWidgetDefinitions(ids: Collection<String>): List<WidgetDefinition> =
        ids.distinct()
            .mapNotNull { widgetDefinitionService.findDefinition(it) }
            .filter { it.scope == WidgetDefinitionScope.PRIVATE }
            .sortedWith(compareBy({ it.name }, { it.id }))

    /**
     * A shared dashboard uses only shared widget definitions.
     */
    private fun checkSharedWidgetDefinitions(ids: Collection<String>) {
        val privateDefinitions = privateWidgetDefinitions(ids)
        if (privateDefinitions.isNotEmpty()) {
            throw DashboardPrivateWidgetDefinitionsException(privateDefinitions.map { it.name })
        }
    }

    override fun saveDashboard(input: SaveDashboardInput): Dashboard {
        // No built-in
        if (input.userScope == DashboardContextUserScope.BUILT_IN) {
            throw DashboardCannotSaveBuiltInException()
        }
        // Checks rights to edit
        securityService.checkGlobalFunction(DashboardEdition::class.java)
        // Checks rights to share
        if (input.userScope != DashboardContextUserScope.PRIVATE) {
            securityService.checkGlobalFunction(DashboardSharing::class.java)
        }
        // Checks name unicity among accessible dashboards
        val existingDashboards = userDashboards()
        val existingDashboard = existingDashboards.find { it.name == input.name }
        if (existingDashboard != null && (input.uuid.isNullOrBlank() || input.uuid != existingDashboard.uuid)) {
            throw DashboardNameAlreadyExistsException(input.name)
        }
        // Unsharing does not exist
        val stored = input.uuid?.takeIf { it.isNotBlank() }?.let { dashboardStorageService.findDashboardByUuid(it) }
        if (stored?.userScope == DashboardContextUserScope.SHARED && input.userScope == DashboardContextUserScope.PRIVATE) {
            throw DashboardCannotUnshareException()
        }
        // Checks the widget definitions of the configurable widgets
        input.widgets.forEach { checkWidgetDefinition(it) }
        // A shared dashboard uses only shared definitions
        if (input.userScope == DashboardContextUserScope.SHARED) {
            checkSharedWidgetDefinitions(
                input.widgets
                    .filter { it.key == ConfigurableWidget.KEY }
                    .mapNotNull { ConfigurableWidgetConfig.definitionIdOf(it.config) }
            )
        }
        // Fills the IDs
        val dashboard = Dashboard(
            uuid = input.uuid?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
            name = input.name,
            userScope = input.userScope,
            widgets = input.widgets.map {
                WidgetInstance(
                    uuid = it.uuid
                        ?.takeIf { it.isNotBlank() }
                        ?.takeIf { !input.uuid.isNullOrBlank() }
                        ?: UUID.randomUUID().toString(),
                    key = it.key,
                    config = it.config,
                    layout = it.layout,
                )
            }
        )
        // Saves the dashboard
        dashboardStorageService.saveDashboard(dashboard)
        // Selection for the user
        if (input.select) {
            val account = securityService.currentUser?.account
            if (account != null) {
                preferencesService.savePreferences(account) {
                    it.dashboardUuid = dashboard.uuid
                }
            }
        }
        // OK
        return dashboard
    }

    /**
     * A configurable widget displays a published widget definition the current user can see. The
     * configuration of the other widgets is not checked.
     */
    private fun checkWidgetDefinition(widget: WidgetInstanceInput) {
        if (widget.key == ConfigurableWidget.KEY) {
            val id = ConfigurableWidgetConfig.definitionIdOf(widget.config)
                ?: throw DashboardWidgetDefinitionRequiredException()
            widgetDefinitionService.findDefinition(id)
                ?.takeIf { it.state == WidgetDefinitionState.PUBLISHED }
                ?: throw DashboardWidgetDefinitionNotAvailableException(id)
        }
    }

    /**
     * Deletion of an existing dashboard.
     *
     * A built-in dashboard can never be deleted.
     *
     * A shared dashboard can be deleted if:
     *
     * * the user is granted the [DashboardGlobal] function
     * * or the user owns this dashboard
     *
     * A private dashboard can be deleted if:
     *
     * * the user owns this dashboard
     */
    override fun deleteDashboard(uuid: String) {
        val existing = dashboardStorageService.findDashboardByUuid(uuid)
            ?: throw DashboardUuidNotFoundException(uuid)

        val account = securityService.currentUser?.account
        val ownsDashboard = account != null && dashboardStorageService.ownDashboard(uuid, account.id)

        val okToDelete: Boolean = when (existing.userScope) {
            DashboardContextUserScope.BUILT_IN -> throw DashboardCannotDeleteBuiltInException()
            DashboardContextUserScope.SHARED -> ownsDashboard || securityService.isGlobalFunctionGranted<DashboardGlobal>()
            DashboardContextUserScope.PRIVATE -> ownsDashboard
        }

        if (okToDelete) {

            if (account != null) {
                val prefs = preferencesService.getPreferences(account)
                if (prefs.dashboardUuid == uuid) {
                    prefs.dashboardUuid = null
                    preferencesService.setPreferences(account, prefs)
                }
            }

            dashboardStorageService.deleteDashboard(uuid)
        }
    }

    override fun selectDashboard(uuid: String) {
        val accessible = userDashboards().find { it.uuid == uuid }
            ?: throw DashboardUuidNotFoundException(uuid)
        val account = securityService.currentUser?.account
        if (account != null) {
            preferencesService.savePreferences(account) {
                it.dashboardUuid = accessible.uuid
            }
        }
    }

    override fun findDashboardByUuid(uuid: String): Dashboard? =
        dashboardStorageService.findDashboardByUuid(uuid)

    @Transactional
    override fun upsertSharedDashboard(definition: DashboardDefinition): Dashboard {
        // The embedded widget definitions first: the dashboard is stored with their IDs
        val embedded = definition.widgetDefinitions.orEmpty()
        embedded.groupingBy { it.name }.eachCount().filterValues { it > 1 }.keys.firstOrNull()?.let {
            throw DashboardWidgetDefinitionDuplicateException(it)
        }
        val embeddedIds = embedded.associate {
            it.name to widgetDefinitionService.importSharedDefinition(it.toContent()).id
        }
        val definitionUuid = definition.uuid
        val existing = if (!definitionUuid.isNullOrBlank()) {
            dashboardStorageService.findDashboardByUuid(definitionUuid)
        } else {
            dashboardStorageService.findSharedDashboards().find { it.name == definition.name }
        }
        val resolvedUuid = existing?.uuid
            ?: definition.uuid?.takeIf { it.isNotBlank() }
            ?: UUID.nameUUIDFromBytes("dashboard:${definition.name}".toByteArray(Charsets.UTF_8)).toString()
        val widgets = definition.widgets.mapIndexed { idx, w ->
            WidgetInstance(
                uuid = w.uuid?.takeIf { it.isNotBlank() }
                    ?: UUID.nameUUIDFromBytes("widget:$resolvedUuid:$idx".toByteArray(Charsets.UTF_8)).toString(),
                key = w.key,
                config = if (w.key == ConfigurableWidget.KEY) {
                    withWidgetDefinitionId(w.config ?: NullNode.instance, embeddedIds)
                } else {
                    w.config ?: NullNode.instance
                },
                layout = w.layout,
            )
        }
        val dashboard = Dashboard(
            uuid = resolvedUuid,
            name = definition.name,
            userScope = DashboardContextUserScope.SHARED,
            widgets = widgets,
        )
        // A shared dashboard uses only shared definitions
        checkSharedWidgetDefinitions(dashboard.widgetDefinitionIds)
        dashboardStorageService.saveDashboard(dashboard)
        return dashboard
    }

    /**
     * In the YAML form, a configurable widget refers to its definition by name: its configuration
     * is stored with the ID of the definition of the file having this name, or else of the
     * published one the current user can see.
     */
    private fun withWidgetDefinitionId(config: JsonNode, embeddedIds: Map<String, String>): JsonNode {
        val name = ConfigurableWidgetConfig.definitionIdOf(config)
            ?: throw DashboardWidgetDefinitionRequiredException()
        val id = embeddedIds[name]
            ?: widgetDefinitionService.findPublishedDefinitionByName(name)?.id
            ?: throw DashboardWidgetDefinitionNameNotFoundException(name)
        return (config.deepCopy() as ObjectNode).put(ConfigurableWidgetConfig.DEFINITION, id)
    }

    /**
     * In the YAML form, the configuration of a configurable widget names its definition. A
     * definition which cannot be read is left as it is, and is not exported.
     */
    private fun withWidgetDefinitionName(config: JsonNode, definitions: Map<String, WidgetDefinition>): JsonNode {
        val definition = ConfigurableWidgetConfig.definitionIdOf(config)?.let { definitions[it] }
            ?: return config
        return (config.deepCopy() as ObjectNode).put(ConfigurableWidgetConfig.DEFINITION, definition.name)
    }

    @Transactional
    override fun applyDashboards(yaml: String): List<Dashboard> {
        securityService.checkGlobalFunction(DashboardSharing::class.java)
        val yamlUtil = Yaml()
        val documents = yamlUtil.read(yaml)
        val definitions = documents.flatMap { doc ->
            if (doc.isArray) {
                doc.values().map { it.parse<DashboardDefinition>() }
            } else {
                listOf(doc.parse())
            }
        }
        return definitions.map { upsertSharedDashboard(it) }
    }

    override fun dashboardAsYaml(dashboard: Dashboard): String {
        // No UUID is exported: they are identifiers local to one Yontrack installation and
        // are regenerated deterministically when the YAML is applied back (see [upsertSharedDashboard]).
        // The published definitions the dashboard uses go with it, and are referred to by name: the
        // draft opened on one of them is never exported.
        val definitions = dashboard.widgetDefinitionIds
            .mapNotNull { widgetDefinitionService.findDefinition(it) }
            .filter { it.state == WidgetDefinitionState.PUBLISHED }
            .associateBy { it.id }
        val definition = DashboardDefinition(
            name = dashboard.name,
            widgetDefinitions = definitions.values
                .sortedWith(compareBy({ it.name }, { it.id }))
                .map { DashboardDefinitionWidgetDefinition.of(it) }
                .takeIf { it.isNotEmpty() },
            widgets = dashboard.widgets.map { w ->
                DashboardDefinitionWidget(
                    key = w.key,
                    layout = w.layout,
                    config = if (w.key == ConfigurableWidget.KEY) {
                        withWidgetDefinitionName(w.config, definitions)
                    } else {
                        w.config
                    }.takeIf { !it.isNull },
                )
            },
        )
        val yamlUtil = Yaml()
        // The export is a collection of one dashboard, directly usable by [applyDashboards]
        val json = listOf(listOf(definition).asJson())
        return yamlUtil.write(json)
    }

    override fun getAuthorizations(dashboard: Dashboard): DashboardAuthorizations {
        val account = securityService.currentUser?.account
        return if (account != null) {
            val ownDashboard = dashboardStorageService.ownDashboard(dashboard.uuid, account.id)
            val editing = securityService.isGlobalFunctionGranted<DashboardEdition>()
            val sharing = securityService.isGlobalFunctionGranted<DashboardSharing>()
            val edit = (dashboard.userScope == DashboardContextUserScope.PRIVATE && ownDashboard && editing) ||
                    (dashboard.userScope == DashboardContextUserScope.SHARED && sharing)
            DashboardAuthorizations(
                edit = edit,
                share = dashboard.userScope == DashboardContextUserScope.PRIVATE && sharing,
                delete = edit,
            )
        } else {
            DashboardAuthorizations.NONE
        }
    }
}