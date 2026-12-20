package net.nemerosa.ontrack.service.dashboards

import net.nemerosa.ontrack.it.AbstractDSLTestSupport
import net.nemerosa.ontrack.it.AsAdminTest
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.dashboards.*
import net.nemerosa.ontrack.model.dashboards.widgets.ConfigurableWidget
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.settings.SecuritySettings
import net.nemerosa.ontrack.test.TestUtils.uid
import net.nemerosa.ontrack.yaml.Yaml
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.access.AccessDeniedException
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.JsonNode
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A dashboard moves between instances as one YAML file, the widget definitions it uses included:
 * the export embeds them and refers to them by name, the import creates or updates them as shared
 * published definitions.
 */
@AsAdminTest
class DashboardWidgetDefinitionYamlIT : AbstractDSLTestSupport() {

    @Autowired
    private lateinit var dashboardService: DashboardService

    @Autowired
    private lateinit var widgetDefinitionService: WidgetDefinitionService

    private fun content(
        name: String = uid("wd_"),
        description: String = "Projects of a level",
    ) = WidgetDefinitionContent(
        name = name,
        description = description,
        query = "query(\$project: String!, \$pattern: String) { projects(name: \$project, pattern: \$pattern) { name } }",
        variables = listOf(
            WidgetDefinitionVariable(
                name = "pattern",
                label = "Pattern",
                type = WidgetDefinitionVariableType.STRING,
            ),
            WidgetDefinitionVariable(
                name = "target",
                label = "Project",
                type = WidgetDefinitionVariableType.PROJECT,
                required = true,
                targets = WidgetDefinitionVariableTargets(project = "project"),
            ),
        ),
        view = mapOf("version" to 1, "blocks" to emptyList<Any>()).asJson(),
    )

    private fun user(): Account = doCreateAccount()

    private fun <T> Account.run(code: () -> T): T = asFixedAccount(this, code)

    private fun Account.published(content: WidgetDefinitionContent = content()): WidgetDefinition = run {
        widgetDefinitionService.publish(widgetDefinitionService.createDraft(content).id)
    }

    private fun Account.shared(content: WidgetDefinitionContent = content()): WidgetDefinition = run {
        widgetDefinitionService.share(published(content).id)
    }

    private val variables = mapOf(
        "pattern" to "yon",
        "target" to mapOf("project" to "no-such-project-on-this-instance"),
    )

    /**
     * Saves a dashboard with one built-in widget and one configurable widget per definition, as
     * the current user.
     */
    private fun save(
        vararg definitions: WidgetDefinition,
        userScope: DashboardContextUserScope = DashboardContextUserScope.SHARED,
    ): Dashboard = dashboardService.saveDashboard(
        SaveDashboardInput(
            uuid = null,
            name = uid("dash_"),
            userScope = userScope,
            widgets = listOf(
                WidgetInstanceInput(
                    uuid = null,
                    key = "home/LastActiveProjects",
                    config = mapOf("count" to 10).asJson(),
                    layout = WidgetLayout(x = 0, y = 0, w = 12, h = 20),
                )
            ) + definitions.mapIndexed { index, definition ->
                WidgetInstanceInput(
                    uuid = null,
                    key = ConfigurableWidget.KEY,
                    config = mapOf("definition" to definition.id, "variables" to variables).asJson(),
                    layout = WidgetLayout(x = 0, y = 20 * (index + 1), w = 12, h = 20),
                )
            },
            select = false,
        )
    )

    /**
     * The YAML of a shared dashboard with one configurable widget on a definition it embeds.
     */
    private fun yaml(
        dashboard: String,
        definition: String,
        description: String = "Imported",
        view: String = "{version: 1, blocks: []}",
    ) = """
        - name: "$dashboard"
          widgetDefinitions:
            - name: "$definition"
              description: "$description"
              query: "{ projects { name } }"
              view: $view
          widgets:
            - key: home/Configurable
              layout: {x: 0, y: 0, w: 12, h: 20}
              config:
                definition: "$definition"
                variables: {}
    """.trimIndent()

    private fun sharedDashboard(name: String): Dashboard? =
        dashboardService.userDashboards().find { it.name == name && it.userScope == DashboardContextUserScope.SHARED }

    private fun exported(yaml: String): JsonNode = Yaml().read(yaml).single().values().single()

    @Test
    fun `The export embeds the definitions the dashboard uses, and refers to them by name`() {
        val user = user()
        val beta = user.shared(content(name = "beta ${uid("wd_")}"))
        val alpha = user.shared(content(name = "alpha ${uid("wd_")}"))
        user.run {
            val dashboard = save(beta, alpha, beta)
            val yaml = dashboardService.dashboardAsYaml(dashboard)
            assertFalse(alpha.id in yaml, "No ID of a definition in the export:\n$yaml")
            assertFalse(beta.id in yaml, "No ID of a definition in the export:\n$yaml")

            val exported = exported(yaml)
            // One entry per definition, sorted by name
            val definitions = exported.path("widgetDefinitions")
            assertEquals(listOf(alpha.name, beta.name), definitions.values().map { it.path("name").asString() })
            val definition = definitions[0]
            assertEquals(
                setOf("name", "description", "query", "variables", "view"),
                definition.propertyNames().toSet(),
                "Nothing but the content of the definition:\n$yaml"
            )
            assertEquals(alpha.description, definition.path("description").asString())
            assertEquals(alpha.query, definition.path("query").asString())
            assertEquals(alpha.view, definition.path("view"))
            assertEquals(
                listOf(
                    mapOf("name" to "pattern", "label" to "Pattern", "type" to "STRING", "required" to false),
                    mapOf(
                        "name" to "target",
                        "label" to "Project",
                        "type" to "PROJECT",
                        "required" to true,
                        "targets" to mapOf("project" to "project"),
                    ),
                ).asJson(),
                definition.path("variables"),
            )
            // The widgets refer to the definitions by name, and keep their values
            val widgets = exported.path("widgets")
            assertEquals(
                listOf(null, beta.name, alpha.name, beta.name),
                widgets.values().map { it.path("config").path("definition").asString(null) }
            )
            assertEquals(variables.asJson(), widgets[1].path("config").path("variables"))
        }
    }

    @Test
    fun `A dashboard without any configurable widget is exported without any definition`() {
        user().run {
            val yaml = dashboardService.dashboardAsYaml(save())
            assertFalse("widgetDefinitions" in yaml, "No definition in the export:\n$yaml")
        }
    }

    @Test
    fun `The export of a dashboard is the same after it was deleted with its definition and imported again`() {
        val user = user()
        val original = user.shared()
        user.run {
            val dashboard = save(original)
            val yaml = dashboardService.dashboardAsYaml(dashboard)

            dashboardService.deleteDashboard(dashboard.uuid)
            widgetDefinitionService.delete(original.id)
            assertNull(widgetDefinitionService.findPublishedDefinitionByName(original.name))

            val imported = dashboardService.applyDashboards(yaml).single()

            // The definition is back, shared and published, with the same content
            val definition = assertNotNull(widgetDefinitionService.findPublishedDefinitionByName(original.name))
            assertEquals(WidgetDefinitionState.PUBLISHED, definition.state)
            assertEquals(WidgetDefinitionScope.SHARED, definition.scope)
            assertEquals(original.content, definition.content)
            // The dashboard uses it, with the same values
            assertEquals(dashboard.name, imported.name)
            assertEquals(listOf(definition.id), imported.widgetDefinitionIds)
            assertEquals(
                variables.asJson(),
                imported.widgets.single { it.key == ConfigurableWidget.KEY }.config.path("variables"),
                "The value of an entity is made of names: it does not need the entity to exist"
            )
            // Same result
            assertEquals(yaml, dashboardService.dashboardAsYaml(imported))
        }
    }

    @Test
    fun `An imported definition is given the same ID each time`() {
        user().run {
            val name = uid("wd_")
            val yaml = yaml(dashboard = uid("dash_"), definition = name)
            val first = dashboardService.applyDashboards(yaml).single()
            dashboardService.deleteDashboard(first.uuid)
            widgetDefinitionService.delete(first.widgetDefinitionIds.single())
            val second = dashboardService.applyDashboards(yaml).single()
            assertEquals(first.widgetDefinitionIds, second.widgetDefinitionIds)
        }
    }

    @Test
    fun `Importing updates the shared definition having the same name`() {
        val user = user()
        val existing = user.shared()
        // Whoever can share dashboards imports them: not only the owner of the definition
        user().run {
            val dashboard = dashboardService.applyDashboards(
                yaml(dashboard = uid("dash_"), definition = existing.name, description = "Updated")
            ).single()

            assertEquals(listOf(existing.id), dashboard.widgetDefinitionIds, "The same definition")
            val updated = widgetDefinitionService.getDefinition(existing.id)
            assertEquals("Updated", updated.description)
            assertEquals("{ projects { name } }", updated.query)
            assertEquals(emptyList(), updated.variables)
            assertEquals(existing.owner, updated.owner, "The definition keeps its owner")
            assertEquals(WidgetDefinitionScope.SHARED, updated.scope)
            assertEquals(1, widgetDefinitionService.findDefinitions().count { it.name == existing.name })
        }
    }

    @Test
    fun `Importing shares and updates the private definition of the user having the same name`() {
        val user = user()
        val existing = user.published()
        user.run {
            val dashboard = dashboardService.applyDashboards(
                yaml(dashboard = uid("dash_"), definition = existing.name, description = "Updated")
            ).single()

            assertEquals(listOf(existing.id), dashboard.widgetDefinitionIds, "The same definition")
            val updated = widgetDefinitionService.getDefinition(existing.id)
            assertEquals("Updated", updated.description)
            assertEquals(WidgetDefinitionScope.SHARED, updated.scope)
        }
    }

    @Test
    fun `The draft opened on a definition is neither exported nor touched by an import`() {
        val user = user()
        val definition = user.shared()
        user.run {
            val dashboard = save(definition)
            val draft = widgetDefinitionService.openDraft(definition.id)
            widgetDefinitionService.saveDraft(draft.id, definition.content.copy(description = "Work in progress"))

            val yaml = dashboardService.dashboardAsYaml(dashboard)
            assertFalse("Work in progress" in yaml, "The draft is not exported:\n$yaml")
            assertEquals(1, exported(yaml).path("widgetDefinitions").size())

            dashboardService.applyDashboards(yaml)
            assertEquals("Work in progress", widgetDefinitionService.getDefinition(draft.id).description)
            assertEquals(definition.description, widgetDefinitionService.getDefinition(definition.id).description)
        }
    }

    /**
     * Not transactional, so that the import is rolled back for real.
     */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    fun `An import with an invalid definition is refused with its problems, and nothing is imported`() {
        user().run {
            val dashboard = uid("dash_")
            val valid = uid("wd_")
            val invalid = uid("wd_")
            val error = assertFailsWith<DashboardWidgetDefinitionInvalidException> {
                dashboardService.applyDashboards(
                    """
                        - name: "$dashboard"
                          widgetDefinitions:
                            - name: "$valid"
                              description: "Valid"
                              query: "{ projects { name } }"
                              view: {version: 1, blocks: []}
                            - name: "$invalid"
                              description: "Invalid"
                              query: "{ projects { name } }"
                              view: {version: 1, blocks: [{type: NoSuchBlock, options: {}}]}
                          widgets:
                            - key: home/Configurable
                              layout: {x: 0, y: 0, w: 12, h: 20}
                              config:
                                definition: "$valid"
                                variables: {}
                    """.trimIndent()
                )
            }
            assertEquals(invalid, error.name)
            assertTrue(error.problems.isNotEmpty())
            assertTrue(error.problems.all { it.location.startsWith("/view") }, "Problems: ${error.problems}")
            val message = assertNotNull(error.message)
            assertTrue(
                message.startsWith("The widget definition \"$invalid\" cannot be imported, it has"),
                message
            )
            error.problems.forEach {
                assertTrue("[${it.location}] ${it.message}" in message, "Every problem is listed: $message")
            }
            // Nothing was imported
            assertNull(sharedDashboard(dashboard))
            assertNull(widgetDefinitionService.findPublishedDefinitionByName(valid))
            assertNull(widgetDefinitionService.findPublishedDefinitionByName(invalid))
        }
    }

    @Test
    fun `A widget can use a shared definition which the file does not embed`() {
        val user = user()
        val existing = user.shared()
        user().run {
            val dashboard = dashboardService.applyDashboards(
                """
                    - name: "${uid("dash_")}"
                      widgets:
                        - key: home/Configurable
                          layout: {x: 0, y: 0, w: 12, h: 20}
                          config:
                            definition: "${existing.name}"
                            variables: {}
                """.trimIndent()
            ).single()
            assertEquals(listOf(existing.id), dashboard.widgetDefinitionIds)
            assertEquals(existing.content, widgetDefinitionService.getDefinition(existing.id).content)
        }
    }

    @Test
    fun `An import is refused when a widget uses a definition which does not exist`() {
        val user = user()
        val existing = user.shared()
        user().run {
            val dashboard = uid("dash_")
            // A definition is referred to by its name, never by its ID
            listOf(uid("no_such_wd_"), existing.id).forEach { definition ->
                val error = assertFailsWith<DashboardWidgetDefinitionNameNotFoundException> {
                    dashboardService.applyDashboards(
                        """
                            - name: "$dashboard"
                              widgets:
                                - key: home/Configurable
                                  layout: {x: 0, y: 0, w: 12, h: 20}
                                  config:
                                    definition: "$definition"
                                    variables: {}
                        """.trimIndent()
                    )
                }
                assertEquals(
                    "The widget definition \"$definition\" is neither in the file nor an existing published " +
                            "definition which can be seen.",
                    error.message
                )
            }
            assertNull(sharedDashboard(dashboard))
        }
    }

    @Test
    fun `An import is refused when a configurable widget names no definition`() {
        user().run {
            assertFailsWith<DashboardWidgetDefinitionRequiredException> {
                dashboardService.applyDashboards(
                    """
                        - name: "${uid("dash_")}"
                          widgets:
                            - key: home/Configurable
                              layout: {x: 0, y: 0, w: 12, h: 20}
                              config:
                                variables: {}
                    """.trimIndent()
                )
            }
        }
    }

    @Test
    fun `An import is refused when the file has two definitions with the same name for one dashboard`() {
        user().run {
            val name = uid("wd_")
            val error = assertFailsWith<DashboardWidgetDefinitionDuplicateException> {
                dashboardService.applyDashboards(
                    """
                        - name: "${uid("dash_")}"
                          widgetDefinitions:
                            - name: "$name"
                              query: "{ projects { name } }"
                              view: {version: 1, blocks: []}
                            - name: "$name"
                              query: "{ projects { id } }"
                              view: {version: 1, blocks: []}
                          widgets: []
                    """.trimIndent()
                )
            }
            assertEquals("The widget definition \"$name\" is declared several times for the same dashboard.", error.message)
        }
    }

    @Test
    fun `The private definitions of a private dashboard are exported, and shared by the import`() {
        val user = user()
        val definition = user.published()
        user.run {
            val dashboard = save(definition, userScope = DashboardContextUserScope.PRIVATE)
            val yaml = dashboardService.dashboardAsYaml(dashboard)
            assertEquals(
                listOf(definition.name),
                exported(yaml).path("widgetDefinitions").values().map { it.path("name").asString() }
            )

            val imported = dashboardService.applyDashboards(yaml).single()

            assertNotEquals(dashboard.uuid, imported.uuid, "The private dashboard is left as it is")
            assertEquals(DashboardContextUserScope.SHARED, imported.userScope)
            assertEquals(listOf(definition.id), imported.widgetDefinitionIds)
            assertEquals(WidgetDefinitionScope.SHARED, widgetDefinitionService.getDefinition(definition.id).scope)
        }
    }

    @Test
    fun `Importing definitions needs the dashboard sharing`() {
        val user = user()
        // Sharing is granted to all by default
        withSettings<SecuritySettings> {
            asAdmin {
                settingsManagerService.saveSettings(SecuritySettings(grantDashboardSharingToAll = false))
            }
            user.run {
                val definition = uid("wd_")
                assertFailsWith<AccessDeniedException> {
                    dashboardService.applyDashboards(yaml(dashboard = uid("dash_"), definition = definition))
                }
                assertNull(widgetDefinitionService.findPublishedDefinitionByName(definition))
            }
        }
    }

}
