package net.nemerosa.ontrack.model.dashboards.blocks

abstract class AbstractBlock(
    override val key: String,
    override val name: String,
    override val description: String,
    override val options: BlockOptions,
) : Block
