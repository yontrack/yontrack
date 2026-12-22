package net.nemerosa.ontrack.model.support.tree

import com.fasterxml.jackson.annotation.JsonIgnore

class DefaultNode<D>(
    @get:JsonIgnore
    override val factory: NodeFactory<D>,
    override val data: D?,
    children: Collection<Node<D>> = emptyList(),
) : Node<D> {

    private val nodes: MutableList<Node<D>> = ArrayList(children)

    override val children: Iterable<Node<D>>
        get() = nodes

    override fun append(child: Node<D>): Node<D> {
        nodes.add(child)
        return this
    }

    override fun visit(nodeVisitor: NodeVisitor<D>) {
        nodeVisitor.start(this)
        for (child in nodes) {
            child.visit(nodeVisitor)
        }
        nodeVisitor.end(this)
    }

    @get:JsonIgnore
    override val isLeaf: Boolean
        get() = nodes.isEmpty()

    override fun transform(transformer: NodeTransformer<D>): Node<D> = transform(transformer, factory)

    override fun transform(transformer: NodeTransformer<D>, factory: NodeFactory<D>): Node<D> {
        val t: Node<D> = if (isLeaf) {
            factory.leaf(data)
        } else {
            val newKids = mutableListOf<Node<D>>()
            for (child in nodes) {
                val newKid = child.transform(transformer, factory)
                if (newKid.data == null) {
                    // If the returned transformed node does not contain
                    // any data, only its own children are added
                    newKids.addAll(newKid.children)
                } else {
                    newKids.add(newKid)
                }
            }
            factory.node(data, newKids)
        }
        return transformer.transform(t)
    }

}
