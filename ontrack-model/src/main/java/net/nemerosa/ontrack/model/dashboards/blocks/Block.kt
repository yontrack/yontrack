package net.nemerosa.ontrack.model.dashboards.blocks

/**
 * A _block_ is one element of the view of a widget definition: a stat, a table, a chart, a text...
 *
 * This is the type of a block, registered by Yontrack or one of its extensions: any Spring
 * component implementing this interface is a block, as a
 * [Widget][net.nemerosa.ontrack.model.dashboards.widgets.Widget] is. A user chooses and configures
 * blocks in a view and never writes one.
 *
 * See `doc/dev-guide/ui/widget-blocks.md`.
 */
interface Block {

    /**
     * Unique key of the block: the `type` of the block in a view, and the path of its frontend
     * component.
     */
    val key: String

    /**
     * Display name of the block
     */
    val name: String

    /**
     * What the block displays, for whoever chooses it - a user or a model
     */
    val description: String

    /**
     * Options the block accepts, declared with [blockOptions].
     */
    val options: BlockOptions

}
