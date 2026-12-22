package net.nemerosa.ontrack.service.dashboards

import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionContent
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblem
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblemCode
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionVariable
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionVariableType
import net.nemerosa.ontrack.model.dashboards.blocks.AbstractBlock
import net.nemerosa.ontrack.model.dashboards.blocks.ViewSchema
import net.nemerosa.ontrack.model.dashboards.blocks.ViewSchemaService
import net.nemerosa.ontrack.model.dashboards.blocks.blockOptions
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Checks of the datasets, of `$data` and `$var`, of the transforms, aggregations, formatters and
 * tones added by #2286.
 */
class WidgetDefinitionViewDatasetsValidatorTest {

    private object Stat : AbstractBlock(
        key = "Stat",
        name = "Stat",
        description = "One value, with an optional title and a tone",
        options = blockOptions {
            text("title", "Title above the value")
            value("value", "Value to show", required = true)
            tone("tone", "Tone of the value")
        },
    )

    private val validator = WidgetDefinitionViewValidator(
        object : ViewSchemaService {
            override fun getViewSchema(): JsonNode =
                ViewSchema.create("https://yontrack.com/refs/schemas/test/widget-view", listOf(Stat))
        }
    )

    /**
     * PATH, ITEM, DATA and VAR stand for the binding keywords, which Kotlin would read as templates.
     */
    private fun problems(view: String, variables: List<String> = listOf("branch")): List<WidgetDefinitionProblem> =
        validator.validate(
            WidgetDefinitionContent(
                name = "Test",
                description = "",
                query = "",
                variables = variables.map {
                    WidgetDefinitionVariable(name = it, label = it, type = WidgetDefinitionVariableType.STRING)
                },
                view = view
                    .replace("PATH", "\$path")
                    .replace("ITEM", "\$item")
                    .replace("DATA", "\$data")
                    .replace("VAR", "\$var")
                    .parseAsJson(),
            )
        )

    private fun List<WidgetDefinitionProblem>.assertNone() =
        assertEquals(emptyList(), this, "Problems: $this")

    private fun List<WidgetDefinitionProblem>.assertOne(
        code: WidgetDefinitionProblemCode,
        location: String,
    ): WidgetDefinitionProblem {
        assertEquals(listOf(code to location), map { it.code to it.location }, "Problems: $this")
        return single()
    }

    private fun stat(value: String) = """{"version": 1, "blocks": [{"type": "Stat", "options": {"value": $value}}]}"""

    private fun stat(datasets: String, value: String) =
        """{"version": 1, "datasets": $datasets, "blocks": [{"type": "Stat", "options": {"value": $value}}]}"""

    // Datasets and $data

    @Test
    fun `A view may declare datasets, read by the blocks with DATA`() {
        problems(
            stat(
                datasets = """{
                    "runs": {"PATH": "/runs"},
                    "failed": {"DATA": "/runs", "transforms": [{"type": "filter", "by": "/status", "op": "eq", "value": "FAILED"}]}
                }""",
                value = """{"DATA": "/failed", "transforms": [{"type": "count"}]}""",
            )
        ).assertNone()
    }

    @Test
    fun `A dataset does not read the current item`() {
        val problem = problems(stat(datasets = """{"runs": {"ITEM": "/runs"}}""", value = "1"))
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view/datasets/runs")
        assertTrue("never reads" in problem.message, problem.message)
    }

    @Test
    fun `A binding reading an unknown dataset is a problem`() {
        val problem = problems(stat(datasets = """{"runs": {"PATH": "/runs"}}""", value = """{"DATA": "/builds/0"}"""))
            .assertOne(WidgetDefinitionProblemCode.VIEW_DATA_REFERENCE, "/view/blocks/0/options/value")
        assertTrue("builds" in problem.message, problem.message)
    }

    @Test
    fun `A dataset reads only the datasets declared above it`() {
        problems(
            stat(
                datasets = """{"first": {"DATA": "/second"}, "second": {"PATH": "/runs"}}""",
                value = """{"DATA": "/first"}""",
            )
        ).assertOne(WidgetDefinitionProblemCode.VIEW_DATA_REFERENCE, "/view/datasets/first")
    }

    @Test
    fun `A dataset does not read itself`() {
        problems(stat(datasets = """{"runs": {"DATA": "/runs"}}""", value = "1"))
            .assertOne(WidgetDefinitionProblemCode.VIEW_DATA_REFERENCE, "/view/datasets/runs")
    }

    @Test
    fun `DATA without a dataset name is a problem`() {
        problems(stat(datasets = """{"runs": {"PATH": "/runs"}}""", value = """{"DATA": ""}"""))
            .assertOne(WidgetDefinitionProblemCode.VIEW_DATA_REFERENCE, "/view/blocks/0/options/value")
    }

    // $var

    @Test
    fun `A binding may read a declared variable`() {
        problems(stat("""{"VAR": "branch"}""")).assertNone()
    }

    @Test
    fun `A binding reading an undeclared variable is a problem`() {
        val problem = problems(stat("""{"VAR": "project"}"""))
            .assertOne(WidgetDefinitionProblemCode.VIEW_VARIABLE_REFERENCE, "/view/blocks/0/options/value")
        assertTrue("project" in problem.message, problem.message)
    }

    @Test
    fun `A filter value may be a variable, which must be declared`() {
        problems(stat("""{"PATH": "/runs", "transforms": [{"type": "filter", "by": "/branch", "op": "eq", "value": {"VAR": "branch"}}, {"type": "count"}]}"""))
            .assertNone()
        problems(stat("""{"PATH": "/runs", "transforms": [{"type": "filter", "by": "/branch", "op": "eq", "value": {"VAR": "other"}}, {"type": "count"}]}"""))
            .assertOne(WidgetDefinitionProblemCode.VIEW_VARIABLE_REFERENCE, "/view/blocks/0/options/value/transforms/0/value")
    }

    @Test
    fun `A binding has exactly one source`() {
        problems(stat("""{"PATH": "/runs", "VAR": "branch"}"""))
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view/blocks/0/options/value")
    }

    // Transforms

    @Test
    fun `The new transforms follow the schema`() {
        problems(
            stat(
                """{"PATH": "/runs", "transforms": [
                    {"type": "filter", "by": "/status", "op": "in", "value": ["FAILED", "WARNING"]},
                    {"type": "filter", "by": "/time", "op": "exists"},
                    {"type": "flatten", "by": "/builds"},
                    {"type": "distinct", "by": "/name"},
                    {"type": "reverse"},
                    {"type": "derive", "name": "rate", "op": "percent", "of": ["/passed", "/total"]},
                    {"type": "derive", "name": "half", "op": "ratio", "of": ["/total", 2]},
                    {"type": "bucket", "by": "/creation/time", "unit": "week", "aggregate": {
                        "total": {"type": "count"},
                        "passed": {"type": "count", "where": {"by": "/status", "op": "eq", "value": "PASSED"}},
                        "longest": {"type": "max", "by": "/duration"}
                    }},
                    {"type": "group-by", "by": "/key", "aggregate": {"weeks": {"type": "count"}}},
                    {"type": "pluck", "by": "/weeks"},
                    {"type": "avg"}
                ]}"""
            )
        ).assertNone()
    }

    @Test
    fun `A filter needs an operator`() {
        problems(stat("""{"PATH": "/runs", "transforms": [{"type": "filter", "by": "/status"}]}"""))
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view/blocks/0/options/value/transforms/0")
    }

    @Test
    fun `A known transform without its arguments names all of them`() {
        val problem = problems(stat("""{"PATH": "/runs", "transforms": [{"type": "filter"}]}"""))
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view/blocks/0/options/value/transforms/0")
        assertEquals("The \"filter\" transform needs: by, op.", problem.message)
    }

    @Test
    fun `A known formatter without its arguments names them`() {
        val problem = problems(stat("""{"PATH": "/status", "format": {"type": "lookup"}}"""))
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view/blocks/0/options/value/format")
        assertEquals("The \"lookup\" formatter needs: values.", problem.message)
    }

    @Test
    fun `A bucket needs a unit`() {
        problems(stat("""{"PATH": "/runs", "transforms": [{"type": "bucket", "by": "/time"}]}"""))
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view/blocks/0/options/value/transforms/0")
    }

    @Test
    fun `A derive needs a name, an operation and two operands`() {
        problems(stat("""{"PATH": "/runs", "transforms": [{"type": "derive", "name": "rate", "op": "percent", "of": ["/passed"]}]}"""))
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view/blocks/0/options/value/transforms/0/of")
    }

    @Test
    fun `An aggregation is not named key or items`() {
        problems(stat("""{"PATH": "/runs", "transforms": [{"type": "group-by", "by": "/status", "aggregate": {"items": {"type": "count"}}}]}"""))
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view/blocks/0/options/value/transforms/0/aggregate")
    }

    @Test
    fun `Count, sum, min, max and avg accept a condition`() {
        listOf("count", "sum", "min", "max", "avg").forEach { type ->
            problems(stat("""{"PATH": "/runs", "transforms": [{"type": "$type", "where": {"by": "/status", "op": "ne", "value": "PASSED"}}]}"""))
                .assertNone()
        }
    }

    @Test
    fun `Nothing follows a new reducer but a format`() {
        listOf("min", "max", "avg").forEach { type ->
            problems(stat("""{"PATH": "/runs", "transforms": [{"type": "$type"}, {"type": "reverse"}]}"""))
                .assertOne(WidgetDefinitionProblemCode.VIEW_TRANSFORM_ORDER, "/view/blocks/0/options/value/transforms/1")
        }
    }

    @Test
    fun `A derive may follow first, last and aggregate, but nothing else may`() {
        listOf(
            """{"type": "first"}""",
            """{"type": "last"}""",
            """{"type": "aggregate", "aggregate": {"total": {"type": "count"}, "passed": {"type": "count", "where": {"by": "/ok", "op": "eq", "value": true}}}}""",
        ).forEach { reducer ->
            problems(stat("""{"PATH": "/runs", "transforms": [$reducer, {"type": "derive", "name": "rate", "op": "percent", "of": ["/passed", "/total"]}, {"type": "derive", "name": "r", "op": "difference", "of": ["/rate", 100]}]}"""))
                .assertNone()
            problems(stat("""{"PATH": "/runs", "transforms": [$reducer, {"type": "sort"}]}"""))
                .assertOne(WidgetDefinitionProblemCode.VIEW_TRANSFORM_ORDER, "/view/blocks/0/options/value/transforms/1")
        }
    }

    @Test
    fun `Nothing follows a count, not even a derive`() {
        problems(stat("""{"PATH": "/runs", "transforms": [{"type": "count"}, {"type": "derive", "name": "r", "op": "ratio", "of": ["", 2]}]}"""))
            .assertOne(WidgetDefinitionProblemCode.VIEW_TRANSFORM_ORDER, "/view/blocks/0/options/value/transforms/1")
    }

    @Test
    fun `The order of the transforms of a dataset is checked`() {
        problems(stat(datasets = """{"n": {"PATH": "/runs", "transforms": [{"type": "count"}, {"type": "sort"}]}}""", value = "1"))
            .assertOne(WidgetDefinitionProblemCode.VIEW_TRANSFORM_ORDER, "/view/datasets/n/transforms/1")
    }

    // Formatters and tones

    @Test
    fun `Lookup and threshold formatters follow the schema`() {
        problems(
            """{"version": 1, "blocks": [{"type": "Stat", "options": {
                "title": {"PATH": "/status", "format": {"type": "lookup", "values": {"FAILED": "Failed"}, "default": "Other"}},
                "value": {"PATH": "/rate"},
                "tone": {"PATH": "/rate", "format": {"type": "threshold", "steps": [{"from": 90, "tone": "success"}, {"from": 70, "tone": "warning"}], "default": "error"}}
            }}]}"""
        ).assertNone()
    }

    @Test
    fun `A threshold step has a known tone`() {
        problems(
            """{"version": 1, "blocks": [{"type": "Stat", "options": {"value": 1,
                "tone": {"PATH": "/rate", "format": {"type": "threshold", "steps": [{"from": 90, "tone": "green"}]}}
            }}]}"""
        ).assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view/blocks/0/options/tone/format/steps/0/tone")
    }

    @Test
    fun `A tone literal is one of the tones`() {
        listOf("success", "warning", "error", "info", "neutral").forEach { tone ->
            problems("""{"version": 1, "blocks": [{"type": "Stat", "options": {"value": 1, "tone": "$tone"}}]}""").assertNone()
        }
        problems("""{"version": 1, "blocks": [{"type": "Stat", "options": {"value": 1, "tone": "#ff0000"}}]}""")
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view/blocks/0/options/tone")
    }
}
