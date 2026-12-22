package net.nemerosa.ontrack.extension.ai.widgets

import net.nemerosa.ontrack.extension.ai.tool.AIToolException
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.dashboards.blocks.Block
import net.nemerosa.ontrack.model.dashboards.blocks.BlockService
import net.nemerosa.ontrack.model.dashboards.blocks.ListBlock
import net.nemerosa.ontrack.model.dashboards.blocks.StatBlock
import net.nemerosa.ontrack.model.dashboards.blocks.TextBlock
import net.nemerosa.ontrack.model.dashboards.blocks.ViewFormatter
import net.nemerosa.ontrack.model.dashboards.blocks.ViewSchema
import net.nemerosa.ontrack.model.dashboards.blocks.ViewTransform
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
        // `pointer` through the binding - the transforms and the formatters being asked for apart
        assertTrue(
            definitions.containsAll(listOf("text", "value", "array", "binding", "pointer")),
            "Definitions: $definitions"
        )
        assertFalse("number" in definitions, "Not used by Stat: $definitions")
        assertFalse(result.has("view"), "The view is given by the index")
    }

    @Test
    fun `With types, the definitions include the datasets of the view and the tones, never the transforms`() {
        // #2286: the index gives `datasets` as a reference, which the details must resolve
        val index = tool.execute(emptyMap<String, Any>().asJson())
        assertTrue(index.path("view").path("properties").has("datasets"), "The view has datasets")
        val result = tool.execute(mapOf("types" to listOf("Stat")).asJson())
        val definitions = result.path("definitions").propertyNames().toSet()
        assertTrue(definitions.containsAll(listOf("binding", "dataset", "tone")), "Definitions: $definitions")
        // Given one by one, as the blocks are (#2267)
        assertFalse("transform" in definitions, "Definitions: $definitions")
        assertFalse("formatter" in definitions, "Definitions: $definitions")
    }

    @Test
    fun `The index lists the transforms and the formatters, without their arguments`() {
        val index = tool.execute(emptyMap<String, Any>().asJson())
        val transforms = index.path("transforms").toList()
        assertEquals(ViewTransform.entries.map { it.key }, transforms.map { it.path("key").asString() })
        transforms.forEach {
            assertEquals(setOf("key", "description"), it.propertyNames().toSet())
            assertTrue(it.path("description").asString().isNotBlank())
        }
        assertEquals(
            ViewFormatter.entries.map { it.key },
            index.path("formatters").toList().map { it.path("key").asString() },
        )
    }

    @Test
    fun `With transforms and formatters, each one gives its schema and the definitions it needs`() {
        val result = tool.execute(
            mapOf("transforms" to listOf("filter", "bucket"), "formatters" to listOf("threshold")).asJson()
        )
        assertEquals(listOf("filter", "bucket"), result.path("transforms").toList().map { it.path("key").asString() })
        val bucket = result.path("transforms").toList()[1]
        assertTrue(bucket.path("schema").path("properties").has("unit"), "The arguments of bucket")
        assertEquals(listOf("threshold"), result.path("formatters").toList().map { it.path("key").asString() })
        val definitions = result.path("definitions").propertyNames().toSet()
        // `pointer` for the arguments, `aggregate` and `aggregation` for the bucket, `condition` through them
        assertTrue(
            definitions.containsAll(listOf("pointer", "aggregate", "aggregation", "condition")),
            "Definitions: $definitions"
        )
        assertTrue(result.path("blocks").isEmpty, "No block asked for")
    }

    @Test
    fun `Unknown transforms and formatters fail the call`() {
        val ex = assertThrows<AIToolException> {
            tool.execute(mapOf("transforms" to listOf("shuffle"), "formatters" to listOf("money")).asJson())
        }
        assertEquals("No transform has the key `shuffle`. No formatter has the key `money`.", ex.message)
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
