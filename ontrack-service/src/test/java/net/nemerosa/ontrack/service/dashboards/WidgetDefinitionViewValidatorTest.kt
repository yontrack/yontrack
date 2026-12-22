package net.nemerosa.ontrack.service.dashboards

import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionContent
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblem
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblemCode
import net.nemerosa.ontrack.model.dashboards.blocks.AbstractBlock
import net.nemerosa.ontrack.model.dashboards.blocks.Block
import net.nemerosa.ontrack.model.dashboards.blocks.ViewSchema
import net.nemerosa.ontrack.model.dashboards.blocks.ViewSchemaService
import net.nemerosa.ontrack.model.dashboards.blocks.blockOptions
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.NullNode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WidgetDefinitionViewValidatorTest {

    private object Stat : AbstractBlock(
        key = "Stat",
        name = "Stat",
        description = "One value, with an optional title",
        options = blockOptions {
            text("title", "Title above the value")
            value("value", "Value to show", required = true)
        },
    )

    private object Table : AbstractBlock(
        key = "Table",
        name = "Table",
        description = "Rows and columns",
        options = blockOptions {
            array("rows", "Rows of the table", required = true)
            objects("columns", "Columns of the table", required = true) {
                text("title", "Title of the column", required = true)
                block("cell", "What a cell of the column shows", required = true)
            }
        },
    )

    private fun validator(vararg blocks: Block) = WidgetDefinitionViewValidator(
        object : ViewSchemaService {
            override fun getViewSchema(): JsonNode =
                ViewSchema.create("https://yontrack.com/refs/schemas/test/widget-view", blocks.toList())
        }
    )

    /**
     * PATH and ITEM stand for the two binding keywords, which Kotlin would read as templates.
     */
    private fun problems(view: String, vararg blocks: Block = arrayOf(Stat, Table)): List<WidgetDefinitionProblem> =
        problems(view.replace("PATH", "\$path").replace("ITEM", "\$item").parseAsJson(), *blocks)

    private fun problems(view: JsonNode, vararg blocks: Block): List<WidgetDefinitionProblem> =
        validator(*blocks).validate(
            WidgetDefinitionContent(
                name = "Test",
                description = "",
                query = "",
                variables = emptyList(),
                view = view,
            )
        )

    private fun List<WidgetDefinitionProblem>.assertOne(
        code: WidgetDefinitionProblemCode,
        location: String,
    ): WidgetDefinitionProblem {
        assertEquals(listOf(code to location), map { it.code to it.location }, "Problems: $this")
        return single()
    }

    @Test
    fun `A view following the schema has no problem`() {
        assertEquals(
            emptyList(),
            problems(
                """
                    {"version": 1, "blocks": [
                        {"type": "Stat", "options": {"title": "Projects", "value": {"PATH": "/projects", "transforms": [{"type": "sort"}, {"type": "count"}]}}},
                        {"type": "Table", "options": {
                            "rows": {"PATH": "/projects"},
                            "columns": [{"title": "Name", "cell": {"type": "Stat", "options": {"value": {"ITEM": "/name"}}}}]
                        }}
                    ]}
                """
            )
        )
    }

    @Test
    fun `An empty view is valid, even without any block registered`() {
        assertEquals(emptyList(), problems("""{"version": 1, "blocks": []}""", blocks = emptyArray()))
    }

    @Test
    fun `A definition needs a view`() {
        problems(NullNode.instance, Stat)
            .assertOne(WidgetDefinitionProblemCode.VIEW_REQUIRED, "/view")
    }

    @Test
    fun `A view which is not an object does not follow the schema`() {
        problems(""""not a view"""")
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view")
    }

    @Test
    fun `The version of the view is required`() {
        problems("""{"blocks": []}""")
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view")
    }

    @Test
    fun `A view may say whether its blocks are padded`() {
        assertEquals(emptyList(), problems("""{"version": 1, "padding": false, "blocks": []}"""))
        assertEquals(emptyList(), problems("""{"version": 1, "padding": true, "blocks": []}"""))
    }

    @Test
    fun `The padding of a view is a boolean`() {
        problems("""{"version": 1, "padding": "none", "blocks": []}""")
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view/padding")
    }

    @Test
    fun `A view accepts no other key than its version, its padding and its blocks`() {
        problems("""{"version": 1, "padding": false, "margin": false, "blocks": []}""")
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view")
    }

    @Test
    fun `An unknown block type is a problem, at its type`() {
        val problem = problems("""{"version": 1, "blocks": [{"type": "Stat", "options": {"value": 1}}, {"type": "Gauge"}]}""")
            .assertOne(WidgetDefinitionProblemCode.VIEW_UNKNOWN_BLOCK, "/view/blocks/1/type")
        assertTrue("Gauge" in problem.message, problem.message)
    }

    @Test
    fun `An unknown block type inside a block is a problem`() {
        problems(
            """
                {"version": 1, "blocks": [{"type": "Table", "options": {
                    "rows": {"PATH": "/projects"},
                    "columns": [{"title": "Name", "cell": {"type": "Gauge"}}]
                }}]}
            """
        ).assertOne(WidgetDefinitionProblemCode.VIEW_UNKNOWN_BLOCK, "/view/blocks/0/options/columns/0/cell/type")
    }

    @Test
    fun `Any block type is unknown when no block is registered`() {
        val problem = problems("""{"version": 1, "blocks": [{"type": "Stat"}]}""", blocks = emptyArray())
            .assertOne(WidgetDefinitionProblemCode.VIEW_UNKNOWN_BLOCK, "/view/blocks/0/type")
        assertTrue("Stat" in problem.message, problem.message)
    }

    @Test
    fun `A block without a type does not follow the schema`() {
        problems("""{"version": 1, "blocks": [{"options": {"value": 1}}]}""")
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view/blocks/0")
    }

    @Test
    fun `A missing required option is a problem, at the options`() {
        problems("""{"version": 1, "blocks": [{"type": "Stat", "options": {"title": "Projects"}}]}""")
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view/blocks/0/options")
    }

    @Test
    fun `An undeclared option is a problem`() {
        val problems = problems("""{"version": 1, "blocks": [{"type": "Stat", "options": {"value": 1, "colour": "red"}}]}""")
        assertEquals(listOf(WidgetDefinitionProblemCode.VIEW_INVALID), problems.map { it.code })
        assertTrue(problems.single().location.startsWith("/view/blocks/0/options"), "Problems: $problems")
        assertTrue("colour" in problems.single().message, "Problems: $problems")
    }

    @Test
    fun `A literal of the wrong type is one problem, at the option`() {
        problems("""{"version": 1, "blocks": [{"type": "Stat", "options": {"title": 12, "value": 1}}]}""")
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view/blocks/0/options/title")
    }

    @Test
    fun `A binding has exactly one of path and item`() {
        problems("""{"version": 1, "blocks": [{"type": "Stat", "options": {"value": {"PATH": "/a", "ITEM": "/b"}}}]}""")
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view/blocks/0/options/value")
        problems("""{"version": 1, "blocks": [{"type": "Stat", "options": {"value": {"format": {"type": "number"}}}}]}""")
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view/blocks/0/options/value")
    }

    @Test
    fun `An unknown transform and an unknown formatter are problems`() {
        val problem = problems("""{"version": 1, "blocks": [{"type": "Stat", "options": {"value": {"PATH": "/a", "transforms": [{"type": "shuffle"}]}}}]}""")
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view/blocks/0/options/value/transforms/0")
        assertEquals("Unknown type of transform: \"shuffle\".", problem.message)
        problems("""{"version": 1, "blocks": [{"type": "Stat", "options": {"value": {"PATH": "/a", "format": {"type": "money"}}}}]}""")
            .assertOne(WidgetDefinitionProblemCode.VIEW_INVALID, "/view/blocks/0/options/value/format")
    }

    @Test
    fun `A path which is not a JSON Pointer is one problem, at the path`() {
        val problem = problems("""{"version": 1, "blocks": [{"type": "Stat", "options": {"value": {"PATH": "projects.name"}}}]}""")
            .assertOne(WidgetDefinitionProblemCode.VIEW_POINTER, "/view/blocks/0/options/value/\$path")
        assertTrue("projects.name" in problem.message, problem.message)
    }

    @Test
    fun `A bad escape in an item pointer and in a transform are problems`() {
        val problems = problems(
            """
                {"version": 1, "blocks": [{"type": "Stat",
                    "repeat": {"PATH": "/projects", "transforms": [{"type": "sort", "by": "name"}]},
                    "options": {"value": {"ITEM": "/a~2b"}}
                }]}
            """
        )
        assertEquals(
            setOf(
                WidgetDefinitionProblemCode.VIEW_POINTER to "/view/blocks/0/repeat/transforms/0/by",
                WidgetDefinitionProblemCode.VIEW_POINTER to "/view/blocks/0/options/value/\$item",
            ),
            problems.map { it.code to it.location }.toSet(),
            "Problems: $problems"
        )
    }

    @Test
    fun `Every problem is reported, not only the first`() {
        val problems = problems(
            """
                {"version": 1, "blocks": [
                    {"type": "Gauge"},
                    {"type": "Stat", "options": {"title": "Projects"}},
                    {"type": "Stat", "options": {"value": {"PATH": "nope"}}}
                ]}
            """
        )
        assertEquals(
            setOf(
                WidgetDefinitionProblemCode.VIEW_UNKNOWN_BLOCK to "/view/blocks/0/type",
                WidgetDefinitionProblemCode.VIEW_INVALID to "/view/blocks/1/options",
                WidgetDefinitionProblemCode.VIEW_POINTER to "/view/blocks/2/options/value/\$path",
            ),
            problems.map { it.code to it.location }.toSet(),
            "Problems: $problems"
        )
    }

    @Test
    fun `Nothing follows a transform which reduces the array to a number`() {
        problems(
            """
                {"version": 1, "blocks": [{"type": "Stat", "options": {"value":
                    {"PATH": "/projects", "transforms": [{"type": "count"}, {"type": "limit", "count": 3}]}
                }}]}
            """
        ).assertOne(WidgetDefinitionProblemCode.VIEW_TRANSFORM_ORDER, "/view/blocks/0/options/value/transforms/1")
        problems(
            """
                {"version": 1, "blocks": [{"type": "Stat",
                    "repeat": {"PATH": "/projects", "transforms": [{"type": "sum", "by": "/n"}, {"type": "sort"}]},
                    "options": {"value": 1}
                }]}
            """
        ).assertOne(WidgetDefinitionProblemCode.VIEW_TRANSFORM_ORDER, "/view/blocks/0/repeat/transforms/1")
    }

}
