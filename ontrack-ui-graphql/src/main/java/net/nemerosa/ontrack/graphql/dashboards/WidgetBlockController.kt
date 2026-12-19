package net.nemerosa.ontrack.graphql.dashboards

import net.nemerosa.ontrack.model.dashboards.blocks.Block
import net.nemerosa.ontrack.model.dashboards.blocks.BlockService
import net.nemerosa.ontrack.model.dashboards.blocks.ViewSchemaService
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.stereotype.Controller
import tools.jackson.databind.JsonNode

/**
 * The blocks a view can be made of, and the JSON schema of the views.
 *
 * A block is `WidgetBlock` in the GraphQL schema, where a bare `Block` would say too little.
 */
@Controller
class WidgetBlockController(
    private val blockService: BlockService,
    private val viewSchemaService: ViewSchemaService,
) {

    @QueryMapping
    fun widgetBlocks(): List<WidgetBlock> = blockService.findAll().map { WidgetBlock(it) }

    @QueryMapping
    fun widgetViewSchema(): JsonNode = viewSchemaService.getViewSchema()

}

class WidgetBlock(block: Block) {
    val key: String = block.key
    val name: String = block.name
    val description: String = block.description
    val optionsSchema: JsonNode = block.options.schema
}
