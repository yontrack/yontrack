package net.nemerosa.ontrack.graphql.dashboards

import net.nemerosa.ontrack.model.dashboards.blocks.AbstractBlock
import net.nemerosa.ontrack.model.dashboards.blocks.blockOptions
import org.springframework.stereotype.Component

/**
 * Test-only block: registered as any block is, by being a Spring component.
 */
@Component
class SampleTestBlock : AbstractBlock(
    key = KEY,
    name = "Sample",
    description = "Sample block, for the tests only",
    options = blockOptions {
        text("title", "Title of the sample")
        value("value", "Value of the sample", required = true)
        blocks("content", "Blocks under the sample")
    },
) {
    companion object {
        const val KEY = "test/Sample"
    }
}
