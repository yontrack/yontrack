package net.nemerosa.ontrack.service.dashboards

import io.mockk.every
import io.mockk.mockk
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.dashboards.*
import tools.jackson.databind.node.NullNode
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Tests for the YAML export format of a dashboard.
 *
 * The export must be _ready to use_: a collection of one dashboard, without any UUID,
 * directly acceptable by `applyDashboards`.
 */
class DashboardServiceImplTest {

    private val widgetDefinitionService = mockk<WidgetDefinitionService>()

    private val service = DashboardServiceImpl(
        securityService = mockk(),
        preferencesService = mockk(),
        dashboardStorageService = mockk(),
        widgetDefinitionService = widgetDefinitionService,
    )

    @Test
    fun `dashboard as yaml`() {
        val dashboard = Dashboard(
            uuid = "dashboard-uuid",
            name = "My dashboard",
            userScope = DashboardContextUserScope.SHARED,
            widgets = listOf(
                WidgetInstance(
                    uuid = "widget-uuid-1",
                    key = "home/LastActiveProjects",
                    config = """{"count":10}""".parseAsJson(),
                    layout = WidgetLayout(x = 0, y = 0, w = 6, h = 25),
                ),
                WidgetInstance(
                    uuid = "widget-uuid-2",
                    key = "home/FavouriteProjects",
                    config = NullNode.instance,
                    layout = WidgetLayout(x = 6, y = 0, w = 6, h = 25),
                ),
            ),
        )
        // Note: the "y" key is quoted because it is a boolean in YAML 1.1
        assertEquals(
            """
                - name: "My dashboard"
                  widgets:
                  - key: "home/LastActiveProjects"
                    layout:
                      x: 0
                      "y": 0
                      w: 6
                      h: 25
                    config:
                      count: 10
                  - key: "home/FavouriteProjects"
                    layout:
                      x: 6
                      "y": 0
                      w: 6
                      h: 25
            """.trimIndent(),
            service.dashboardAsYaml(dashboard).trim()
        )
    }

    @Test
    fun `dashboard using a widget definition as yaml`() {
        every { widgetDefinitionService.findDefinition("definition-id") } returns WidgetDefinition(
            id = "definition-id",
            name = "Projects like",
            description = "Projects whose name matches a pattern",
            scope = WidgetDefinitionScope.SHARED,
            state = WidgetDefinitionState.PUBLISHED,
            owner = 1,
            query = "query(\$pattern: String) {\n  projects(pattern: \$pattern) {\n    name\n  }\n}\n",
            variables = listOf(
                WidgetDefinitionVariable(
                    name = "pattern",
                    label = "Pattern",
                    type = WidgetDefinitionVariableType.STRING,
                    required = true,
                ),
            ),
            view = """{"version":1,"blocks":[]}""".parseAsJson(),
        )
        val dashboard = Dashboard(
            uuid = "dashboard-uuid",
            name = "My dashboard",
            userScope = DashboardContextUserScope.SHARED,
            widgets = listOf(
                WidgetInstance(
                    uuid = "widget-uuid-1",
                    key = "home/Configurable",
                    config = """{"definition":"definition-id","variables":{"pattern":"yon"}}""".parseAsJson(),
                    layout = WidgetLayout(x = 0, y = 0, w = 12, h = 20),
                ),
            ),
        )
        // The definition comes first, without anything of this instance, and the widget names it
        assertEquals(
            """
                - name: "My dashboard"
                  widgetDefinitions:
                  - name: "Projects like"
                    description: "Projects whose name matches a pattern"
                    query: |
                      query(${'$'}pattern: String) {
                        projects(pattern: ${'$'}pattern) {
                          name
                        }
                      }
                    variables:
                    - name: "pattern"
                      label: "Pattern"
                      type: "STRING"
                      required: true
                    view:
                      version: 1
                      blocks: []
                  widgets:
                  - key: "home/Configurable"
                    layout:
                      x: 0
                      "y": 0
                      w: 12
                      h: 20
                    config:
                      definition: "Projects like"
                      variables:
                        pattern: "yon"
            """.trimIndent(),
            service.dashboardAsYaml(dashboard).trim()
        )
    }

    @Test
    fun `dashboard without any widget as yaml`() {
        val dashboard = Dashboard(
            uuid = "dashboard-uuid",
            name = "My dashboard",
            userScope = DashboardContextUserScope.SHARED,
            widgets = emptyList(),
        )
        assertEquals(
            """
                - name: "My dashboard"
                  widgets: []
            """.trimIndent(),
            service.dashboardAsYaml(dashboard).trim()
        )
    }

}
