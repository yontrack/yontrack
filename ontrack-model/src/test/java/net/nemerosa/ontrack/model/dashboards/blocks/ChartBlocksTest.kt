package net.nemerosa.ontrack.model.dashboards.blocks

import com.networknt.schema.Error
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import net.nemerosa.ontrack.json.parseAsJson
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The chart blocks: what a view may write for each of them.
 */
class ChartBlocksTest {

    private val blocks: List<Block> = listOf(ChartLineBlock(), ChartBarBlock(), ChartPieBlock())

    private val schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(
        ViewSchema.create(id = "https://yontrack.com/refs/schemas/test/widget-view", blocks = blocks)
    )

    /**
     * Validates a view made of some blocks. PATH and ITEM stand for the two binding keywords, which
     * Kotlin would read as templates.
     */
    private fun validate(vararg blocks: String): List<Error> {
        val view = """{"version": 1, "blocks": [${blocks.joinToString(",")}]}"""
            .replace("PATH", "\$path")
            .replace("ITEM", "\$item")
        return schema.validate(view.parseAsJson())
    }

    private fun assertValid(vararg blocks: String) {
        assertEquals(emptyList(), validate(*blocks))
    }

    private fun assertInvalid(block: String, at: String) {
        val errors = validate(block)
        assertTrue(errors.any { it.instanceLocation.toString() == at }, "Expected an error at $at, got $errors")
    }

    @Test
    fun `The keys of the chart blocks`() {
        assertEquals(
            listOf("ChartLine", "ChartBar", "ChartPie"),
            blocks.map { it.key }
        )
        blocks.forEach {
            assertTrue(it.name.isNotBlank(), "Name of ${it.key}")
            assertTrue(it.description.isNotBlank(), "Description of ${it.key}")
            // A chart reads fields in the items of its data, and holds no block
            assertFalse("current item" in it.description, "${it.key} does not set the current item")
        }
    }

    @Test
    fun `ChartLine and ChartBar - an array, the field of the categories and one or several series`() {
        listOf("ChartLine", "ChartBar").forEach { type ->
            assertValid(
                """{"type": "$type", "options": {"data": {"PATH": "/days"}, "category": "/day", "series": [{"field": "/builds", "label": "Builds"}]}}""",
                // Several series, a transformed array, a label read in the result, a height
                """{"type": "$type", "options": {
                    "data": {"PATH": "/builds", "transforms": [{"type": "group-by", "by": "/branch/name"}, {"type": "limit", "count": 10}]},
                    "category": "/key",
                    "series": [
                        {"field": "/count", "label": "Builds"},
                        {"field": "/stats/failed", "label": {"PATH": "/labels/failed"}}
                    ],
                    "height": 320
                }}""",
                // The item itself as the category
                """{"type": "$type", "repeat": {"PATH": "/projects"}, "options": {"data": {"ITEM": "/days"}, "category": "", "series": [{"field": "/builds", "label": "Builds"}]}}""",
            )
            // The data, the category and the series are required
            assertInvalid(
                """{"type": "$type", "options": {"category": "/day", "series": [{"field": "/builds", "label": "Builds"}]}}""",
                at = "/blocks/0/options"
            )
            assertInvalid(
                """{"type": "$type", "options": {"data": {"PATH": "/days"}, "series": [{"field": "/builds", "label": "Builds"}]}}""",
                at = "/blocks/0/options"
            )
            assertInvalid(
                """{"type": "$type", "options": {"data": {"PATH": "/days"}, "category": "/day"}}""",
                at = "/blocks/0/options"
            )
            assertInvalid("""{"type": "$type"}""", at = "/blocks/0")
            // At least one series
            assertInvalid(
                """{"type": "$type", "options": {"data": {"PATH": "/days"}, "category": "/day", "series": []}}""",
                at = "/blocks/0/options/series"
            )
            // A series needs its field and its label
            assertInvalid(
                """{"type": "$type", "options": {"data": {"PATH": "/days"}, "category": "/day", "series": [{"label": "Builds"}]}}""",
                at = "/blocks/0/options/series/0"
            )
            assertInvalid(
                """{"type": "$type", "options": {"data": {"PATH": "/days"}, "category": "/day", "series": [{"field": "/builds"}]}}""",
                at = "/blocks/0/options/series/0"
            )
            // The data is always a binding
            assertInvalid(
                """{"type": "$type", "options": {"data": "days", "category": "/day", "series": [{"field": "/builds", "label": "Builds"}]}}""",
                at = "/blocks/0/options/data"
            )
            // A field is a pointer in each item: neither a name, nor a binding
            assertInvalid(
                """{"type": "$type", "options": {"data": {"PATH": "/days"}, "category": "day", "series": [{"field": "/builds", "label": "Builds"}]}}""",
                at = "/blocks/0/options/category"
            )
            assertInvalid(
                """{"type": "$type", "options": {"data": {"PATH": "/days"}, "category": "/day", "series": [{"field": "builds", "label": "Builds"}]}}""",
                at = "/blocks/0/options/series/0/field"
            )
            assertInvalid(
                """{"type": "$type", "options": {"data": {"PATH": "/days"}, "category": "/day", "series": [{"field": {"ITEM": "/builds"}, "label": "Builds"}]}}""",
                at = "/blocks/0/options/series/0/field"
            )
            // Nothing else
            assertInvalid(
                """{"type": "$type", "options": {"data": {"PATH": "/days"}, "category": "/day", "series": [{"field": "/builds", "label": "Builds"}], "stacked": true}}""",
                at = "/blocks/0/options"
            )
        }
        assertEquals(setOf("data", "category", "series", "height"), ChartLineBlock().options.names)
        assertEquals(setOf("data", "category", "series", "height"), ChartBarBlock().options.names)
    }

    @Test
    fun `A series can never be read as a block held by the chart`() {
        // The renderer tells a held block by its shape: an object made of type, options and repeat only
        listOf(ChartLineBlock(), ChartBarBlock()).forEach { block ->
            val series = block.options.schema.path("properties").path("series").path("items")
            val required = series.path("required").values().map { it.asString() }
            assertTrue(
                required.any { it !in setOf("type", "options", "repeat") },
                "A series of ${block.key} always has a field a block does not have"
            )
        }
    }

    @Test
    fun `ChartPie - an array, the field of the names and the field of the values`() {
        assertValid(
            """{"type": "ChartPie", "options": {"data": {"PATH": "/statuses"}, "name": "/status", "value": "/count"}}""",
            """{"type": "ChartPie", "options": {"data": {"PATH": "/builds", "transforms": [{"type": "group-by", "by": "/status"}]}, "name": "/key", "value": "/items/0/weight", "height": 200}}""",
        )
        assertEquals(setOf("data", "name", "value", "height"), ChartPieBlock().options.names)
        // The three are required
        assertInvalid(
            """{"type": "ChartPie", "options": {"name": "/status", "value": "/count"}}""",
            at = "/blocks/0/options"
        )
        assertInvalid(
            """{"type": "ChartPie", "options": {"data": {"PATH": "/statuses"}, "value": "/count"}}""",
            at = "/blocks/0/options"
        )
        assertInvalid(
            """{"type": "ChartPie", "options": {"data": {"PATH": "/statuses"}, "name": "/status"}}""",
            at = "/blocks/0/options"
        )
        // The fields are pointers
        assertInvalid(
            """{"type": "ChartPie", "options": {"data": {"PATH": "/statuses"}, "name": "status", "value": "/count"}}""",
            at = "/blocks/0/options/name"
        )
        assertInvalid(
            """{"type": "ChartPie", "options": {"data": {"PATH": "/statuses"}, "name": "/status", "value": 12}}""",
            at = "/blocks/0/options/value"
        )
        // No series
        assertInvalid(
            """{"type": "ChartPie", "options": {"data": {"PATH": "/statuses"}, "name": "/status", "value": "/count", "series": []}}""",
            at = "/blocks/0/options"
        )
    }
}
