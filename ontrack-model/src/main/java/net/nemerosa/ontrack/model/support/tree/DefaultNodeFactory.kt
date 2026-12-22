package net.nemerosa.ontrack.model.support.tree

class DefaultNodeFactory<D> : NodeFactory<D> {

    override fun leaf(data: D?): Node<D> = DefaultNode(this, data)

    override fun node(data: D?, children: Collection<Node<D>>): Node<D> = DefaultNode(this, data, children)

}
