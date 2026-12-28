package net.nemerosa.ontrack.extension.ai.chat

import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblemCode
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionVariable
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionVariableTargets
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionVariableType
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The checks of a chart of the chat (#2310) beyond the ones of a widget definition, the values its
 * query runs with, and what the model is told of its data.
 */
class ChartDefinitionTest {

    private val lineView = """
        {
            "version": 1,
            "blocks": [
                {
                    "type": "ChartLine",
                    "options": {
                        "data": {"${'$'}path": "/builds"},
                        "category": "/name",
                        "series": [{"field": "/count", "label": "Count"}]
                    }
                }
            ]
        }
    """.parseAsJson()

    @Test
    fun `A title and one chart block make a chart`() {
        listOf("ChartLine", "ChartBar", "ChartPie").forEach { type ->
            val view = """{"version": 1, "blocks": [{"type": "$type", "options": {}}]}""".parseAsJson()
            assertEquals(emptyList(), ChartDefinition.check("Builds", emptyList(), view), type)
        }
    }

    @Test
    fun `A chart has a title`() {
        val problems = ChartDefinition.check("  ", emptyList(), lineView)
        assertEquals(listOf("/title"), problems.map { it.location })
        assertEquals(WidgetDefinitionProblemCode.NAME_REQUIRED, problems.single().code)
    }

    @Test
    fun `A chart is one block`() {
        val two = """{"version": 1, "blocks": [{"type": "ChartLine"}, {"type": "ChartBar"}]}""".parseAsJson()
        val none = """{"version": 1, "blocks": []}""".parseAsJson()
        listOf(two, none).forEach { view ->
            val problems = ChartDefinition.check("Builds", emptyList(), view)
            assertEquals(listOf("/view/blocks"), problems.map { it.location })
            assertEquals(WidgetDefinitionProblemCode.VIEW_INVALID, problems.single().code)
        }
    }

    @Test
    fun `A chart is a line, a bar or a pie chart`() {
        val table = """{"version": 1, "blocks": [{"type": "Table", "options": {}}]}""".parseAsJson()
        val problems = ChartDefinition.check("Builds", emptyList(), table)
        assertEquals(listOf("/view/blocks/0/type"), problems.map { it.location })
        assertTrue(problems.single().message.contains("ChartLine, ChartBar or ChartPie"), problems.single().message)
    }

    @Test
    fun `A required variable of a chart has a default, the chart running with the defaults`() {
        val variables = listOf(
            WidgetDefinitionVariable(name = "project", label = "Project", type = WidgetDefinitionVariableType.STRING, required = true),
            WidgetDefinitionVariable(name = "count", label = "Count", type = WidgetDefinitionVariableType.NUMBER),
        )
        val problems = ChartDefinition.check("Builds", variables, lineView)
        assertEquals(listOf("/variables/0/default"), problems.map { it.location })
        assertEquals(WidgetDefinitionProblemCode.VARIABLE_INVALID, problems.single().code)
    }

    @Test
    fun `The query runs with the defaults, an entity giving its parts to its targets`() {
        val variables = listOf(
            WidgetDefinitionVariable(name = "count", label = "Count", type = WidgetDefinitionVariableType.NUMBER, default = "10".parseAsJson()),
            WidgetDefinitionVariable(name = "none", label = "None", type = WidgetDefinitionVariableType.STRING),
            WidgetDefinitionVariable(
                name = "branch",
                label = "Branch",
                type = WidgetDefinitionVariableType.BRANCH,
                default = """{"project": "p", "branch": "main"}""".parseAsJson(),
                targets = WidgetDefinitionVariableTargets(project = "projectName", branch = "branchName"),
            ),
        )
        assertEquals(
            mapOf("count" to 10, "none" to null, "projectName" to "p", "branchName" to "main"),
            ChartDefinition.queryVariables(variables),
        )
    }

    @Test
    fun `The summary counts the items the data of the chart reads and gives a sample of them`() {
        val data = """{"builds": [{"name": "1"}, {"name": "2"}, {"name": "3"}]}""".parseAsJson()
        val summary = ChartDefinition.summary(lineView, data, sampleSize = 2)
        assertEquals("/builds", summary.path)
        assertEquals(3, summary.rows)
        assertEquals("""[{"name":"1"},{"name":"2"}]""", summary.sample.toString())
        assertEquals(false, summary.transformed)
    }

    @Test
    fun `The summary follows a dataset to its path, and says when transforms apply`() {
        val view = """
            {
                "version": 1,
                "datasets": {
                    "runs": {"${'$'}path": "/runs", "transforms": [{"type": "sort", "by": "/time"}]},
                    "byDay": {"${'$'}data": "/runs"}
                },
                "blocks": [{"type": "ChartBar", "options": {"data": {"${'$'}data": "/byDay"}}}]
            }
        """.parseAsJson()
        val data = """{"runs": [{"time": "a"}]}""".parseAsJson()
        val summary = ChartDefinition.summary(view, data)
        assertEquals("/runs", summary.path)
        assertEquals(1, summary.rows)
        assertEquals(true, summary.transformed)
    }

    @Test
    fun `The summary of a path reading nothing has no rows`() {
        val summary = ChartDefinition.summary(lineView, """{"projects": []}""".parseAsJson())
        assertEquals("/builds", summary.path)
        assertNull(summary.rows)
        assertEquals(0, summary.sample.size())
    }
}
