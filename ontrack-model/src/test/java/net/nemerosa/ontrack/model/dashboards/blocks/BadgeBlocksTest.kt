package net.nemerosa.ontrack.model.dashboards.blocks

import com.networknt.schema.Error
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import net.nemerosa.ontrack.json.parseAsJson
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The badge blocks: what a view may write for each of them.
 */
class BadgeBlocksTest {

    private val blocks: List<Block> = listOf(
        ListBlock(),
        TableBlock(),
        PromotionBadgeBlock(),
        ValidationBadgeBlock(),
    )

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
    fun `The keys of the badge blocks`() {
        assertEquals(listOf("PromotionBadge", "ValidationBadge"), blocks.drop(2).map { it.key })
        blocks.forEach {
            assertTrue(it.name.isNotBlank(), "Name of ${it.key}")
        }
    }

    @Test
    fun `The badge blocks say which fields the query must select`() {
        val promotion = PromotionBadgeBlock().description
        listOf("id", "name", "image", "promotionLevel").forEach {
            assertTrue(it in promotion, "PromotionBadge names $it")
        }
        val validation = ValidationBadgeBlock().description
        listOf("id", "name", "image", "validationStamp", "lastStatus { statusID { id name } }").forEach {
            assertTrue(it in validation, "ValidationBadge names $it")
        }
    }

    @Test
    fun `PromotionBadge - a promotion level, and the promotion run it links to`() {
        assertValid(
            """{"type": "PromotionBadge", "options": {"promotionLevel": {"PATH": "/promotionLevel"}}}""",
            """{"type": "PromotionBadge", "repeat": {"PATH": "/build/promotionRuns"}, "options": {"promotionLevel": {"ITEM": "/promotionLevel"}, "promotionRun": {"ITEM": ""}}}""",
            // In the cells of a table and in the items of a list
            """{"type": "Table", "options": {"rows": {"PATH": "/promotionRuns"}, "columns": [
                {"title": "Promotion", "cell": {"type": "PromotionBadge", "options": {"promotionLevel": {"ITEM": "/promotionLevel"}, "promotionRun": {"ITEM": ""}}}}
            ]}}""",
            """{"type": "List", "options": {"items": {"PATH": "/promotionLevels"}, "content": [
                {"type": "PromotionBadge", "options": {"promotionLevel": {"ITEM": ""}}}
            ]}}""",
        )
        assertEquals(setOf("promotionLevel", "promotionRun"), PromotionBadgeBlock().options.names)
        // The promotion level is required
        assertInvalid(
            """{"type": "PromotionBadge", "options": {"promotionRun": {"PATH": "/run"}}}""",
            at = "/blocks/0/options"
        )
        assertInvalid("""{"type": "PromotionBadge"}""", at = "/blocks/0")
        // Both are always bindings
        assertInvalid(
            """{"type": "PromotionBadge", "options": {"promotionLevel": "GOLD"}}""",
            at = "/blocks/0/options/promotionLevel"
        )
        assertInvalid(
            """{"type": "PromotionBadge", "options": {"promotionLevel": {"PATH": "/promotionLevel"}, "promotionRun": 12}}""",
            at = "/blocks/0/options/promotionRun"
        )
        // Nothing else
        assertInvalid(
            """{"type": "PromotionBadge", "options": {"promotionLevel": {"PATH": "/promotionLevel"}, "text": "Gold"}}""",
            at = "/blocks/0/options"
        )
    }

    @Test
    fun `ValidationBadge - a validation stamp, a status, and the validation run it links to`() {
        assertValid(
            """{"type": "ValidationBadge", "options": {"validationStamp": {"PATH": "/validationStamp"}}}""",
            """{"type": "ValidationBadge", "options": {"validationStamp": {"PATH": "/run/validationStamp"}, "status": {"PATH": "/run/lastStatus/statusID"}}}""",
            // In the cells of a table and in the items of a list
            """{"type": "Table", "options": {"rows": {"PATH": "/validationRuns"}, "columns": [
                {"title": "Validation", "cell": {"type": "ValidationBadge", "options": {"validationStamp": {"ITEM": "/validationStamp"}, "status": {"ITEM": "/lastStatus/statusID"}, "validationRun": {"ITEM": ""}}}}
            ]}}""",
            """{"type": "List", "options": {"items": {"PATH": "/validationRuns"}, "content": [
                {"type": "ValidationBadge", "options": {"validationStamp": {"ITEM": "/validationStamp"}, "status": {"ITEM": "/lastStatus/statusID"}, "validationRun": {"ITEM": ""}}}
            ]}}""",
        )
        assertEquals(
            setOf("validationStamp", "status", "validationRun"),
            ValidationBadgeBlock().options.names
        )
        // The validation stamp is required
        assertInvalid(
            """{"type": "ValidationBadge", "options": {"status": {"PATH": "/status"}}}""",
            at = "/blocks/0/options"
        )
        assertInvalid("""{"type": "ValidationBadge"}""", at = "/blocks/0")
        // All are always bindings
        assertInvalid(
            """{"type": "ValidationBadge", "options": {"validationStamp": "unit-tests"}}""",
            at = "/blocks/0/options/validationStamp"
        )
        assertInvalid(
            """{"type": "ValidationBadge", "options": {"validationStamp": {"PATH": "/vs"}, "status": "PASSED"}}""",
            at = "/blocks/0/options/status"
        )
        assertInvalid(
            """{"type": "ValidationBadge", "options": {"validationStamp": {"PATH": "/vs"}, "validationRun": 12}}""",
            at = "/blocks/0/options/validationRun"
        )
        // Nothing else
        assertInvalid(
            """{"type": "ValidationBadge", "options": {"validationStamp": {"PATH": "/vs"}, "text": "x"}}""",
            at = "/blocks/0/options"
        )
    }
}
