package net.nemerosa.ontrack.model.dashboards.blocks

import net.nemerosa.ontrack.json.asJson
import tools.jackson.databind.JsonNode

/**
 * The JSON schema of the _view_ of a widget definition: the shape of a view, the bindings, and
 * every block it is given.
 *
 * A view is `{"version": 1, "blocks": [...]}`, with an optional boolean `padding` and optional
 * named `datasets`, and a block is `{"type": "<key>", "options": {...}, "repeat": <binding>}`. The exact shapes are written down in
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

    /** A condition on the items of an array, for a filter or an aggregation */
    const val DEF_CONDITION = "condition"

    /** One aggregation: a count, a sum, a min, a max or an average */
    const val DEF_AGGREGATION = "aggregation"

    /** Named aggregations, each one becoming a field */
    const val DEF_AGGREGATE = "aggregate"

    /** A named dataset of the view */
    const val DEF_DATASET = "dataset"

    /** A tone: a literal one of the [TONES], or a binding */
    const val DEF_TONE = "tone"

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
     * The tones a block may show a value in: never a free colour.
     */
    val TONES = listOf("success", "warning", "error", "info", "neutral")

    /**
     * The operators of a [condition][DEF_CONDITION].
     */
    val CONDITION_OPERATORS = listOf("eq", "ne", "lt", "le", "gt", "ge", "in", "contains", "exists", "missing")

    /**
     * Names an aggregation cannot take: the fields of a group.
     */
    val RESERVED_AGGREGATE_NAMES = listOf("key", "items")

    /**
     * A name of a dataset, or of a variable.
     */
    const val NAME_PATTERN = "^[A-Za-z_][A-Za-z0-9_-]*$"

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
                "description" to "One step changing an array, or reducing it to a number or to one object. From a fixed list.",
                "oneOf" to ViewTransform.entries.map { typed(it.key, it.description, it.properties, it.required) },
            ),
            DEF_CONDITION to condition(),
            DEF_AGGREGATION to mapOf(
                "description" to "One aggregation of the items of an array, optionally only of those matching a condition",
                "oneOf" to ViewAggregation.entries.map { typed(it.key, it.description, it.properties, emptyList()) },
            ),
            DEF_AGGREGATE to mapOf(
                "description" to "Named aggregations: each name becomes a field holding its value. key and items are not names.",
                "type" to "object",
                "minProperties" to 1,
                "propertyNames" to mapOf("not" to mapOf("enum" to RESERVED_AGGREGATE_NAMES)),
                "additionalProperties" to mapOf("\$ref" to ref(DEF_AGGREGATION)),
            ),
            DEF_DATASET to dataset(),
            DEF_TONE to mapOf(
                "description" to "A tone: one of ${TONES.joinToString()}, or a binding - with a threshold or a lookup formatter, typically",
                "anyOf" to listOf(
                    mapOf("enum" to TONES),
                    mapOf("\$ref" to ref(DEF_BINDING)),
                ),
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
                "datasets" to mapOf(
                    "description" to "Named datasets, computed once in this order: a binding reads one with \$data, and a dataset reads only the ones above it",
                    "type" to "object",
                    "propertyNames" to mapOf("pattern" to NAME_PATTERN),
                    "additionalProperties" to mapOf("\$ref" to ref(DEF_DATASET)),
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
            "\$data" to mapOf(
                "description" to "Pointer into the datasets of the view: its first token is the name of a dataset, as in /byDay/0/key",
                "\$ref" to ref(DEF_POINTER),
            ),
            "\$var" to variableName(),
        ) + transformsAndFormat(),
        "oneOf" to listOf("\$path", "\$item", "\$data", "\$var").map { mapOf("required" to listOf(it)) },
        "additionalProperties" to false,
    )

    private fun variableName() = mapOf(
        "description" to "Name of a variable of the definition: its value, as set where the widget is placed",
        "type" to "string",
        "pattern" to NAME_PATTERN,
    )

    private fun transformsAndFormat() = mapOf(
        "transforms" to mapOf(
            "description" to "Transforms applied to the array the pointer leads to, in this order",
            "type" to "array",
            "items" to mapOf("\$ref" to ref(DEF_TRANSFORM)),
        ),
        "format" to mapOf(
            "description" to "Formatter applied to the value, after the transforms",
            "\$ref" to ref(DEF_FORMATTER),
        ),
    )

    private fun dataset() = mapOf(
        "description" to "A dataset: what the result of the query, or a dataset above it, gives through some transforms. It never reads the current item.",
        "type" to "object",
        "properties" to mapOf(
            "\$path" to mapOf(
                "description" to "Pointer into the result of the query (its `data`)",
                "\$ref" to ref(DEF_POINTER),
            ),
            "\$data" to mapOf(
                "description" to "Pointer into the datasets declared above this one",
                "\$ref" to ref(DEF_POINTER),
            ),
        ) + transformsAndFormat(),
        "oneOf" to listOf("\$path", "\$data").map { mapOf("required" to listOf(it)) },
        "additionalProperties" to false,
    )

    private fun condition() = mapOf(
        "description" to "A condition on each item: the value at by, compared with value by op. exists and missing take no value.",
        "type" to "object",
        "properties" to conditionProperties(),
        "required" to listOf("by", "op"),
        "additionalProperties" to false,
    )

    internal fun conditionProperties(): Map<String, Any> = mapOf(
        "by" to pointerProperty("Pointer, in each item, to the value to compare"),
        "op" to mapOf(
            "description" to "eq, ne, lt, le, gt, ge compare; in: the value is one of a list; contains: a text contains the value; exists, missing: there is a value, or none",
            "enum" to CONDITION_OPERATORS,
        ),
        "value" to mapOf(
            "description" to "What the value is compared with: a literal, a list of literals for in, or a variable as {\"\$var\": \"name\"}",
            "anyOf" to listOf(
                mapOf("type" to listOf("string", "number", "boolean")),
                mapOf("type" to "array", "items" to mapOf("type" to listOf("string", "number", "boolean"))),
                mapOf(
                    "type" to "object",
                    "properties" to mapOf("\$var" to variableName()),
                    "required" to listOf("\$var"),
                    "additionalProperties" to false,
                ),
            ),
        ),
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
    val required: List<String> = emptyList(),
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

    LOOKUP(
        key = "lookup",
        description = "Replaces a value by the one its text is the key of, in values: a label, or a tone. Without a match, the default, or the value itself.",
        properties = mapOf(
            "values" to mapOf(
                "description" to "What each value becomes, by the value as a text, as in {\"FAILED\": \"error\"}",
                "type" to "object",
                "additionalProperties" to mapOf("type" to "string"),
            ),
            "default" to mapOf(
                "description" to "What a value without a match becomes; the value itself when not set",
                "type" to "string",
            ),
        ),
        required = listOf("values"),
    ),

    THRESHOLD(
        key = "threshold",
        description = "Gives a tone to a number: the tone of the step with the highest from which is not above it. Below every step, or for anything but a number, the default.",
        properties = mapOf(
            "steps" to mapOf(
                "description" to "Steps, in any order: from this number on, this tone",
                "type" to "array",
                "minItems" to 1,
                "items" to mapOf(
                    "type" to "object",
                    "properties" to mapOf(
                        "from" to mapOf("description" to "Lowest number of the step", "type" to "number"),
                        "tone" to mapOf("description" to "Tone of the step", "enum" to ViewSchema.TONES),
                    ),
                    "required" to listOf("from", "tone"),
                    "additionalProperties" to false,
                ),
            ),
            "default" to mapOf(
                "description" to "Tone below every step; no tone when not set",
                "enum" to ViewSchema.TONES,
            ),
        ),
        required = listOf("steps"),
    ),
}

/**
 * The transforms a binding may carry: a fixed list.
 *
 * @property key `type` of the transform in a binding
 * @property reducer What the transform reduces the array to, `null` when it gives an array
 */
enum class ViewTransform(
    val key: String,
    val description: String,
    internal val properties: Map<String, Any> = emptyMap(),
    val required: List<String> = emptyList(),
    val reducer: ViewTransformReducer? = null,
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

    FILTER(
        key = "filter",
        description = "Keeps the items matching a condition. Several filters in a row: the items matching all of them.",
        properties = ViewSchema.conditionProperties(),
        required = listOf("by", "op"),
    ),

    DERIVE(
        key = "derive",
        description = "Adds a field to each item - or to the one object a first, a last or an aggregate gave - computed from two operands by a fixed operation. Not an expression: an operand is a pointer in the item, or a literal number.",
        properties = mapOf(
            "name" to mapOf(
                "description" to "Name of the field to add",
                "type" to "string",
                "minLength" to 1,
            ),
            "op" to mapOf(
                "description" to "ratio: a / b; percent: a / b x 100; difference: a - b; between: the seconds from the timestamp a to the timestamp b. No value when an operand has none, or b is 0 for ratio and percent.",
                "enum" to listOf("ratio", "percent", "difference", "between"),
            ),
            "of" to mapOf(
                "description" to "The two operands a and b: each a pointer in the item, or a literal number",
                "type" to "array",
                "minItems" to 2,
                "maxItems" to 2,
                "items" to mapOf(
                    "anyOf" to listOf(
                        mapOf("\$ref" to ViewSchema.ref(ViewSchema.DEF_POINTER)),
                        mapOf("type" to "number"),
                    ),
                ),
            ),
        ),
        required = listOf("name", "op", "of"),
    ),

    FLATTEN(
        key = "flatten",
        description = "Joins the arrays found in each item into one array",
        properties = mapOf(
            "by" to ViewSchema.pointerProperty("Pointer, in each item, to its array"),
        ),
        required = listOf("by"),
    ),

    PLUCK(
        key = "pluck",
        description = "Replaces each item by one of its values",
        properties = mapOf(
            "by" to ViewSchema.pointerProperty("Pointer, in each item, to the value to keep"),
        ),
        required = listOf("by"),
    ),

    DISTINCT(
        key = "distinct",
        description = "Keeps the first item for each value",
        properties = mapOf(
            "by" to ViewSchema.pointerProperty("Pointer, in each item, to the value to compare; the whole item by default"),
        ),
    ),

    REVERSE(
        key = "reverse",
        description = "Reverses the order of the items",
    ),

    GROUP_BY(
        key = "group-by",
        description = "Groups the items of the array: the result is an array of {\"key\": <value>, \"items\": [...]}, in the order the values are met, with a field for each aggregation",
        properties = mapOf(
            "by" to ViewSchema.pointerProperty("Pointer, in each item, to the value to group by"),
            "aggregate" to aggregate("Aggregations of the items of each group"),
        ),
        required = listOf("by"),
    ),

    BUCKET(
        key = "bucket",
        description = "Groups the items by period of a timestamp: an array of {\"key\": <start of the period>, \"items\": [...]}, sorted by date, with the empty periods between the first and the last, and a field for each aggregation. The start of a period is an ISO date in the time zone of the reader; a week starts on Monday.",
        properties = mapOf(
            "by" to ViewSchema.pointerProperty("Pointer, in each item, to an ISO 8601 timestamp"),
            "unit" to mapOf(
                "description" to "Length of a period",
                "enum" to listOf("day", "week", "month"),
            ),
            "aggregate" to aggregate("Aggregations of the items of each period"),
        ),
        required = listOf("by", "unit"),
    ),

    COUNT(
        key = "count",
        description = "Reduces the array to the number of its items. No transform follows it.",
        properties = whereProperty(),
        reducer = ViewTransformReducer.NUMBER,
    ),

    SUM(
        key = "sum",
        description = "Reduces the array to the sum of its items. No transform follows it.",
        properties = mapOf(
            "by" to ViewSchema.pointerProperty("Pointer, in each item, to the number to add; the item itself by default"),
        ) + whereProperty(),
        reducer = ViewTransformReducer.NUMBER,
    ),

    MIN(
        key = "min",
        description = "Reduces the array to its lowest number, items without a number being skipped. No transform follows it.",
        properties = byAndWhere(),
        reducer = ViewTransformReducer.NUMBER,
    ),

    MAX(
        key = "max",
        description = "Reduces the array to its highest number, items without a number being skipped. No transform follows it.",
        properties = byAndWhere(),
        reducer = ViewTransformReducer.NUMBER,
    ),

    AVG(
        key = "avg",
        description = "Reduces the array to the average of its numbers, items without a number being skipped; no value for none. No transform follows it.",
        properties = byAndWhere(),
        reducer = ViewTransformReducer.NUMBER,
    ),

    FIRST(
        key = "first",
        description = "Reduces the array to its first item. Only a derive follows it.",
        reducer = ViewTransformReducer.OBJECT,
    ),

    LAST(
        key = "last",
        description = "Reduces the array to its last item. Only a derive follows it.",
        reducer = ViewTransformReducer.OBJECT,
    ),

    AGGREGATE(
        key = "aggregate",
        description = "Reduces the array to one object, with a field for each aggregation, as in {\"total\": 412, \"passed\": 360}. Only a derive follows it.",
        properties = mapOf(
            "aggregate" to aggregate("The aggregations, by the name of their field"),
        ),
        required = listOf("aggregate"),
        reducer = ViewTransformReducer.OBJECT,
    ),
}

/**
 * What a [reducing transform][ViewTransform.reducer] leaves.
 */
enum class ViewTransformReducer {
    /** A number: nothing follows it but a format */
    NUMBER,

    /** One object: only a `derive` follows it */
    OBJECT,
}

/**
 * The aggregations of an `aggregate`: a fixed list.
 */
enum class ViewAggregation(
    val key: String,
    val description: String,
    internal val properties: Map<String, Any>,
) {
    COUNT("count", "Number of the items", whereProperty()),
    SUM("sum", "Sum of the numbers of the items", byAndWhere()),
    MIN("min", "Lowest number of the items", byAndWhere()),
    MAX("max", "Highest number of the items", byAndWhere()),
    AVG("avg", "Average of the numbers of the items; no value for none", byAndWhere()),
}

private fun whereProperty(): Map<String, Any> = mapOf(
    "where" to mapOf(
        "description" to "Only the items matching this condition are counted",
        "\$ref" to ViewSchema.ref(ViewSchema.DEF_CONDITION),
    ),
)

private fun byAndWhere(): Map<String, Any> = mapOf(
    "by" to ViewSchema.pointerProperty("Pointer, in each item, to the number; the item itself by default"),
) + whereProperty()

private fun aggregate(description: String): Map<String, Any> = mapOf(
    "description" to description,
    "\$ref" to ViewSchema.ref(ViewSchema.DEF_AGGREGATE),
)

class BlockKeyAlreadyDefinedException(key: String) : IllegalStateException(
    "Several blocks are registered with the key $key."
)
