package net.nemerosa.ontrack.json

import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ArrayNode
import tools.jackson.databind.node.JsonNodeFactory

class ArrayBuilder(
    factory: JsonNodeFactory,
) : JsonBuilder<ArrayNode> {

    private val thisNode: ArrayNode = factory.arrayNode()

    fun with(node: JsonNode?): ArrayBuilder {
        thisNode.add(node)
        return this
    }

    override fun end(): ArrayNode = thisNode
}
