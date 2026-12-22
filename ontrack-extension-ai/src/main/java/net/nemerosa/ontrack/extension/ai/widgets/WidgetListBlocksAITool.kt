package net.nemerosa.ontrack.extension.ai.widgets

import net.nemerosa.ontrack.extension.ai.tool.AITool
import net.nemerosa.ontrack.extension.ai.tool.AIToolException
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.dashboards.blocks.BlockService
import net.nemerosa.ontrack.model.dashboards.blocks.ViewFormatter
import net.nemerosa.ontrack.model.dashboards.blocks.ViewSchema
import net.nemerosa.ontrack.model.dashboards.blocks.ViewTransform
import net.nemerosa.ontrack.model.dashboards.blocks.ViewSchemaService
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode

/**
 * The catalogue of the blocks a view can be made of, from the registry ([BlockService]), in two levels
 * so that it never outgrows a tool result (#2267):
 *
 * - without input, the _index_: each block with its key, name and description, each transform and
 *   each formatter with its key and description, the shape of the view itself and the shape of one
 *   block in it;
 * - with `types`, `transforms` and `formatters`, the given blocks with the schema of their options,
 *   the given transforms and formatters with the schema of their arguments, and the shared
 *   definitions of the [view schema][ViewSchemaService] these schemas - and the view itself, for its
 *   datasets - refer to, transitively (bindings, datasets, conditions, aggregations, tones).
 *
 * Neither the blocks nor the transforms and formatters are ever given as definitions: the binding
 * language alone is larger than a tool result (#2286), so each one is asked for by its key.
 */
@Component
class WidgetListBlocksAITool(
    private val blockService: BlockService,
    private val viewSchemaService: ViewSchemaService,
) : AITool {

    override val name = NAME

    override val description = """
        Lists the blocks a widget view can be made of on this Yontrack instance, and the transforms and
        formatters of its bindings. Call it first without input: it gives the index - for each block
        its `key` (the `type` of the block in a view), its `name` and its `description`, for each
        transform and each formatter its `key` and its `description` - and the shape of the `view`
        itself. Then call it with `types`, the keys of the blocks your view will use, and `transforms`
        and `formatters`, the keys of the ones your bindings will use, and only those: it gives the
        JSON schema of the `options` of the blocks and of the arguments of the transforms and
        formatters, and the `definitions` these schemas refer to by `${'$'}ref` - `#/${'$'}defs/text` is
        `definitions.text`: the bindings, the datasets, the conditions, the aggregations and the
        tones. The `transforms` and `format` of a binding take the transforms and formatters given
        apart. An option referring to `block` or `blocks` holds one block, or a list of blocks, of the
        same shape as the blocks of the view. Call it before writing a view.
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
                },
                "transforms": {
                    "type": "array",
                    "minItems": 1,
                    "items": {
                        "type": "string",
                        "minLength": 1
                    },
                    "description": "Keys of the transforms to describe, with their arguments"
                },
                "formatters": {
                    "type": "array",
                    "minItems": 1,
                    "items": {
                        "type": "string",
                        "minLength": 1
                    },
                    "description": "Keys of the formatters to describe, with their arguments"
                }
            },
            "additionalProperties": false
        }
    """.parseAsJson()

    override fun execute(input: JsonNode): JsonNode {
        val types = keys(input, "types", "blocks")
        val transforms = keys(input, "transforms", "transforms")
        val formatters = keys(input, "formatters", "formatters")
        val schema = viewSchemaService.getViewSchema()
        return if (types == null && transforms == null && formatters == null) {
            index(schema)
        } else {
            details(schema, types ?: emptyList(), transforms ?: emptyList(), formatters ?: emptyList())
        }
    }

    private fun keys(input: JsonNode, field: String, what: String): List<String>? {
        val node = input.path(field)
        return when {
            node.isMissingNode || node.isNull -> null
            node.isArray && node.all { it.isString } -> node.toList().map { it.asString() }
            else -> throw AIToolException("`$field` must be a list of keys of $what.")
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
        "transforms" to ViewTransform.entries.map { mapOf("key" to it.key, "description" to it.description) },
        "formatters" to ViewFormatter.entries.map { mapOf("key" to it.key, "description" to it.description) },
    ).asJson()

    private fun details(
        schema: JsonNode,
        types: List<String>,
        transformKeys: List<String>,
        formatterKeys: List<String>,
    ): JsonNode {
        val defs = schema.path("\$defs")
        val found = types.distinct().associateWith { blockService.findByKey(it) }
        val transforms = typed(defs.path(ViewSchema.DEF_TRANSFORM), transformKeys)
        val formatters = typed(defs.path(ViewSchema.DEF_FORMATTER), formatterKeys)
        val unknown = listOfNotNull(
            unknown("block", found.filterValues { it == null }.keys),
            unknown("transform", transforms.filterValues { it == null }.keys),
            unknown("formatter", formatters.filterValues { it == null }.keys),
        )
        if (unknown.isNotEmpty()) {
            throw AIToolException(unknown.joinToString(" "))
        }
        val blocks = found.values.filterNotNull()
        val definitions = linkedMapOf<String, JsonNode>()
        val pending = ArrayDeque<JsonNode>()
        // From the whole definition of each block, for its `repeat` as well as its options
        blocks.forEach { block -> pending.add(defs.path(ViewSchema.blockDef(block.key))) }
        // From the view itself, which the index gives: its `datasets`
        pending.add(schema.path("properties"))
        // From the arguments of the transforms and formatters
        (transforms.values + formatters.values).filterNotNull().forEach { pending.add(it) }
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
            "transforms" to described(transforms),
            "formatters" to described(formatters),
            "definitions" to definitions,
        ).asJson()
    }

    /**
     * The alternatives of a choice by type, `oneOf` in the schema, for some keys: `null` for a key
     * without any.
     */
    private fun typed(choice: JsonNode, keys: List<String>): Map<String, JsonNode?> {
        val alternatives = choice.path("oneOf").toList()
        return keys.distinct().associateWith { key ->
            alternatives.find { it.path("properties").path("type").path("const").asString("") == key }
        }
    }

    private fun described(found: Map<String, JsonNode?>) = found.mapNotNull { (key, schema) ->
        schema?.let {
            mapOf(
                "key" to key,
                "description" to it.path("description"),
                "schema" to it,
            )
        }
    }

    private fun unknown(what: String, keys: Set<String>) =
        if (keys.isEmpty()) null else "No $what has the key ${keys.joinToString(", ") { "`$it`" }}."

    /**
     * The blocks, the transforms and the formatters are given one by one: never as definitions.
     */
    private fun isShared(name: String) =
        name != ViewSchema.DEF_BLOCK && name != ViewSchema.DEF_BLOCKS && !name.startsWith("block:") &&
                name != ViewSchema.DEF_TRANSFORM && name != ViewSchema.DEF_FORMATTER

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
