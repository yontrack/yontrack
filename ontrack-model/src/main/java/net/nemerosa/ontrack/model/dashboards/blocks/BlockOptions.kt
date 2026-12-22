package net.nemerosa.ontrack.model.dashboards.blocks

import net.nemerosa.ontrack.json.asJson
import tools.jackson.databind.JsonNode

/**
 * The options a [Block] accepts: a JSON schema of type `object`, closed to any other property.
 *
 * It is declared with [blockOptions], whose functions refer to the shared definitions of the
 * [view schema][ViewSchema]: an option is a literal or a binding, and nothing else.
 */
class BlockOptions internal constructor(
    private val properties: Map<String, JsonNode>,
    private val required: List<String>,
) {

    /**
     * Names of the options
     */
    val names: Set<String> get() = properties.keys

    /**
     * Is any option required? The `options` of the block can be left out of a view when none is.
     */
    val hasRequired: Boolean get() = required.isNotEmpty()

    /**
     * JSON schema of the options. Its `$ref` are relative to the [view schema][ViewSchema], and it
     * is not a schema to use on its own.
     */
    val schema: JsonNode
        get() = mutableMapOf<String, Any>(
            "type" to "object",
            "properties" to properties,
        ).apply {
            if (required.isNotEmpty()) {
                put("required", required)
            }
            put("additionalProperties", false)
        }.asJson()

    companion object {
        /**
         * A block without any option.
         */
        val NONE = BlockOptions(emptyMap(), emptyList())
    }
}

/**
 * Declares the options of a [Block].
 *
 * ```kotlin
 * blockOptions {
 *     text("title", "Title of the stat")
 *     value("value", "Value to show", required = true)
 * }
 * ```
 */
fun blockOptions(init: BlockOptionsBuilder.() -> Unit): BlockOptions =
    BlockOptionsBuilder().apply(init).build()

/**
 * Functions declaring the options of a block. An option is optional unless said otherwise.
 */
class BlockOptionsBuilder internal constructor() {

    private val properties = linkedMapOf<String, JsonNode>()
    private val required = mutableListOf<String>()

    /**
     * A text: a literal string, or a binding.
     */
    fun text(name: String, description: String, required: Boolean = false) =
        ref(name, ViewSchema.DEF_TEXT, description, required)

    /**
     * A number: a literal number, or a binding.
     */
    fun number(name: String, description: String, required: Boolean = false) =
        ref(name, ViewSchema.DEF_NUMBER, description, required)

    /**
     * A boolean: a literal boolean, or a binding.
     */
    fun boolean(name: String, description: String, required: Boolean = false) =
        ref(name, ViewSchema.DEF_BOOLEAN, description, required)

    /**
     * Any scalar: a literal string, number or boolean, or a binding.
     */
    fun value(name: String, description: String, required: Boolean = false) =
        ref(name, ViewSchema.DEF_VALUE, description, required)

    /**
     * A tone: a literal one of [ViewSchema.TONES], or a binding - with a `threshold` or a `lookup`
     * formatter, typically. Never a free colour.
     */
    fun tone(name: String, description: String, required: Boolean = false) =
        ref(name, ViewSchema.DEF_TONE, description, required)

    /**
     * An array taken from the result of the query: always a binding, never a literal.
     */
    fun array(name: String, description: String, required: Boolean = false) =
        ref(name, ViewSchema.DEF_ARRAY, description, required)

    /**
     * A field of the items of an array option: a JSON Pointer read **in each item**, as the `by` of
     * a transform is. Always a literal, never a binding: the block reads it item by item, where an
     * `$item` binding would be read once, in the current item of the block.
     */
    fun pointer(name: String, description: String, required: Boolean = false) =
        ref(name, ViewSchema.DEF_POINTER, description, required)

    /**
     * One of some fixed values: always a literal, never a binding.
     */
    fun choice(name: String, description: String, values: List<String>, required: Boolean = false) {
        check(values.isNotEmpty()) { "The choice option $name needs at least one value." }
        schema(
            name,
            mapOf(
                "description" to description,
                "type" to "string",
                "enum" to values,
            ).asJson(),
            required
        )
    }

    /**
     * One nested block.
     */
    fun block(name: String, description: String, required: Boolean = false) =
        ref(name, ViewSchema.DEF_BLOCK, description, required)

    /**
     * An ordered list of nested blocks.
     */
    fun blocks(name: String, description: String, required: Boolean = false) =
        ref(name, ViewSchema.DEF_BLOCKS, description, required)

    /**
     * A literal list of objects, each with the options declared by [init]: the columns of a table,
     * the series of a chart...
     *
     * @param minItems How many objects the list needs at least; any number, none included, when not set
     */
    fun objects(
        name: String,
        description: String,
        required: Boolean = false,
        minItems: Int? = null,
        init: BlockOptionsBuilder.() -> Unit,
    ) {
        schema(
            name,
            mutableMapOf<String, Any>(
                "description" to description,
                "type" to "array",
                "items" to blockOptions(init).schema,
            ).apply {
                if (minItems != null) {
                    put("minItems", minItems)
                }
            }.asJson(),
            required
        )
    }

    /**
     * Any other JSON schema, for an option the other functions cannot declare. It may refer to the
     * shared definitions of the [view schema][ViewSchema] with [ViewSchema.ref].
     */
    fun schema(name: String, schema: JsonNode, required: Boolean = false) {
        check(name !in properties) { "The option $name is declared twice." }
        properties[name] = schema
        if (required) {
            this.required += name
        }
    }

    private fun ref(name: String, def: String, description: String, required: Boolean) {
        schema(
            name,
            mapOf(
                "description" to description,
                "\$ref" to ViewSchema.ref(def),
            ).asJson(),
            required
        )
    }

    internal fun build() = BlockOptions(properties.toMap(), required.toList())
}
