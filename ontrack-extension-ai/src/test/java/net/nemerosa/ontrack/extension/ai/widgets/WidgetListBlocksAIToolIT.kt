package net.nemerosa.ontrack.extension.ai.widgets

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.dashboards.blocks.BlockService
import net.nemerosa.ontrack.model.dashboards.blocks.ViewFormatter
import net.nemerosa.ontrack.model.dashboards.blocks.ViewTransform
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.test.assertTrue

/**
 * The catalogue of the blocks, over every block registered on the instance, stays well within the
 * size of a tool result (#2267): this fails long before a result is truncated.
 */
class WidgetListBlocksAIToolIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var tool: WidgetListBlocksAITool

    @Autowired
    private lateinit var blockService: BlockService

    /**
     * Budget of one result: a share of the default maximum size of a tool result, leaving room to grow.
     */
    private val budget = AIConfigProperties().toolResultMaxSize * SHARE / 100

    private fun advice(what: String, size: Int) =
        "$what is $size characters, over $SHARE% of the default tool-result-max-size ($budget characters): " +
                "shorten the descriptions, or split the shared definitions further."

    @Test
    fun `The index of the blocks stays within its budget`() {
        val size = tool.execute(emptyMap<String, Any>().asJson()).toString().length
        assertTrue(size <= budget, advice("The index of the blocks", size))
    }

    @Test
    fun `Each block, with the definitions it needs, stays within its budget`() {
        val blocks = blockService.findAll()
        assertTrue(blocks.isNotEmpty())
        blocks.forEach { block ->
            val size = tool.execute(mapOf("types" to listOf(block.key)).asJson()).toString().length
            assertTrue(size <= budget, advice("The block `${block.key}`", size))
        }
    }

    @Test
    fun `Each transform and each formatter, with the definitions it needs, stays within its budget`() {
        ViewTransform.entries.forEach { transform ->
            val size = tool.execute(mapOf("transforms" to listOf(transform.key)).asJson()).toString().length
            assertTrue(size <= budget, advice("The transform `${transform.key}`", size))
        }
        ViewFormatter.entries.forEach { formatter ->
            val size = tool.execute(mapOf("formatters" to listOf(formatter.key)).asJson()).toString().length
            assertTrue(size <= budget, advice("The formatter `${formatter.key}`", size))
        }
    }

    companion object {
        private const val SHARE = 50
    }
}
