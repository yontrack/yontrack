package net.nemerosa.ontrack.model.dashboards.blocks

import com.networknt.schema.Error
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import net.nemerosa.ontrack.json.parseAsJson
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ViewSchemaTest {

    private val schemaRegistry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)

    /**
     * A block showing one value under a title.
     */
    private val stat = TestBlock(
        key = "Stat",
        options = blockOptions {
            text("title", "Title of the stat")
            value("value", "Value to show", required = true)
        }
    )

    /**
     * A block contributed by an extension: its key is a path.
     */
    private val extensionBlock = TestBlock(
        key = "extension/test/Gauge",
        options = blockOptions {
            number("level", "Level of the gauge", required = true)
            choice("color", "Color of the gauge", listOf("green", "red"))
            boolean("animated", "Is the gauge animated?")
        }
    )

    /**
     * A block which holds other blocks.
     */
    private val table = TestBlock(
        key = "Table",
        options = blockOptions {
            array("rows", "Rows of the table", required = true)
            objects("columns", "Columns of the table", required = true) {
                text("title", "Title of the column", required = true)
                block("cell", "What a cell of the column shows", required = true)
            }
            blocks("footer", "Blocks under the table")
        }
    )

    private class TestBlock(
        key: String,
        options: BlockOptions = BlockOptions.NONE,
    ) : AbstractBlock(
        key = key,
        name = "Test $key",
        description = "Test block $key",
        options = options,
    )

    private fun validate(view: String, vararg blocks: Block): List<Error> {
        val schema = ViewSchema.create(
            id = "https://yontrack.com/refs/schemas/test/widget-view",
            blocks = blocks.toList(),
        )
        // PATH and ITEM stand for the two binding keywords, which Kotlin would read as templates
        val json = view.replace("PATH", "\$path").replace("ITEM", "\$item")
        return schemaRegistry.getSchema(schema).validate(json.parseAsJson())
    }

    private fun assertValid(view: String, vararg blocks: Block) {
        assertEquals(emptyList(), validate(view, *blocks))
    }

    private fun assertInvalid(view: String, vararg blocks: Block, at: String) {
        val errors = validate(view, *blocks)
        assertTrue(errors.any { it.instanceLocation.toString() == at }, "Expected an error at $at, got $errors")
    }

    private fun statWith(value: String) =
        """{"version": 1, "blocks": [{"type": "Stat", "options": {"value": $value}}]}"""

    @Test
    fun `A view is a version and an ordered list of blocks`() {
        assertValid("""{"version": 1, "blocks": []}""")
        assertInvalid("""{"blocks": []}""", at = "")
        assertInvalid("""{"version": 1}""", at = "")
        assertInvalid("""{"version": 2, "blocks": []}""", at = "/version")
        assertInvalid("""{"version": 1, "blocks": [], "title": "Some title"}""", at = "")
    }

    @Test
    fun `A view may say whether its blocks are padded, with a boolean`() {
        assertValid("""{"version": 1, "padding": false, "blocks": []}""")
        assertValid("""{"version": 1, "padding": true, "blocks": []}""")
        assertInvalid("""{"version": 1, "padding": "none", "blocks": []}""", at = "/padding")
        assertInvalid("""{"version": 1, "padding": 0, "blocks": []}""", at = "/padding")
        // Optional
        val schema = ViewSchema.create(id = "https://yontrack.com/refs/schemas/test/widget-view", blocks = emptyList())
        assertEquals("boolean", schema.path("properties").path("padding").path("type").asString())
        assertEquals("""["version","blocks"]""", schema.path("required").toString())
    }

    @Test
    fun `The schema carries its identity`() {
        val schema = ViewSchema.create(id = "https://yontrack.com/refs/schemas/test/widget-view", blocks = emptyList())
        assertEquals("https://json-schema.org/draft/2020-12/schema", schema.path("\$schema").asString())
        assertEquals("https://yontrack.com/refs/schemas/test/widget-view", schema.path("\$id").asString())
        assertEquals(ViewSchema.TITLE, schema.path("title").asString())
    }

    @Test
    fun `Without any registered block, no block is valid`() {
        assertInvalid("""{"version": 1, "blocks": [{"type": "Stat", "options": {"value": 1}}]}""", at = "/blocks/0")
    }

    @Test
    fun `A registered block is valid in a view, with the options it declares`() {
        assertValid("""{"version": 1, "blocks": [{"type": "Stat", "options": {"title": "Builds", "value": 12}}]}""", stat)
    }

    @Test
    fun `The options of a block are checked against its schema`() {
        // Missing required option
        assertInvalid(
            """{"version": 1, "blocks": [{"type": "Stat", "options": {"title": "Builds"}}]}""",
            stat,
            at = "/blocks/0/options"
        )
        // Options are required when one of them is
        assertInvalid("""{"version": 1, "blocks": [{"type": "Stat"}]}""", stat, at = "/blocks/0")
        // Unknown option
        assertInvalid(
            """{"version": 1, "blocks": [{"type": "Stat", "options": {"value": 1, "colour": "red"}}]}""",
            stat,
            at = "/blocks/0/options"
        )
        // Wrong type of a literal
        assertInvalid(
            """{"version": 1, "blocks": [{"type": "Stat", "options": {"title": 12, "value": 1}}]}""",
            stat,
            at = "/blocks/0/options/title"
        )
        // Nothing but the type, the options and the repeat
        assertInvalid(
            """{"version": 1, "blocks": [{"type": "Stat", "options": {"value": 1}, "style": "bold"}]}""",
            stat,
            at = "/blocks/0"
        )
    }

    @Test
    fun `A block without any required option may omit its options`() {
        assertValid("""{"version": 1, "blocks": [{"type": "Empty"}]}""", TestBlock("Empty"))
        assertValid("""{"version": 1, "blocks": [{"type": "Empty", "options": {}}]}""", TestBlock("Empty"))
    }

    @Test
    fun `A block is not valid any longer once it is removed`() {
        val view = """{"version": 1, "blocks": [{"type": "Stat", "options": {"value": 12}}]}"""
        assertValid(view, stat, table)
        assertInvalid(view, table, at = "/blocks/0/type")
    }

    @Test
    fun `The blocks of the schema are the registered ones, sorted by key`() {
        val schema = ViewSchema.create(id = "test", blocks = listOf(table, stat, extensionBlock))
        assertEquals(
            listOf("Stat", "Table", "extension/test/Gauge"),
            schema.path("\$defs").path("block").path("properties").path("type").path("enum").values().map { it.asString() }
        )
        assertEquals(
            "Test Stat",
            schema.path("\$defs").path("block:Stat").path("title").asString()
        )
        assertEquals(
            "Test block Stat",
            schema.path("\$defs").path("block:Stat").path("description").asString()
        )
    }

    @Test
    fun `A block of an extension, whose key is a path, is aggregated as any other`() {
        assertValid(
            """
                {"version": 1, "blocks": [
                    {"type": "Stat", "options": {"value": 12}},
                    {"type": "extension/test/Gauge", "options": {"level": 80, "color": "green", "animated": true}}
                ]}
            """,
            stat, extensionBlock,
        )
        assertInvalid(
            """{"version": 1, "blocks": [{"type": "extension/test/Gauge", "options": {"level": 80, "color": "blue"}}]}""",
            stat, extensionBlock,
            at = "/blocks/0/options/color"
        )
        assertInvalid(
            """{"version": 1, "blocks": [{"type": "extension/test/Gauge", "options": {"level": "high"}}]}""",
            stat, extensionBlock,
            at = "/blocks/0/options/level"
        )
    }

    @Test
    fun `Two blocks cannot share a key`() {
        assertFailsWith<BlockKeyAlreadyDefinedException> {
            ViewSchema.create(id = "test", blocks = listOf(stat, TestBlock("Stat")))
        }
    }

    @Test
    fun `An option is a literal or a binding`() {
        assertValid(statWith("12"), stat)
        assertValid(statWith(""""twelve""""), stat)
        assertValid(statWith("true"), stat)
        assertValid(statWith("""{"PATH": "/projects/0/name"}"""), stat)
        assertValid(statWith("""{"ITEM": "/name"}"""), stat)
        // The whole result, the item itself
        assertValid(statWith("""{"PATH": ""}"""), stat)
        assertValid(statWith("""{"ITEM": ""}"""), stat)
        // Escapes of RFC 6901
        assertValid(statWith("""{"PATH": "/a~1b/m~0n"}"""), stat)
    }

    @Test
    fun `A binding is one path or one item pointer, and nothing else`() {
        assertInvalid(statWith("""{"PATH": "/a", "ITEM": "/b"}"""), stat, at = "/blocks/0/options/value")
        assertInvalid(statWith("""{}"""), stat, at = "/blocks/0/options/value")
        assertInvalid(statWith("""{"PATH": "/a", "expression": "a + 1"}"""), stat, at = "/blocks/0/options/value")
        assertInvalid(statWith("""{"expr": "a + 1"}"""), stat, at = "/blocks/0/options/value")
        // Not a JSON pointer
        assertInvalid(statWith("""{"PATH": "projects.name"}"""), stat, at = "/blocks/0/options/value")
        assertInvalid(statWith("""{"PATH": "/a~2b"}"""), stat, at = "/blocks/0/options/value")
    }

    @Test
    fun `A binding may name one formatter from the fixed list`() {
        assertValid(statWith("""{"PATH": "/build/creation/time", "format": {"type": "date"}}"""), stat)
        assertValid(statWith("""{"PATH": "/t", "format": {"type": "date", "style": "relative"}}"""), stat)
        assertValid(statWith("""{"PATH": "/d", "format": {"type": "duration", "unit": "milliseconds"}}"""), stat)
        assertValid(statWith("""{"PATH": "/n", "format": {"type": "number", "decimals": 2, "unit": "%"}}"""), stat)
        // Unknown formatter
        assertInvalid(statWith("""{"PATH": "/n", "format": {"type": "uppercase"}}"""), stat, at = "/blocks/0/options/value")
        // Option of another formatter
        assertInvalid(statWith("""{"PATH": "/n", "format": {"type": "date", "decimals": 2}}"""), stat, at = "/blocks/0/options/value")
        // One formatter only
        assertInvalid(statWith("""{"PATH": "/n", "format": [{"type": "number"}]}"""), stat, at = "/blocks/0/options/value")
    }

    @Test
    fun `The formatters and the transforms of the schema are the fixed lists`() {
        val schema = ViewSchema.create(id = "test", blocks = emptyList())
        assertEquals(
            listOf("date", "duration", "number", "lookup", "threshold"),
            schema.path("\$defs").path("formatter").path("oneOf")
                .values().map { it.path("properties").path("type").path("const").asString() }
        )
        assertEquals(listOf("date", "duration", "number", "lookup", "threshold"), ViewFormatter.entries.map { it.key })
        assertEquals(
            listOf(
                "sort", "limit", "filter", "derive", "flatten", "pluck", "distinct", "reverse", "group-by", "bucket",
                "count", "sum", "min", "max", "avg", "first", "last", "aggregate",
            ),
            schema.path("\$defs").path("transform").path("oneOf")
                .values().map { it.path("properties").path("type").path("const").asString() }
        )
        assertEquals(listOf(
                "sort", "limit", "filter", "derive", "flatten", "pluck", "distinct", "reverse", "group-by", "bucket",
                "count", "sum", "min", "max", "avg", "first", "last", "aggregate",
            ), ViewTransform.entries.map { it.key })
    }

    @Test
    fun `A binding may carry an ordered list of transforms from the fixed list`() {
        assertValid(
            statWith(
                """
                    {"PATH": "/projects", "transforms": [
                        {"type": "group-by", "by": "/status"},
                        {"type": "sort", "by": "/key", "order": "desc"},
                        {"type": "sort"},
                        {"type": "limit", "count": 5},
                        {"type": "sum", "by": "/items/0/count"}
                    ]}
                """
            ),
            stat
        )
        assertValid(
            statWith("""{"PATH": "/projects", "transforms": [{"type": "count"}], "format": {"type": "number"}}"""),
            stat
        )
        // Unknown transform
        assertInvalid(
            statWith("""{"PATH": "/projects", "transforms": [{"type": "filter", "where": "a > 1"}]}"""),
            stat,
            at = "/blocks/0/options/value"
        )
        // Missing argument
        assertInvalid(
            statWith("""{"PATH": "/projects", "transforms": [{"type": "limit"}]}"""),
            stat,
            at = "/blocks/0/options/value"
        )
        assertInvalid(
            statWith("""{"PATH": "/projects", "transforms": [{"type": "group-by"}]}"""),
            stat,
            at = "/blocks/0/options/value"
        )
        // Unknown order
        assertInvalid(
            statWith("""{"PATH": "/projects", "transforms": [{"type": "sort", "order": "random"}]}"""),
            stat,
            at = "/blocks/0/options/value"
        )
    }

    @Test
    fun `A block repeats over an array given by a binding`() {
        assertValid(
            """
                {"version": 1, "blocks": [{
                    "type": "Stat",
                    "repeat": {"PATH": "/projects", "transforms": [{"type": "limit", "count": 3}]},
                    "options": {
                        "title": {"ITEM": "/name"},
                        "value": {"ITEM": "/branches", "transforms": [{"type": "count"}]}
                    }
                }]}
            """,
            stat
        )
        // The array to repeat over is never a literal
        assertInvalid(
            """{"version": 1, "blocks": [{"type": "Stat", "repeat": [1, 2], "options": {"value": 1}}]}""",
            stat,
            at = "/blocks/0/repeat"
        )
    }

    @Test
    fun `A block holds other blocks when its options say so`() {
        assertValid(
            """
                {"version": 1, "blocks": [{
                    "type": "Table",
                    "options": {
                        "rows": {"PATH": "/projects"},
                        "columns": [
                            {"title": "Project", "cell": {"type": "Stat", "options": {"value": {"ITEM": "/name"}}}}
                        ],
                        "footer": [
                            {"type": "Stat", "options": {"value": {"PATH": "/projects", "transforms": [{"type": "count"}]}}}
                        ]
                    }
                }]}
            """,
            stat, table
        )
        // A nested block is checked as any block
        assertInvalid(
            """
                {"version": 1, "blocks": [{
                    "type": "Table",
                    "options": {
                        "rows": {"PATH": "/projects"},
                        "columns": [{"title": "Project", "cell": {"type": "Unknown"}}]
                    }
                }]}
            """,
            stat, table,
            at = "/blocks/0/options/columns/0/cell/type"
        )
        // An array option is a binding, never a literal
        assertInvalid(
            """
                {"version": 1, "blocks": [{
                    "type": "Table",
                    "options": {"rows": [1, 2], "columns": []}
                }]}
            """,
            stat, table,
            at = "/blocks/0/options/rows"
        )
    }

    @Test
    fun `An option cannot be declared twice`() {
        assertFailsWith<IllegalStateException> {
            blockOptions {
                text("title", "Title")
                number("title", "Title again")
            }
        }
    }
}
