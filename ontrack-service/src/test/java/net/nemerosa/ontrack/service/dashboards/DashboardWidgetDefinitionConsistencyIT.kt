package net.nemerosa.ontrack.service.dashboards

import net.nemerosa.ontrack.it.AbstractDSLTestSupport
import net.nemerosa.ontrack.it.AsAdminTest
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.dashboards.*
import net.nemerosa.ontrack.model.dashboards.widgets.ConfigurableWidget
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.model.settings.SecuritySettings
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.access.AccessDeniedException
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * The three rules between the dashboards and the widget definitions they use:
 *
 * 1. a shared dashboard uses only shared definitions
 * 2. a definition in use cannot be deleted
 * 3. unsharing does not exist
 */
@AsAdminTest
class DashboardWidgetDefinitionConsistencyIT : AbstractDSLTestSupport() {

    @Autowired
    private lateinit var dashboardService: DashboardService

    @Autowired
    private lateinit var widgetDefinitionService: WidgetDefinitionService

    private fun content(name: String) = WidgetDefinitionContent(
        name = name,
        description = "Number of projects",
        query = "{ projects { name } }",
        variables = emptyList(),
        view = mapOf("version" to 1, "blocks" to emptyList<Any>()).asJson(),
    )

    private fun user(): Account = doCreateAccount()

    private fun <T> Account.run(code: () -> T): T = asFixedAccount(this, code)

    private fun Account.draft(name: String = uid("wd_")): WidgetDefinition = run {
        widgetDefinitionService.createDraft(content(name))
    }

    private fun Account.published(name: String = uid("wd_")): WidgetDefinition = run {
        widgetDefinitionService.publish(draft(name).id)
    }

    private fun Account.shared(name: String = uid("wd_")): WidgetDefinition = run {
        widgetDefinitionService.share(published(name).id)
    }

    private fun widget(definition: WidgetDefinition) = WidgetInstanceInput(
        uuid = null,
        key = ConfigurableWidget.KEY,
        config = mapOf("definition" to definition.id, "variables" to emptyMap<String, Any>()).asJson(),
        layout = WidgetLayout(x = 0, y = 0, w = 12, h = 20),
    )

    /**
     * Saves a dashboard as the current user.
     */
    private fun save(
        vararg definitions: WidgetDefinition,
        userScope: DashboardContextUserScope = DashboardContextUserScope.PRIVATE,
        uuid: String? = null,
        name: String = uid("dash_"),
    ): Dashboard = dashboardService.saveDashboard(
        SaveDashboardInput(
            uuid = uuid,
            name = name,
            userScope = userScope,
            widgets = definitions.map { widget(it) },
            select = false,
        )
    )

    private fun scopeOf(definition: WidgetDefinition): WidgetDefinitionScope? =
        widgetDefinitionService.findDefinition(definition.id)?.scope

    private fun scopeOf(dashboard: Dashboard): DashboardContextUserScope? =
        dashboardService.findDashboardByUuid(dashboard.uuid)?.userScope

    /**
     * Sharing is granted to all by default.
     */
    private fun withoutSharingForAll(code: () -> Unit) {
        withSettings<SecuritySettings> {
            asAdmin {
                settingsManagerService.saveSettings(SecuritySettings(grantDashboardSharingToAll = false))
            }
            code()
        }
    }

    // Rule 1 - a shared dashboard uses only shared definitions

    @Test
    fun `A shared dashboard is saved with shared definitions`() {
        val user = user()
        val definition = user.shared()
        user.run {
            val dashboard = save(definition, userScope = DashboardContextUserScope.SHARED)
            assertEquals(DashboardContextUserScope.SHARED, scopeOf(dashboard))
        }
    }

    @Test
    fun `A shared dashboard is not saved with private definitions, which are named`() {
        val user = user()
        val shared = user.shared()
        val beta = user.published("beta ${uid("wd_")}")
        val alpha = user.published("alpha ${uid("wd_")}")
        user.run {
            val name = uid("dash_")
            val error = assertFailsWith<DashboardPrivateWidgetDefinitionsException> {
                save(beta, shared, alpha, beta, userScope = DashboardContextUserScope.SHARED, name = name)
            }
            assertEquals(
                "A shared dashboard uses only shared widget definitions. " +
                        "These ones are private: ${alpha.name}, ${beta.name}.",
                error.message
            )
            assertNull(dashboardService.userDashboards().find { it.name == name }, "Nothing was saved")
        }
    }

    @Test
    fun `An existing shared dashboard is not saved with a private definition`() {
        val user = user()
        val shared = user.shared()
        val private = user.published()
        user.run {
            val dashboard = save(shared, userScope = DashboardContextUserScope.SHARED)
            assertFailsWith<DashboardPrivateWidgetDefinitionsException> {
                save(
                    shared, private,
                    userScope = DashboardContextUserScope.SHARED,
                    uuid = dashboard.uuid,
                    name = dashboard.name,
                )
            }
            assertEquals(
                listOf(shared.id),
                dashboardService.findDashboardByUuid(dashboard.uuid)?.widgetDefinitionIds
            )
        }
    }

    @Test
    fun `A private dashboard using only shared definitions is shared as it is`() {
        val user = user()
        val definition = user.shared()
        user.run {
            val dashboard = save(definition)
            assertEquals(emptyList(), dashboardService.getPrivateWidgetDefinitions(dashboard))
            val shared = dashboardService.shareDashboard(ShareDashboardInput(uuid = dashboard.uuid))
            assertEquals(DashboardContextUserScope.SHARED, shared.userScope)
            assertEquals(DashboardContextUserScope.SHARED, scopeOf(dashboard))
        }
    }

    @Test
    fun `A private dashboard tells which private definitions it uses`() {
        val user = user()
        val shared = user.shared()
        val beta = user.published("beta ${uid("wd_")}")
        val alpha = user.published("alpha ${uid("wd_")}")
        user.run {
            val dashboard = save(beta, shared, alpha)
            assertEquals(
                listOf(alpha.id, beta.id),
                dashboardService.getPrivateWidgetDefinitions(dashboard).map { it.id }
            )
        }
    }

    @Test
    fun `A private dashboard using private definitions is not shared alone`() {
        val user = user()
        val definition = user.published()
        user.run {
            val dashboard = save(definition)
            val error = assertFailsWith<DashboardPrivateWidgetDefinitionsException> {
                dashboardService.shareDashboard(ShareDashboardInput(uuid = dashboard.uuid))
            }
            assertEquals(
                "A shared dashboard uses only shared widget definitions. " +
                        "These ones are private: ${definition.name}.",
                error.message
            )
            assertEquals(DashboardContextUserScope.PRIVATE, scopeOf(dashboard))
            assertEquals(WidgetDefinitionScope.PRIVATE, scopeOf(definition))
        }
    }

    @Test
    fun `A private dashboard is shared with its private definitions in one step`() {
        val user = user()
        val shared = user.shared()
        val private = user.published()
        val other = user.published()
        val uuid = user.run {
            val dashboard = save(shared, private)
            val result = dashboardService.shareDashboard(
                ShareDashboardInput(uuid = dashboard.uuid, shareWidgetDefinitions = true)
            )
            assertEquals(DashboardContextUserScope.SHARED, result.userScope)
            assertEquals(DashboardContextUserScope.SHARED, scopeOf(dashboard))
            assertEquals(WidgetDefinitionScope.SHARED, scopeOf(private))
            assertEquals(WidgetDefinitionScope.SHARED, scopeOf(shared))
            assertEquals(WidgetDefinitionScope.PRIVATE, scopeOf(other), "Only the definitions in use are shared")
            assertEquals(emptyList(), dashboardService.getPrivateWidgetDefinitions(result))
            dashboard.uuid
        }
        // Everybody now sees the dashboard and its definitions
        user().run {
            assertNotNull(dashboardService.userDashboards().find { it.uuid == uuid })
            assertNotNull(widgetDefinitionService.findDefinition(private.id))
        }
    }

    /**
     * Not transactional, so that the sharing is rolled back for real.
     */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    fun `Nothing is shared when one of the definitions cannot be shared`() {
        val name = uid("wd_")
        // A shared definition has the same name as the second private one of the user
        val user = user()
        val first = user.published("a first ${uid("wd_")}")
        val second = user.published(name)
        user().shared(name)
        user.run {
            val dashboard = save(first, second)
            assertFailsWith<WidgetDefinitionNameAlreadyExistsException> {
                dashboardService.shareDashboard(
                    ShareDashboardInput(uuid = dashboard.uuid, shareWidgetDefinitions = true)
                )
            }
            assertEquals(DashboardContextUserScope.PRIVATE, scopeOf(dashboard))
            assertEquals(WidgetDefinitionScope.PRIVATE, scopeOf(first))
            assertEquals(WidgetDefinitionScope.PRIVATE, scopeOf(second))
        }
    }

    @Test
    fun `Sharing a dashboard with its definitions needs the dashboard sharing`() {
        val user = user()
        val definition = user.published()
        withoutSharingForAll {
            user.run {
                val dashboard = save(definition)
                assertFailsWith<AccessDeniedException> {
                    dashboardService.shareDashboard(
                        ShareDashboardInput(uuid = dashboard.uuid, shareWidgetDefinitions = true)
                    )
                }
                assertEquals(DashboardContextUserScope.PRIVATE, scopeOf(dashboard))
                assertEquals(WidgetDefinitionScope.PRIVATE, scopeOf(definition))
            }
        }
    }

    @Test
    fun `Applying dashboards as YAML refuses the private definitions the user can see`() {
        val user = user()
        val definition = user.published()
        user.run {
            val name = uid("dash_")
            assertFailsWith<DashboardPrivateWidgetDefinitionsException> {
                dashboardService.applyDashboards(
                    """
                        - name: $name
                          widgets:
                            - key: home/Configurable
                              layout: {x: 0, y: 0, w: 12, h: 20}
                              config:
                                definition: "${definition.name}"
                                variables: {}
                    """.trimIndent()
                )
            }
            assertNull(dashboardService.userDashboards().find { it.name == name })
        }
    }

    // Rule 2 - a definition in use cannot be deleted

    @Test
    fun `A definition used by one dashboard is not deleted`() {
        val user = user()
        val definition = user.published()
        user.run {
            save(definition, definition)
            val error = assertFailsWith<WidgetDefinitionInUseException> {
                widgetDefinitionService.delete(definition.id)
            }
            assertEquals(
                "The widget definition \"${definition.name}\" cannot be deleted: it is used by 1 dashboard.",
                error.message
            )
            assertNotNull(widgetDefinitionService.findDefinition(definition.id))
        }
    }

    @Test
    fun `The refusal counts the private dashboards of the other users, and names none`() {
        val owner = user()
        val definition = owner.shared()
        // Two users have it on their private dashboards, the owner on a shared one
        val names = listOf(user(), user()).map { other ->
            other.run { save(definition).name }
        } + owner.run {
            save(definition, userScope = DashboardContextUserScope.SHARED).name
        }
        owner.run {
            // The owner sees one of the three dashboards only
            assertEquals(1, dashboardService.userDashboards().count { definition.id in it.widgetDefinitionIds })
            val error = assertFailsWith<WidgetDefinitionInUseException> {
                widgetDefinitionService.delete(definition.id)
            }
            assertEquals(
                "The widget definition \"${definition.name}\" cannot be deleted: it is used by 3 dashboards.",
                error.message
            )
            names.forEach { name ->
                assertEquals(false, error.message!!.contains(name), "No dashboard is named")
            }
            assertNotNull(widgetDefinitionService.findDefinition(definition.id))
        }
    }

    @Test
    fun `Whoever manages all dashboards does not delete a definition in use either`() {
        val definition = user().shared()
        user().run { save(definition) }
        asAccountWithGlobalRole(Roles.GLOBAL_ADMINISTRATOR) {
            assertFailsWith<WidgetDefinitionInUseException> {
                widgetDefinitionService.delete(definition.id)
            }
        }
    }

    @Test
    fun `Who cannot delete a definition is not told whether it is in use`() {
        val definition = user().shared()
        user().run {
            save(definition)
            assertFailsWith<AccessDeniedException> {
                widgetDefinitionService.delete(definition.id)
            }
        }
    }

    @Test
    fun `A definition is deleted once no dashboard uses it any longer`() {
        val user = user()
        val definition = user.published()
        user.run {
            val first = save(definition)
            val second = save(definition)
            // Removing the widget from one, deleting the other
            dashboardService.saveDashboard(
                SaveDashboardInput(
                    uuid = first.uuid,
                    name = first.name,
                    userScope = DashboardContextUserScope.PRIVATE,
                    widgets = emptyList(),
                    select = false,
                )
            )
            assertFailsWith<WidgetDefinitionInUseException> {
                widgetDefinitionService.delete(definition.id)
            }
            dashboardService.deleteDashboard(second.uuid)
            widgetDefinitionService.delete(definition.id)
            assertNull(widgetDefinitionService.findDefinition(definition.id))
        }
    }

    @Test
    fun `The draft opened on a definition in use is deleted`() {
        val user = user()
        val definition = user.published()
        user.run {
            save(definition)
            val draft = widgetDefinitionService.openDraft(definition.id)
            widgetDefinitionService.delete(draft.id)
            assertNull(widgetDefinitionService.findDefinition(draft.id))
            assertNotNull(widgetDefinitionService.findDefinition(definition.id))
        }
    }

    // Rule 3 - unsharing does not exist

    @Test
    fun `A shared dashboard is not saved as a private one`() {
        val user = user()
        user.run {
            val dashboard = save(userScope = DashboardContextUserScope.SHARED)
            val error = assertFailsWith<DashboardCannotUnshareException> {
                save(userScope = DashboardContextUserScope.PRIVATE, uuid = dashboard.uuid, name = dashboard.name)
            }
            assertEquals("A shared dashboard cannot be made private again.", error.message)
            assertEquals(DashboardContextUserScope.SHARED, scopeOf(dashboard))
        }
    }

    @Test
    fun `A shared definition stays shared when it is published again`() {
        val user = user()
        val definition = user.shared()
        user.run {
            val draft = widgetDefinitionService.openDraft(definition.id)
            assertEquals(WidgetDefinitionScope.PRIVATE, draft.scope)
            val published = widgetDefinitionService.publish(draft.id)
            assertEquals(definition.id, published.id)
            assertEquals(WidgetDefinitionScope.SHARED, published.scope)
            assertFailsWith<WidgetDefinitionAlreadySharedException> {
                widgetDefinitionService.share(definition.id)
            }
            assertEquals(WidgetDefinitionScope.SHARED, scopeOf(definition))
        }
    }

}
