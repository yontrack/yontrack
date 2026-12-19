package net.nemerosa.ontrack.model.dashboards.blocks

/**
 * Registry of the [blocks][Block] contributed by Yontrack and its extensions.
 */
interface BlockService {

    /**
     * Gets the list of all registered blocks, sorted by key
     */
    fun findAll(): List<Block>

    /**
     * Gets a block by its key
     *
     * @return The block, `null` when no block is registered under this key
     */
    fun findByKey(key: String): Block?

}
