package net.nemerosa.ontrack.model.support.tree

interface NodeFactory<D> {

    fun leaf(data: D?): Node<D>

    fun node(data: D?, children: Collection<Node<D>>): Node<D>

}
