package net.nemerosa.ontrack.model.support.tree

fun interface NodeTransformer<D> {

    fun transform(node: Node<D>): Node<D>

}
