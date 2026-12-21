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
 * The catalogue of the blocks a view can be made of, from the registry ([BlockService]), in two levels
 * so that it never outgrows a tool result (#2267):
 *
 * - without input, the _index_: each block with its key, name and description, the shape of the
 *   view itself and the shape of one block in it;
 * - with `types`, the given blocks with the schema of their options, and the shared definitions of
 *   the [view schema][ViewSchemaService] these schemas refer to, transitively (bindings, formatters,
 *   transforms) - never the definitions of the blocks themselves.
 */
@Component
class WidgetListBlocksAITool(
    private val blockService: BlockService,
    private val viewSchemaService: ViewSchemaService,
) : AITool {

    override val name = NAME

    override val description = """
        Lists the blocks a widget view can be made of on this Yontrack instance. Call it first without
        input: it gives the index of the blocks - for each one its `key` (the `type` of the block in a
        view), its `name` and its `description` - and the shape of the `view` itself. Then call it with
        `types`, the keys of the blocks your view will use, and only those: it gives the JSON schema of
        their `options`, and the `definitions` these schemas refer to by `${'$'}ref` -
        `#/${'$'}defs/text` is `definitions.text`: the bindings, the formatters and the transforms. An
        option referring to `block` or `blocks` holds one block, or a list of blocks, of the same shape
        as the blocks of the view. Call it before writing a view.
    """.trimIndent()

    override val inputSchema: JsonNode = """
        {
            "type": "object",
            "properties": {
                "types": {
                    "type": "array",
                    "minItems": 1,
                    "items": {
                        "type": "string",
                        "minLength": 1
                    },
                    "description": "Keys of the blocks to describe, with their options"
                }
            },
            "additionalProperties": false
        }
    """.parseAsJson()

    override fun execute(input: JsonNode): JsonNode {
        val typesNode = input.path("types")
        val types = when {
            typesNode.isMissingNode || typesNode.isNull -> null
            typesNode.isArray && typesNode.all { it.isString } -> typesNode.toList().map { it.asString() }
            else -> throw AIToolException("`types` must be a list of keys of blocks.")
        }
        val schema = viewSchemaService.getViewSchema()
        return if (types == null) {
            index(schema)
        } else {
            details(schema, types)
        }
    }

    private fun index(schema: JsonNode): JsonNode = mapOf(
        "view" to mapOf(
            "description" to schema.path("description"),
            "properties" to schema.path("properties"),
            "required" to schema.path("required"),
        ),
        "block" to mapOf(
            "description" to "Shape of each block of the view, and of the blocks the `block` and `blocks` options hold",
            "type" to "object",
            "properties" to mapOf(
                "type" to mapOf("description" to "Key of the block, from the index"),
                "options" to mapOf("description" to "Options of the block: their schema is given with `types`"),
                "repeat" to mapOf(
                    "description" to "Optional binding to an array: the block is displayed once per item, the " +
                            "item being what \$item reads. Its schema is `definitions.array`, given with `types`",
                ),
            ),
            "required" to listOf("type"),
        ),
        "blocks" to blockService.findAll().map { block ->
            mapOf(
                "key" to block.key,
                "name" to block.name,
                "description" to block.description,
            )
        },
    ).asJson()

    private fun details(schema: JsonNode, types: List<String>): JsonNode {
        val keys = types.distinct()
        val found = keys.associateWith { blockService.findByKey(it) }
        val unknown = found.filterValues { it == null }.keys
        if (unknown.isNotEmpty()) {
            throw AIToolException("No block has the key ${unknown.joinToString(", ") { "`$it`" }}.")
        }
        val blocks = found.values.filterNotNull()
        val defs = schema.path("\$defs")
        val definitions = linkedMapOf<String, JsonNode>()
        val pending = ArrayDeque<JsonNode>()
        // From the whole definition of each block, for its `repeat` as well as its options
        blocks.forEach { block -> pending.add(defs.path(ViewSchema.blockDef(block.key))) }
        while (pending.isNotEmpty()) {
            refs(pending.removeFirst()).forEach { name ->
                if (name !in definitions && isShared(name)) {
                    val definition = defs.path(name)
                    if (!definition.isMissingNode) {
                        definitions[name] = definition
                        pending.add(definition)
                    }
                }
            }
        }
        return mapOf(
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

    /**
     * The blocks are given one by one, with their options: never as definitions.
     */
    private fun isShared(name: String) =
        name != ViewSchema.DEF_BLOCK && name != ViewSchema.DEF_BLOCKS && !name.startsWith("block:")

    /**
     * Names of the definitions a schema refers to, at any depth.
     */
    private fun refs(node: JsonNode): Set<String> {
        val names = linkedSetOf<String>()
        fun walk(current: JsonNode) {
            if (current.isObject) {
                current.properties().forEach { (property, value) ->
                    if (property == "\$ref" && value.isString) {
                        value.asString().takeIf { it.startsWith(REF_PREFIX) }?.let { ref ->
                            names += ref.removePrefix(REF_PREFIX).replace("~1", "/").replace("~0", "~")
                        }
                    } else {
                        walk(value)
                    }
                }
            } else if (current.isArray) {
                current.forEach { walk(it) }
            }
        }
        walk(node)
        return names
    }

    companion object {
        const val NAME = "widget_list_blocks"
        private const val REF_PREFIX = "#/\$defs/"
    }
}
