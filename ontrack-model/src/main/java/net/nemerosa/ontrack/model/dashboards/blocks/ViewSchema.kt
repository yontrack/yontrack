package net.nemerosa.ontrack.model.dashboards.blocks

import net.nemerosa.ontrack.json.asJson
import tools.jackson.databind.JsonNode

/**
 * The JSON schema of the _view_ of a widget definition: the shape of a view, the bindings, and
 * every block it is given.
 *
 * A view is `{"version": 1, "blocks": [...]}`, with an optional boolean `padding`, and a block is
 * `{"type": "<key>", "options": {...}, "repeat": <binding>}`. The exact shapes are written down in
 * `doc/dev-guide/ui/widget-blocks.md`, and are the contract between the backend, the frontend
 * renderer and whatever writes a view.
 *
 * This is pure: the registered blocks are given by the [BlockService], and the schema of a
 * running instance by the [ViewSchemaService].
 */
object ViewSchema {

    /**
     * Version of the shape of a view.
     */
    const val VERSION = 1

    /**
     * Key of the schema, on the Resources page.
     */
    const val KEY = "widget-view"

    const val TITLE = "Widget view"

    const val DESCRIPTION =
        "JSON schema for the view of a widget definition: its blocks, their options and the bindings to the result of the query"

    /** A JSON Pointer (RFC 6901) */
    const val DEF_POINTER = "pointer"

    /** A binding: how an option takes its value from the result of the query */
    const val DEF_BINDING = "binding"

    /** One of the formatters */
    const val DEF_FORMATTER = "formatter"

    /** One of the transforms */
    const val DEF_TRANSFORM = "transform"

    /** A literal string, or a binding */
    const val DEF_TEXT = "text"

    /** A literal number, or a binding */
    const val DEF_NUMBER = "number"

    /** A literal boolean, or a binding */
    const val DEF_BOOLEAN = "boolean"

    /** A literal string, number or boolean, or a binding */
    const val DEF_VALUE = "value"

    /** An array of the result of the query: a binding */
    const val DEF_ARRAY = "array"

    /** One block, of any registered type */
    const val DEF_BLOCK = "block"

    /** An ordered list of blocks */
    const val DEF_BLOCKS = "blocks"

    /**
     * Name of the definition of the block of a given key.
     */
    fun blockDef(key: String) = "block:$key"

    /**
     * Reference to a definition of the schema, for the `$ref` of an option.
     *
     * The name is escaped as a JSON Pointer token, since the key of a block may be a path.
     */
    fun ref(def: String) = "#/\$defs/" + def.replace("~", "~0").replace("/", "~1")

    /**
     * Creates the schema of the views made of some blocks.
     *
     * @param id `$id` of the schema
     * @param blocks Blocks a view may use
     */
    fun create(id: String, blocks: Collection<Block>): JsonNode {
        val sortedBlocks = blocks.sortedBy { it.key }
        sortedBlocks.groupBy { it.key }.forEach { (key, sameKey) ->
            if (sameKey.size > 1) {
                throw BlockKeyAlreadyDefinedException(key)
            }
        }
        val defs = linkedMapOf<String, Any>(
            DEF_POINTER to pointer(),
            DEF_BINDING to binding(),
            DEF_FORMATTER to mapOf(
                "description" to "How a value is displayed. One formatter, from a fixed list.",
                "oneOf" to ViewFormatter.entries.map { typed(it.key, it.description, it.properties, it.required) },
            ),
            DEF_TRANSFORM to mapOf(
                "description" to "One step changing an array, or reducing it to a number. From a fixed list.",
                "oneOf" to ViewTransform.entries.map { typed(it.key, it.description, it.properties, it.required) },
            ),
            DEF_TEXT to literalOrBinding("A text: a literal, or a binding", "string"),
            DEF_NUMBER to literalOrBinding("A number: a literal, or a binding", "number"),
            DEF_BOOLEAN to literalOrBinding("A boolean: a literal, or a binding", "boolean"),
            DEF_VALUE to literalOrBinding("A value: a literal, or a binding", "string", "number", "boolean"),
            DEF_ARRAY to mapOf(
                "description" to "An array taken from the result of the query: always a binding, never a literal",
                "\$ref" to ref(DEF_BINDING),
            ),
            DEF_BLOCKS to mapOf(
                "description" to "An ordered list of blocks",
                "type" to "array",
                "items" to mapOf("\$ref" to ref(DEF_BLOCK)),
            ),
            DEF_BLOCK to anyBlock(sortedBlocks),
        )
        sortedBlocks.forEach { block ->
            defs[blockDef(block.key)] = block(block)
        }
        return linkedMapOf(
            "\$schema" to "https://json-schema.org/draft/2020-12/schema",
            "\$id" to id,
            "title" to TITLE,
            "description" to DESCRIPTION,
            "type" to "object",
            "properties" to mapOf(
                "version" to mapOf(
                    "description" to "Version of the shape of the view",
                    "const" to VERSION,
                ),
                "padding" to mapOf(
                    "description" to "Is there some padding around the blocks? Yes by default. Set to false for a view which must reach the edges of the widget, like a single table.",
                    "type" to "boolean",
                ),
                "blocks" to mapOf(
                    "description" to "Blocks of the view, displayed in this order",
                    "\$ref" to ref(DEF_BLOCKS),
                ),
            ),
            "required" to listOf("version", "blocks"),
            "additionalProperties" to false,
            "\$defs" to defs,
        ).asJson()
    }

    private fun pointer() = mapOf(
        "description" to "A JSON Pointer (RFC 6901): empty for the whole value, or a sequence of /tokens, as in /projects/0/name",
        "type" to "string",
        "pattern" to "^(/([^/~]|~[01])*)*$",
    )

    private fun binding() = mapOf(
        "description" to "How an option takes its value from the result of the query. Nothing in it is evaluated.",
        "type" to "object",
        "properties" to mapOf(
            "\$path" to mapOf(
                "description" to "Pointer into the result of the query (its `data`)",
                "\$ref" to ref(DEF_POINTER),
            ),
            "\$item" to mapOf(
                "description" to "Pointer into the current item of the closest repeat",
                "\$ref" to ref(DEF_POINTER),
            ),
            "transforms" to mapOf(
                "description" to "Transforms applied to the array the pointer leads to, in this order",
                "type" to "array",
                "items" to mapOf("\$ref" to ref(DEF_TRANSFORM)),
            ),
            "format" to mapOf(
                "description" to "Formatter applied to the value, after the transforms",
                "\$ref" to ref(DEF_FORMATTER),
            ),
        ),
        "oneOf" to listOf(
            mapOf("required" to listOf("\$path")),
            mapOf("required" to listOf("\$item")),
        ),
        "additionalProperties" to false,
    )

    private fun literalOrBinding(description: String, vararg types: String) = mapOf(
        "description" to description,
        "anyOf" to listOf(
            mapOf("type" to if (types.size == 1) types.first() else types.toList()),
            mapOf("\$ref" to ref(DEF_BINDING)),
        ),
    )

    /**
     * An object identified by its `type`, as the formatters and the transforms are.
     */
    private fun typed(
        key: String,
        description: String,
        properties: Map<String, Any>,
        required: List<String>,
    ) = mapOf(
        "description" to description,
        "type" to "object",
        "properties" to mapOf("type" to mapOf("const" to key)) + properties,
        "required" to listOf("type") + required,
        "additionalProperties" to false,
    )

    /**
     * Any block: its `type` is one of the registered keys, and selects the schema it must follow.
     */
    private fun anyBlock(blocks: List<Block>): Map<String, Any> =
        if (blocks.isEmpty()) {
            mapOf(
                "description" to "One block of the view. No block is registered.",
                "not" to emptyMap<String, Any>(),
            )
        } else {
            mapOf(
                "description" to "One block of the view, of one of the registered types",
                "type" to "object",
                "properties" to mapOf(
                    "type" to mapOf(
                        "description" to "Key of the block",
                        "enum" to blocks.map { it.key },
                    ),
                ),
                "required" to listOf("type"),
                "allOf" to blocks.map { block ->
                    mapOf(
                        "if" to mapOf(
                            "properties" to mapOf("type" to mapOf("const" to block.key)),
                            "required" to listOf("type"),
                        ),
                        "then" to mapOf("\$ref" to ref(blockDef(block.key))),
                    )
                },
            )
        }

    private fun block(block: Block): Map<String, Any> = mapOf(
        "title" to block.name,
        "description" to block.description,
        "type" to "object",
        "properties" to mapOf(
            "type" to mapOf("const" to block.key),
            "options" to block.options.schema,
            "repeat" to mapOf(
                "description" to "The block is displayed once per item of this array, the item being what \$item reads",
                "\$ref" to ref(DEF_ARRAY),
            ),
        ),
        "required" to if (block.options.hasRequired) listOf("type", "options") else listOf("type"),
        "additionalProperties" to false,
    )

    internal fun pointerProperty(description: String): Map<String, Any> =
        mapOf("description" to description, "\$ref" to ref(DEF_POINTER))
}

/**
 * The formatters a binding may name: a fixed list.
 *
 * @property key `type` of the formatter in a binding
 */
enum class ViewFormatter(
    val key: String,
    val description: String,
    internal val properties: Map<String, Any> = emptyMap(),
    internal val required: List<String> = emptyList(),
) {

    DATE(
        key = "date",
        description = "Displays an ISO 8601 timestamp as a date",
        properties = mapOf(
            "style" to mapOf(
                "description" to "date: the day; time: the time of the day; datetime: both (default); relative: the time elapsed since, as in \"3 hours ago\"",
                "enum" to listOf("date", "time", "datetime", "relative"),
            ),
        ),
    ),

    DURATION(
        key = "duration",
        description = "Displays a number as a duration, as in \"2h 5m\"",
        properties = mapOf(
            "unit" to mapOf(
                "description" to "Unit of the number, seconds by default",
                "enum" to listOf("milliseconds", "seconds", "minutes", "hours", "days"),
            ),
        ),
    ),

    NUMBER(
        key = "number",
        description = "Displays a number with the separators of the locale",
        properties = mapOf(
            "decimals" to mapOf(
                "description" to "Number of decimals, as many as the number has by default",
                "type" to "integer",
                "minimum" to 0,
                "maximum" to 20,
            ),
            "unit" to mapOf(
                "description" to "Text displayed after the number, as in % or ms",
                "type" to "string",
            ),
        ),
    ),
}

/**
 * The transforms a binding may carry: a fixed list.
 *
 * @property key `type` of the transform in a binding
 */
enum class ViewTransform(
    val key: String,
    val description: String,
    internal val properties: Map<String, Any> = emptyMap(),
    internal val required: List<String> = emptyList(),
) {

    SORT(
        key = "sort",
        description = "Sorts the items of the array",
        properties = mapOf(
            "by" to ViewSchema.pointerProperty("Pointer, in each item, to the value to sort by; the item itself by default"),
            "order" to mapOf(
                "description" to "Ascending by default",
                "enum" to listOf("asc", "desc"),
            ),
        ),
    ),

    LIMIT(
        key = "limit",
        description = "Keeps the first items of the array",
        properties = mapOf(
            "count" to mapOf(
                "description" to "Number of items to keep",
                "type" to "integer",
                "minimum" to 0,
            ),
        ),
        required = listOf("count"),
    ),

    COUNT(
        key = "count",
        description = "Reduces the array to the number of its items. No transform follows it.",
    ),

    SUM(
        key = "sum",
        description = "Reduces the array to the sum of its items. No transform follows it.",
        properties = mapOf(
            "by" to ViewSchema.pointerProperty("Pointer, in each item, to the number to add; the item itself by default"),
        ),
    ),

    GROUP_BY(
        key = "group-by",
        description = "Groups the items of the array: the result is an array of {\"key\": <value>, \"items\": [...]}, in the order the values are met",
        properties = mapOf(
            "by" to ViewSchema.pointerProperty("Pointer, in each item, to the value to group by"),
        ),
        required = listOf("by"),
    ),
}

class BlockKeyAlreadyDefinedException(key: String) : IllegalStateException(
    "Several blocks are registered with the key $key."
)
