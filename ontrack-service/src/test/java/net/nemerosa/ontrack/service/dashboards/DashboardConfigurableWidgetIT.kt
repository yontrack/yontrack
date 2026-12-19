package net.nemerosa.ontrack.service.dashboards

import net.nemerosa.ontrack.it.AbstractDSLTestSupport
import net.nemerosa.ontrack.it.AsAdminTest
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.dashboards.*
import net.nemerosa.ontrack.model.dashboards.widgets.ConfigurableWidget
import net.nemerosa.ontrack.model.dashboards.widgets.WidgetService
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.JsonNode
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Saving a dashboard checks that each configurable widget references a published widget definition
 * the user can see.
 */
@AsAdminTest
class DashboardConfigurableWidgetIT : AbstractDSLTestSupport() {

    @Autowired
    private lateinit var dashboardService: DashboardService

    @Autowired
    private lateinit var widgetDefinitionService: WidgetDefinitionService

    @Autowired
    private lateinit var widgetService: WidgetService

    private fun content() = WidgetDefinitionContent(
        name = uid("wd_"),
        description = "Number of projects",
        query = "query(\$pattern: String) { projects(pattern: \$pattern) { name } }",
        variables = listOf(
            WidgetDefinitionVariable(
                name = "pattern",
                label = "Pattern",
                type = WidgetDefinitionVariableType.STRING,
            ),
        ),
        view = mapOf("version" to 1, "blocks" to emptyList<Any>()).asJson(),
    )

    private fun user(): Account = doCreateAccount()

    private fun <T> Account.run(code: () -> T): T = asFixedAccount(this, code)

    private fun Account.draft(): WidgetDefinition = run {
        widgetDefinitionService.createDraft(content())
    }

    private fun Account.published(): WidgetDefinition = run {
        widgetDefinitionService.publish(draft().id)
    }

    private fun Account.shared(): WidgetDefinition = run {
        widgetDefinitionService.share(published().id)
    }

    private fun config(definition: String?): JsonNode =
        mapOf(
            "definition" to definition,
            "variables" to mapOf("pattern" to "yon"),
        ).asJson()

    private fun save(
        config: JsonNode,
        key: String = ConfigurableWidget.KEY,
    ): Dashboard = dashboardService.saveDashboard(
        SaveDashboardInput(
            uuid = null,
            name = uid("dash_"),
            userScope = DashboardContextUserScope.PRIVATE,
            widgets = listOf(
                WidgetInstanceInput(
                    uuid = null,
                    key = key,
                    config = config,
                    layout = WidgetLayout(x = 0, y = 0, w = 12, h = 20),
                )
            ),
            select = false,
        )
    )

    @Test
    fun `The configurable widget is one of the widgets`() {
        val widget = widgetService.findAll().single { it.key == "home/Configurable" }
        assertEquals(
            mapOf("definition" to "", "variables" to emptyMap<String, Any>()).asJson(),
            widget.defaultConfig.asJson()
        )
    }

    @Test
    fun `A dashboard is saved with a configurable widget on one's own published definition`() {
        val user = user()
        val definition = user.published()
        user.run {
            val dashboard = save(config(definition.id))
            val widget = dashboard.widgets.single()
            assertEquals(config(definition.id), widget.config)
            assertEquals(definition.id, widget.widgetDefinitionId)
        }
    }

    @Test
    fun `A dashboard is saved with a configurable widget on a definition shared by somebody else`() {
        val definition = user().shared()
        user().run {
            val dashboard = save(config(definition.id))
            assertEquals(listOf(definition.id), dashboard.widgetDefinitionIds)
        }
    }

    @Test
    fun `A dashboard is not saved with a configurable widget on a draft`() {
        val user = user()
        val draft = user.draft()
        user.run {
            val error = assertFailsWith<DashboardWidgetDefinitionNotAvailableException> {
                save(config(draft.id))
            }
            assertEquals(
                "The widget definition ${draft.id} does not exist, is not published or cannot be seen.",
                error.message
            )
        }
    }

    @Test
    fun `A dashboard is not saved with a configurable widget on the private definition of somebody else`() {
        val definition = user().published()
        user().run {
            assertFailsWith<DashboardWidgetDefinitionNotAvailableException> {
                save(config(definition.id))
            }
        }
    }

    @Test
    fun `A dashboard is not saved with a configurable widget on a definition which does not exist`() {
        user().run {
            assertFailsWith<DashboardWidgetDefinitionNotAvailableException> {
                save(config(uid("unknown_")))
            }
        }
    }

    @Test
    fun `A dashboard is not saved with a configurable widget without any definition`() {
        user().run {
            assertFailsWith<DashboardWidgetDefinitionRequiredException> {
                save(config(null))
            }
            assertFailsWith<DashboardWidgetDefinitionRequiredException> {
                save(config(""))
            }
            assertFailsWith<DashboardWidgetDefinitionRequiredException> {
                save(mapOf("definition" to 12).asJson())
            }
        }
    }

    @Test
    fun `The other widgets are saved as they are`() {
        user().run {
            val dashboard = save(config = mapOf("definition" to "none").asJson(), key = "home/LastActiveProjects")
            val widget = dashboard.widgets.single()
            assertNull(widget.widgetDefinitionId)
            assertNotNull(dashboardService.findDashboardByUuid(dashboard.uuid))
        }
    }

}
