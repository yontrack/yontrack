package net.nemerosa.ontrack.extension.ai.widgets

import net.nemerosa.ontrack.extension.ai.tool.AITool
import net.nemerosa.ontrack.extension.ai.tool.AIToolException
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.dashboards.blocks.BlockService
import net.nemerosa.ontrack.model.dashboards.blocks.ViewSchema
import net.nemerosa.ontrack.model.dashboards.blocks.ViewSchemaService
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode

/**
 * The catalogue of the blocks a view can be made of, from the registry ([BlockService]): each block
 * with its description and the schema of its options, and the shared definitions these schemas refer
 * to (bindings, formatters, transforms), from the [view schema][ViewSchemaService].
 */
@Component
class WidgetListBlocksAITool(
    private val blockService: BlockService,
    private val viewSchemaService: ViewSchemaService,
) : AITool {

    override val name = NAME

    override val description = """
        Lists the blocks a widget view can be made of on this Yontrack instance: each block gives its
        `key` (the `type` of the block in a view), its `name`, its `description` and the JSON schema of
        its `options`. Also gives the shape of the `view` itself, and the `definitions` the schemas of
        the options refer to by `${'$'}ref` - `#/${'$'}defs/text` is `definitions.text`: the bindings,
        the formatters and the transforms. An option referring to `block` or `blocks` holds one block,
        or a list of blocks, of the same shape as the blocks of the view. Call it before writing a view;
        give a `type` to get one block only.
    """.trimIndent()

    override val inputSchema: JsonNode = """
        {
            "type": "object",
            "properties": {
                "type": {
                    "type": "string",
                    "minLength": 1,
                    "description": "Key of the only block to return"
                }
            },
            "additionalProperties": false
        }
    """.parseAsJson()

    override fun execute(input: JsonNode): JsonNode {
        val type = input.path("type").takeIf { it.isString }?.asString()
        val blocks = if (type != null) {
            listOf(blockService.findByKey(type) ?: throw AIToolException("No block has the key `$type`."))
        } else {
            blockService.findAll()
        }
        val schema = viewSchemaService.getViewSchema()
        val definitions = linkedMapOf<String, JsonNode>()
        schema.path("\$defs").properties().forEach { (name, definition) ->
            // The blocks are given one by one, with their options
            if (name != ViewSchema.DEF_BLOCK && name != ViewSchema.DEF_BLOCKS && !name.startsWith("block:")) {
                definitions[name] = definition
            }
        }
        return mapOf(
            "view" to mapOf(
                "description" to schema.path("description"),
                "properties" to schema.path("properties"),
                "required" to schema.path("required"),
            ),
            "blocks" to blocks.map { block ->
                mapOf(
                    "key" to block.key,
                    "name" to block.name,
                    "description" to block.description,
                    "options" to block.options.schema,
                )
            },
            "definitions" to definitions,
        ).asJson()
    }

    companion object {
        const val NAME = "widget_list_blocks"
    }
}
