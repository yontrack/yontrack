package net.nemerosa.ontrack.model.support.tree

interface NodeVisitor<D> {

    fun start(node: Node<D>)

    fun end(node: Node<D>)

}
