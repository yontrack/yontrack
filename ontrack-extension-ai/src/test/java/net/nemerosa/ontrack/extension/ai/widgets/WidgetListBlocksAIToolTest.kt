package net.nemerosa.ontrack.extension.ai.widgets

import net.nemerosa.ontrack.extension.ai.tool.AIToolException
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.dashboards.blocks.Block
import net.nemerosa.ontrack.model.dashboards.blocks.BlockService
import net.nemerosa.ontrack.model.dashboards.blocks.ListBlock
import net.nemerosa.ontrack.model.dashboards.blocks.StatBlock
import net.nemerosa.ontrack.model.dashboards.blocks.TextBlock
import net.nemerosa.ontrack.model.dashboards.blocks.ViewSchema
import net.nemerosa.ontrack.model.dashboards.blocks.ViewSchemaService
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WidgetListBlocksAIToolTest {

    private val blocks: List<Block> = listOf(StatBlock(), TextBlock(), ListBlock())

    private val blockService = mockk<BlockService> {
        every { findAll() } returns blocks
        every { findByKey(any()) } answers { blocks.find { block -> block.key == firstArg<String>() } }
    }

    private val viewSchemaService = mockk<ViewSchemaService> {
        every { getViewSchema() } returns ViewSchema.create("test", blocks)
    }

    private val tool = WidgetListBlocksAITool(blockService, viewSchemaService)

    @Test
    fun `Without input, the index gives each block without its options, and the shape of the view`() {
        val result = tool.execute(emptyMap<String, Any>().asJson())
        assertEquals(
            listOf("List", "Stat", "Text"),
            result.path("blocks").toList().map { it.path("key").asString() }.sorted(),
        )
        result.path("blocks").forEach { block ->
            assertEquals(setOf("key", "name", "description"), block.propertyNames().toSet())
            assertTrue(block.path("description").asString().isNotBlank())
        }
        assertFalse(result.has("definitions"), "No definitions in the index")
        assertTrue(result.path("view").path("properties").has("blocks"))
        assertTrue(result.path("block").path("properties").has("repeat"), "The shape of a block")
    }

    @Test
    fun `With types, each block gives its options and the definitions they need, transitively`() {
        val result = tool.execute(mapOf("types" to listOf("Stat")).asJson())
        val stat = result.path("blocks").single()
        assertEquals("Stat", stat.path("key").asString())
        assertTrue(stat.path("options").path("properties").has("value"))
        val definitions = result.path("definitions").propertyNames().toSet()
        // `text` and `value` from the options, `array` from `repeat`; `binding` through them, and
        // `pointer`, `transform` and `formatter` through the binding
        assertTrue(
            definitions.containsAll(listOf("text", "value", "array", "binding", "pointer", "transform", "formatter")),
            "Definitions: $definitions"
        )
        assertFalse("number" in definitions, "Not used by Stat: $definitions")
        assertFalse(result.has("view"), "The view is given by the index")
    }

    @Test
    fun `The definitions of several types are given once, and never the blocks`() {
        val result = tool.execute(mapOf("types" to listOf("Stat", "List")).asJson())
        assertEquals(listOf("Stat", "List"), result.path("blocks").toList().map { it.path("key").asString() })
        val definitions = result.path("definitions").propertyNames().toSet()
        assertTrue("text" in definitions, "Used by Stat: $definitions")
        assertTrue("array" in definitions, "Used by List: $definitions")
        assertFalse(definitions.any { it.startsWith("block") }, "Never the blocks: $definitions")
    }

    @Test
    fun `Unknown types fail the whole call, all of them named`() {
        val ex = assertThrows<AIToolException> {
            tool.execute(mapOf("types" to listOf("Stat", "NoSuch", "Other")).asJson())
        }
        assertEquals("No block has the key `NoSuch`, `Other`.", ex.message)
    }

    @Test
    fun `Types which are not a list of keys are refused`() {
        val ex = assertThrows<AIToolException> {
            tool.execute(mapOf("types" to "Stat").asJson())
        }
        assertEquals("`types` must be a list of keys of blocks.", ex.message)
    }

}
