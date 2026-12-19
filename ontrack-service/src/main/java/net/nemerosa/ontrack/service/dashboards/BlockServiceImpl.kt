package net.nemerosa.ontrack.service.dashboards

import net.nemerosa.ontrack.model.dashboards.blocks.Block
import net.nemerosa.ontrack.model.dashboards.blocks.BlockKeyAlreadyDefinedException
import net.nemerosa.ontrack.model.dashboards.blocks.BlockService
import org.springframework.stereotype.Service

/**
 * The registry is the list of the [Block] beans, as for the widgets: the blocks are the same on
 * every replica, and nothing is stored.
 */
@Service
class BlockServiceImpl(
    blocks: List<Block>,
) : BlockService {

    private val blocks: List<Block> = blocks.sortedBy { it.key }

    private val index: Map<String, Block> = blocks.groupBy { it.key }.mapValues { (key, sameKey) ->
        sameKey.singleOrNull() ?: throw BlockKeyAlreadyDefinedException(key)
    }

    override fun findAll(): List<Block> = blocks

    override fun findByKey(key: String): Block? = index[key]

}
