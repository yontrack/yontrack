package net.nemerosa.ontrack.json

import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.JsonNodeFactory
import tools.jackson.databind.node.ObjectNode

class ObjectBuilder(
    private val factory: JsonNodeFactory,
) : JsonBuilder<ObjectNode> {

    private val thisNode: ObjectNode = factory.objectNode()

    fun withNull(field: String): ObjectBuilder = with(field, factory.nullNode())

    fun with(field: String, value: Int): ObjectBuilder = with(field, factory.numberNode(value))

    fun with(field: String, value: Boolean): ObjectBuilder = with(field, factory.booleanNode(value))

    fun with(field: String, node: JsonNode?): ObjectBuilder {
        thisNode.set(field, node)
        return this
    }

    fun with(field: String, value: String?): ObjectBuilder = with(field, factory.textNode(value))

    override fun end(): ObjectNode = thisNode
}
