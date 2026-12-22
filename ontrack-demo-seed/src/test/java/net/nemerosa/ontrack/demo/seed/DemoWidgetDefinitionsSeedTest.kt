package net.nemerosa.ontrack.demo.seed

import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.yaml.Yaml
import tools.jackson.databind.JsonNode
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The widget definitions of the demo (#2241): three shared definitions, each showing other blocks,
 * placed on a dashboard of their own with variables naming what the dataset seeds - and a reset
 * which takes them away after the dashboards using them.
 */
class DemoWidgetDefinitionsSeedTest {

    private val clock: Clock = Clock.fixed(Instant.parse("2026-01-15T10:00:00Z"), ZoneOffset.UTC)

    private val dataset = DemoContent.dataset(emptyList())

    private val dashboard = dataset.dashboards.single { it.uuid == DemoContent.CONFIGURABLE_DASHBOARD_UUID }

    private fun seed(target: DemoTarget) = DemoSeed(target, clock, log = {})

    private fun definition(name: String) = dashboard.widgetDefinitions.single { it.name == name }

    /** The types of every block of a view, the ones held by a table or a list included. */
    private fun JsonNode.blockTypes(): Set<String> {
        val types = mutableSetOf<String>()
        fun walk(node: JsonNode) {
            if (node.isObject) {
                if (node.path("type").isString && (node.has("options") || node.has("repeat"))) {
                    types += node.path("type").asString()
                }
                node.values().forEach { walk(it) }
            } else if (node.isArray) {
                node.values().forEach { walk(it) }
            }
        }
        walk(path("blocks"))
        return types
    }

    @Test
    fun `the demo has a dashboard of configurable widgets, one per definition`() {
        assertEquals("Configurable widgets", dashboard.name)
        assertEquals(
            setOf(
                DemoContent.PROMOTED_BUILDS_DEFINITION,
                DemoContent.OPEN_FINDINGS_DEFINITION,
                DemoContent.BRANCH_BUILDS_DEFINITION,
                DemoContent.VALIDATION_TREND_DEFINITION,
            ),
            dashboard.widgetDefinitions.map { it.name }.toSet(),
        )
        assertTrue(dashboard.widgets.all { it.key == CONFIGURABLE_WIDGET_KEY }, "Only configurable widgets")
        assertEquals(
            dashboard.widgetDefinitions.map { it.name }.toSet(),
            dashboard.widgets.map { it.config.path("definition").asString() }.toSet(),
            "Every definition is placed, and by its name",
        )
    }

    @Test
    fun `only the definition made of a table gives up the padding of its view`() {
        // The table goes edge to edge, as a built-in table widget does (#2260)
        val promoted = definition(DemoContent.PROMOTED_BUILDS_DEFINITION).view
        assertTrue(promoted.path("padding").isBoolean, "The padding is set")
        assertFalse(promoted.path("padding").asBoolean())
        // Padded by default
        assertFalse(definition(DemoContent.OPEN_FINDINGS_DEFINITION).view.has("padding"))
        assertFalse(definition(DemoContent.BRANCH_BUILDS_DEFINITION).view.has("padding"))
    }

    @Test
    fun `each definition shows other blocks`() {
        val promoted = definition(DemoContent.PROMOTED_BUILDS_DEFINITION).view.blockTypes()
        assertEquals(setOf("Table", "EntityLink", "Text", "PromotionBadge"), promoted)

        val findings = definition(DemoContent.OPEN_FINDINGS_DEFINITION).view.blockTypes()
        assertEquals(setOf("Stat", "ChartBar"), findings)

        val builds = definition(DemoContent.BRANCH_BUILDS_DEFINITION).view.blockTypes()
        assertEquals(setOf("Stat", "Text"), builds)

        val trend = definition(DemoContent.VALIDATION_TREND_DEFINITION).view.blockTypes()
        assertEquals(setOf("Stat", "ChartBar", "Table", "EntityLink", "Text"), trend)
    }

    @Test
    fun `the validation trend post-processes its result in its view`() {
        // #2286: what the view computes, rather than a field of the API made for it
        val view = definition(DemoContent.VALIDATION_TREND_DEFINITION).view
        assertEquals(listOf("runs", "summary", "byDay", "failures"), view.path("datasets").propertyNames().toList())
        val text = view.toString()
        listOf("\"flatten\"", "\"aggregate\"", "\"where\"", "\"derive\"", "\"bucket\"", "\"filter\"", "\"threshold\"", "\"lookup\"").forEach {
            assertTrue(it in text, "The view uses $it")
        }
    }

    @Test
    fun `the variables point at what the dataset seeds`() {
        fun variables(name: String) = dashboard.widgets
            .single { it.config.path("definition").asString() == name }
            .config.path("variables")

        assertEquals(
            mapOf(
                "project" to mapOf("project" to DemoContent.SERVICE),
                "promotion" to DemoContent.GOLD,
                "count" to 5,
            ).asJson(),
            variables(DemoContent.PROMOTED_BUILDS_DEFINITION),
        )
        assertEquals(
            mapOf("project" to mapOf("project" to DemoContent.SECURITY)).asJson(),
            variables(DemoContent.OPEN_FINDINGS_DEFINITION),
        )
        assertEquals(
            mapOf("branch" to mapOf("project" to DemoContent.SERVICE, "branch" to DemoContent.MAIN)).asJson(),
            variables(DemoContent.BRANCH_BUILDS_DEFINITION),
        )
        // What the widgets read is there to be read: promoted builds, and open findings
        val service = dataset.projects.single { it.name == DemoContent.SERVICE }
        assertTrue(
            service.branches.any { branch -> branch.builds.any { DemoContent.GOLD in it.promotionLevels } },
            "${DemoContent.SERVICE} has builds promoted to ${DemoContent.GOLD}"
        )
        val security = dataset.projects.single { it.name == DemoContent.SECURITY }
        assertTrue(
            security.branches.any { branch -> branch.builds.any { it.scans.isNotEmpty() } },
            "${DemoContent.SECURITY} is scanned"
        )
    }

    @Test
    fun `the seed leaves the definitions of the dataset shared, and nothing else`() {
        val target = InMemoryDemoTarget()

        seed(target).run(dataset)

        assertEquals(
            dashboard.widgetDefinitions.map { it.name }.sorted(),
            target.widgetDefinitions().map { it.name }.sorted(),
        )
        assertEquals(
            listOf("Configurable widgets", "Yontrack demo"),
            target.dashboards().map { it.name }.sorted(),
        )
        // Twice the same: the same definitions under the same IDs, on the same dashboards
        val first = target.snapshot()
        seed(target).run(dataset)
        assertEquals(first, target.snapshot())
    }

    @Test
    fun `the reset deletes the definitions after the dashboards using them`() {
        val target = InMemoryDemoTarget()
        // What a visitor left: a shared definition on a shared dashboard. The server refuses to
        // delete a definition a dashboard uses, so the dashboard goes first.
        val visitors = DemoWidgetDefinition(
            name = "A visitor's widget",
            description = "",
            query = "{ projects { name } }",
            view = mapOf("version" to 1, "blocks" to emptyList<Any>()).asJson(),
        )
        target.saveDashboard(
            DemoDashboard(
                uuid = "some-uuid",
                name = "A visitor's dashboard",
                widgets = listOf(
                    configurableWidget(
                        uuid = "some-widget",
                        definition = visitors.name,
                        variables = emptyMap(),
                        layout = DemoWidgetLayout(0, 0, 12, 10),
                    )
                ),
                widgetDefinitions = listOf(visitors),
            )
        )

        seed(target).run(dataset)

        assertFalse(visitors.name in target.widgetDefinitions().map { it.name })
    }

    @Test
    fun `a definition used by a dashboard out of reach is left, and the reset goes on`() {
        val target = InMemoryDemoTarget()
        seed(target).run(dataset)
        // Somebody placed a definition of the demo on a private dashboard: the seeding account does
        // not see that dashboard, and the server does not delete the definition
        target.widgetDefinitionsUsedOutOfReach += DemoContent.OPEN_FINDINGS_DEFINITION
        val logs = mutableListOf<String>()

        DemoSeed(target, clock, log = { logs += it }).run(dataset)

        assertEquals(
            dashboard.widgetDefinitions.map { it.name }.sorted(),
            target.widgetDefinitions().map { it.name }.sorted(),
            "The definition is still there, and saved again by the seed"
        )
        assertTrue(
            logs.any { DemoContent.OPEN_FINDINGS_DEFINITION in it && "still uses it" in it },
            "The log says which definition was left, and why: $logs"
        )
    }

    @Test
    fun `definitions the instance would not publish are refused before anything is deleted`() {
        val target = InMemoryDemoTarget()
        seed(target).run(dataset)
        val before = target.snapshot()
        target.refusedWidgetDefinitions = { definition ->
            if (definition.name == DemoContent.OPEN_FINDINGS_DEFINITION) {
                listOf("[/query] Field 'findingsSummary' is undefined")
            } else {
                emptyList()
            }
        }

        val error = assertFailsWith<IllegalStateException> { seed(target).run(dataset) }

        assertTrue("Nothing was deleted" in error.message!!, error.message)
        assertTrue(DemoContent.OPEN_FINDINGS_DEFINITION in error.message!!, error.message)
        assertTrue("findingsSummary" in error.message!!, error.message)
        assertEquals(before, target.snapshot())
    }

    private fun withWidget(change: (DemoWidget) -> DemoWidget): DemoDataset = dataset.copy(
        dashboards = dataset.dashboards.map { held ->
            if (held.uuid == DemoContent.CONFIGURABLE_DASHBOARD_UUID) {
                held.copy(
                    widgets = held.widgets.map {
                        if (it.config.path("definition").asString() == DemoContent.BRANCH_BUILDS_DEFINITION) {
                            change(it)
                        } else {
                            it
                        }
                    }
                )
            } else {
                held
            }
        }
    )

    private fun assertRefused(dataset: DemoDataset, vararg expected: String) {
        val target = InMemoryDemoTarget()
        seed(target).run(this.dataset)
        val before = target.snapshot()

        val error = assertFailsWith<IllegalArgumentException> { seed(target).run(dataset) }

        expected.forEach { assertTrue(it in error.message!!, error.message) }
        assertEquals(before, target.snapshot(), "Nothing was deleted")
    }

    @Test
    fun `a configurable widget naming a definition its dashboard does not declare is caught before anything is deleted`() {
        assertRefused(
            withWidget {
                it.copy(config = mapOf("definition" to "No such definition", "variables" to emptyMap<String, Any>()).asJson())
            },
            "No such definition",
        )
    }

    @Test
    fun `a variable naming a branch the dataset never creates is caught before anything is deleted`() {
        assertRefused(
            withWidget {
                it.copy(
                    config = mapOf(
                        "definition" to DemoContent.BRANCH_BUILDS_DEFINITION,
                        "variables" to mapOf(
                            "branch" to mapOf("project" to DemoContent.SERVICE, "branch" to "no-such-branch"),
                        ),
                    ).asJson()
                )
            },
            "no-such-branch",
        )
    }

    @Test
    fun `a widget without a value for a variable of its definition is caught before anything is deleted`() {
        assertRefused(
            withWidget {
                it.copy(
                    config = mapOf(
                        "definition" to DemoContent.BRANCH_BUILDS_DEFINITION,
                        "variables" to emptyMap<String, Any>(),
                    ).asJson()
                )
            },
            DemoContent.BRANCH_BUILDS_DEFINITION,
            "branch",
        )
    }

    @Test
    fun `the dashboard goes to the instance as one YAML file, its definitions embedded and named by its widgets`() {
        val document = Yaml().read(dashboard.asYaml()).single()

        assertTrue(document.isArray, "A collection of dashboards, as `applyDashboards` takes")
        val yaml = document.single()
        assertEquals(DemoContent.CONFIGURABLE_DASHBOARD_UUID, yaml.path("uuid").asString())
        assertEquals("Configurable widgets", yaml.path("name").asString())

        val builds = yaml.path("widgetDefinitions").single {
            it.path("name").asString() == DemoContent.BRANCH_BUILDS_DEFINITION
        }
        val source = definition(DemoContent.BRANCH_BUILDS_DEFINITION)
        assertEquals(source.description, builds.path("description").asString())
        assertEquals(source.query, builds.path("query").asString())
        assertEquals(source.view, builds.path("view"), "The view as it is, its bindings included")
        assertEquals(
            listOf(
                mapOf(
                    "name" to "branch",
                    "label" to "Branch",
                    "type" to "BRANCH",
                    "required" to true,
                    "targets" to mapOf("project" to "project", "branch" to "branch"),
                )
            ).asJson(),
            builds.path("variables"),
            "Nothing which is null is written"
        )

        val widget = yaml.path("widgets").single {
            it.path("config").path("definition").asString() == DemoContent.BRANCH_BUILDS_DEFINITION
        }
        assertEquals(CONFIGURABLE_WIDGET_KEY, widget.path("key").asString())
        assertEquals("1c1f9c3e-8bfa-4a1f-8a0b-4e2f0b0d1a33", widget.path("uuid").asString())
        assertEquals(mapOf("x" to 8, "y" to 20, "w" to 4, "h" to 20).asJson(), widget.path("layout"))
    }

    @Test
    fun `two definitions of the same name are caught before anything is deleted`() {
        assertRefused(
            dataset.copy(
                dashboards = dataset.dashboards.map { held ->
                    if (held.uuid == DemoContent.CONFIGURABLE_DASHBOARD_UUID) {
                        held.copy(widgetDefinitions = held.widgetDefinitions + held.widgetDefinitions.first())
                    } else {
                        held
                    }
                }
            ),
            "twice",
        )
    }
}
