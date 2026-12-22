package net.nemerosa.ontrack.model.dashboards.blocks

import com.networknt.schema.Error
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import net.nemerosa.ontrack.json.parseAsJson
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The first blocks: what a view may write for each of them.
 */
class CoreBlocksTest {

    private val blocks: List<Block> = listOf(StatBlock(), TextBlock(), ListBlock(), TableBlock(), EntityLinkBlock())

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
    fun `The keys of the first blocks`() {
        assertEquals(
            listOf("Stat", "Text", "List", "Table", "EntityLink"),
            blocks.map { it.key }
        )
        blocks.forEach {
            assertTrue(it.name.isNotBlank(), "Name of ${it.key}")
            assertTrue(it.description.isNotBlank(), "Description of ${it.key}")
        }
    }

    @Test
    fun `The blocks which set the current item say so`() {
        listOf(ListBlock(), TableBlock()).forEach {
            assertTrue("current item" in it.description, "${it.key} tells that it sets the current item")
        }
    }

    @Test
    fun `Stat - a value, with a title, a unit and a link`() {
        assertValid(
            """{"type": "Stat", "options": {"value": 12}}""",
            """{"type": "Stat", "options": {"value": "12"}}""",
            """{"type": "Stat", "options": {"title": "Projects", "value": {"PATH": "/projects", "transforms": [{"type": "count"}]}, "unit": "projects", "link": "/projects"}}""",
            """{"type": "Stat", "repeat": {"PATH": "/projects"}, "options": {"title": {"ITEM": "/name"}, "value": {"ITEM": "/stars"}, "unit": {"ITEM": "/unit"}, "link": {"ITEM": "/url"}}}""",
        )
        assertEquals(setOf("title", "value", "unit", "tone", "link"), StatBlock().options.names)
        // The value is required
        assertInvalid("""{"type": "Stat", "options": {"title": "Projects"}}""", at = "/blocks/0/options")
        assertInvalid("""{"type": "Stat"}""", at = "/blocks/0")
        // The link is a text
        assertInvalid("""{"type": "Stat", "options": {"value": 1, "link": 12}}""", at = "/blocks/0/options/link")
        // Nothing else
        assertInvalid("""{"type": "Stat", "options": {"value": 1, "label": "Projects"}}""", at = "/blocks/0/options")
    }

    @Test
    fun `Text - one value, or literals and bindings put end to end`() {
        assertValid(
            """{"type": "Text", "options": {"content": "Some text"}}""",
            """{"type": "Text", "options": {"content": {"PATH": "/title"}}}""",
            """{"type": "Text", "options": {"content": ["Last build: ", {"PATH": "/build/name"}, " (", 12, ")", true]}}""",
            """{"type": "Text", "options": {"content": []}}""",
        )
        assertEquals(setOf("content", "tone"), TextBlock().options.names)
        assertInvalid("""{"type": "Text", "options": {}}""", at = "/blocks/0/options")
        assertInvalid("""{"type": "Text"}""", at = "/blocks/0")
        // A part is a literal or a binding, never a block nor a list
        assertInvalid(
            """{"type": "Text", "options": {"content": ["Some text", {"type": "Text"}]}}""",
            at = "/blocks/0/options/content"
        )
        assertInvalid(
            """{"type": "Text", "options": {"content": ["Some text", ["nested"]]}}""",
            at = "/blocks/0/options/content"
        )
        assertInvalid(
            """{"type": "Text", "options": {"content": {"PATH": "no-slash"}}}""",
            at = "/blocks/0/options/content"
        )
    }

    @Test
    fun `List - an array and the blocks of each of its items`() {
        assertValid(
            """{"type": "List", "options": {"items": {"PATH": "/projects"}, "content": [{"type": "Text", "options": {"content": {"ITEM": "/name"}}}]}}""",
            // A list in a list
            """{"type": "List", "options": {"items": {"PATH": "/projects"}, "content": [
                {"type": "EntityLink", "options": {"kind": "PROJECT", "entity": {"ITEM": ""}}},
                {"type": "List", "options": {"items": {"ITEM": "/branches"}, "content": [{"type": "Stat", "options": {"value": {"ITEM": "/name"}}}]}}
            ]}}""",
        )
        assertEquals(setOf("items", "content", "tone"), ListBlock().options.names)
        // Both are required
        assertInvalid(
            """{"type": "List", "options": {"items": {"PATH": "/projects"}}}""",
            at = "/blocks/0/options"
        )
        assertInvalid(
            """{"type": "List", "options": {"content": []}}""",
            at = "/blocks/0/options"
        )
        // The items are always a binding
        assertInvalid(
            """{"type": "List", "options": {"items": "projects", "content": []}}""",
            at = "/blocks/0/options/items"
        )
        // The content is made of registered blocks
        assertInvalid(
            """{"type": "List", "options": {"items": {"PATH": "/projects"}, "content": [{"type": "Nope"}]}}""",
            at = "/blocks/0/options/content/0/type"
        )
    }

    @Test
    fun `Table - an array, and columns with a title and the block of their cells`() {
        assertValid(
            """{"type": "Table", "options": {"rows": {"PATH": "/projects", "transforms": [{"type": "sort", "by": "/name"}]}, "columns": [
                {"title": "Project", "cell": {"type": "EntityLink", "options": {"kind": "PROJECT", "entity": {"ITEM": ""}}}},
                {"title": {"PATH": "/title"}, "cell": {"type": "Stat", "options": {"value": {"ITEM": "/branches", "transforms": [{"type": "count"}]}}}}
            ]}}""",
        )
        assertEquals(setOf("rows", "columns"), TableBlock().options.names)
        assertInvalid(
            """{"type": "Table", "options": {"columns": []}}""",
            at = "/blocks/0/options"
        )
        assertInvalid(
            """{"type": "Table", "options": {"rows": {"PATH": "/projects"}}}""",
            at = "/blocks/0/options"
        )
        // A column needs its title and its cell
        assertInvalid(
            """{"type": "Table", "options": {"rows": {"PATH": "/projects"}, "columns": [{"title": "Project"}]}}""",
            at = "/blocks/0/options/columns/0"
        )
        assertInvalid(
            """{"type": "Table", "options": {"rows": {"PATH": "/projects"}, "columns": [{"cell": {"type": "Text", "options": {"content": "x"}}}]}}""",
            at = "/blocks/0/options/columns/0"
        )
        // A cell is one block, not a list
        assertInvalid(
            """{"type": "Table", "options": {"rows": {"PATH": "/projects"}, "columns": [{"title": "Project", "cell": []}]}}""",
            at = "/blocks/0/options/columns/0/cell"
        )
    }

    @Test
    fun `EntityLink - a kind of entity and the entity read in the result`() {
        assertValid(
            """{"type": "EntityLink", "options": {"kind": "PROJECT", "entity": {"PATH": "/project"}}}""",
            """{"type": "EntityLink", "options": {"kind": "BRANCH", "entity": {"PATH": "/branch"}}}""",
            """{"type": "EntityLink", "options": {"kind": "BUILD", "entity": {"PATH": "/build"}, "text": "Last build"}}""",
            """{"type": "EntityLink", "options": {"kind": "PROMOTION_LEVEL", "entity": {"ITEM": "/promotionLevel"}, "text": {"ITEM": "/name"}}}""",
            """{"type": "EntityLink", "options": {"kind": "VALIDATION_STAMP", "entity": {"ITEM": ""}}}""",
        )
        assertEquals(setOf("kind", "entity", "text"), EntityLinkBlock().options.names)
        assertEquals(
            listOf("PROJECT", "BRANCH", "BUILD", "PROMOTION_LEVEL", "VALIDATION_STAMP"),
            EntityLinkBlock.KINDS
        )
        // The kind is one of the list, and never a binding
        assertInvalid(
            """{"type": "EntityLink", "options": {"kind": "ACCOUNT", "entity": {"PATH": "/account"}}}""",
            at = "/blocks/0/options/kind"
        )
        assertInvalid(
            """{"type": "EntityLink", "options": {"kind": {"PATH": "/kind"}, "entity": {"PATH": "/project"}}}""",
            at = "/blocks/0/options/kind"
        )
        // The entity is always a binding
        assertInvalid(
            """{"type": "EntityLink", "options": {"kind": "PROJECT", "entity": "yontrack"}}""",
            at = "/blocks/0/options/entity"
        )
        assertInvalid(
            """{"type": "EntityLink", "options": {"kind": "PROJECT"}}""",
            at = "/blocks/0/options"
        )
        assertInvalid(
            """{"type": "EntityLink", "options": {"entity": {"PATH": "/project"}}}""",
            at = "/blocks/0/options"
        )
    }
}
