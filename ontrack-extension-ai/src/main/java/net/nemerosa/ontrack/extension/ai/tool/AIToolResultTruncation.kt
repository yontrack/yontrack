package net.nemerosa.ontrack.extension.ai.tool

import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.JsonNodeFactory
import tools.jackson.databind.node.ObjectNode

/**
 * Fits a JSON result of a tool into a maximum size, keeping it valid JSON - unlike the truncation of
 * last resort of [AIToolExecutor], which cuts the text.
 *
 * A result too large has its lists cut, all of them to the same number of items, the largest one
 * which fits. When even empty lists do not fit (a huge text), the result is given as the beginning of
 * its text. Either way, the result says it was truncated: `truncated` is `true`, and `truncation`
 * says how, for the model.
 */
object AIToolResultTruncation {

    /**
     * Room kept for the flags of a truncated result
     */
    private const val RESERVE = 400

    /**
     * Fits a [result] into [maxSize] characters, as serialized compactly.
     *
     * @param result Result of a tool
     * @param maxSize Maximum size of its text
     * @return The result itself when it fits, a truncated one, flagged, when not
     */
    fun truncate(result: JsonNode, maxSize: Int): JsonNode {
        val size = result.toString().length
        if (size <= maxSize) {
            return result
        }
        val budget = (maxSize - RESERVE).coerceAtLeast(0)
        val longest = longestList(result)
        // Largest number of items per list which fits
        var low = 0
        var high = longest - 1
        var best: JsonNode? = null
        var bestCount = -1
        while (low <= high) {
            val count = (low + high) / 2
            val trimmed = trim(result, count)
            if (trimmed.toString().length <= budget) {
                best = trimmed
                bestCount = count
                low = count + 1
            } else {
                high = count - 1
            }
        }
        return if (best != null && best.isObject) {
            flagged(
                "The result has $size characters, more than the $maxSize allowed: every list was cut to its " +
                        "first $bestCount item(s). Narrow the query - fewer fields, filters, a smaller page - to " +
                        "get the rest.",
            ).also { flagged ->
                best.properties().forEach { (name, value) -> flagged.set(name, value) }
            }
        } else {
            text(result.toString(), size, maxSize)
        }
    }

    private fun text(text: String, size: Int, maxSize: Int): JsonNode {
        var count = (maxSize - RESERVE).coerceAtLeast(0)
        while (true) {
            val node = flagged(
                "The result has $size characters, more than the $maxSize allowed: `partialResult` holds only " +
                        "the beginning of its text. Narrow the query - fewer fields, filters, a smaller page - " +
                        "to get a result which fits.",
            ).put("partialResult", text.take(count))
            val excess = node.toString().length - maxSize
            if (excess <= 0 || count == 0) {
                return node
            }
            count = (count - excess).coerceAtLeast(0)
        }
    }

    private fun flagged(message: String): ObjectNode =
        JsonNodeFactory.instance.objectNode()
            .put("truncated", true)
            .put("truncation", message)

    private fun longestList(node: JsonNode): Int =
        when {
            node.isArray -> maxOf(node.size(), node.values().maxOfOrNull { longestList(it) } ?: 0)
            node.isObject -> node.properties().maxOfOrNull { (_, value) -> longestList(value) } ?: 0
            else -> 0
        }

    private fun trim(node: JsonNode, count: Int): JsonNode =
        when {
            node.isArray -> JsonNodeFactory.instance.arrayNode().also { array ->
                node.values().take(count).forEach { array.add(trim(it, count)) }
            }

            node.isObject -> JsonNodeFactory.instance.objectNode().also { obj ->
                node.properties().forEach { (name, value) -> obj.set(name, trim(value, count)) }
            }

            else -> node
        }
}
