package net.nemerosa.ontrack.model.support.tree

interface Node<D> {

    val data: D?

    val factory: NodeFactory<D>

    fun transform(transformer: NodeTransformer<D>): Node<D>

    fun transform(transformer: NodeTransformer<D>, factory: NodeFactory<D>): Node<D>

    val isLeaf: Boolean

    val children: Iterable<Node<D>>

    fun append(child: Node<D>): Node<D>

    fun visit(nodeVisitor: NodeVisitor<D>)

}
