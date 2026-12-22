package net.nemerosa.ontrack.model.dashboards.blocks

import org.springframework.stereotype.Component

/**
 * One line per item of an array, each line being made of blocks.
 */
@Component
class ListBlock : AbstractBlock(
    key = "List",
    name = "List",
    description = "A list with one line per item of an array. Each line shows the blocks of the content, and " +
            "sets the current item for them: in the content, \$item reads the item of the line.",
    options = blockOptions {
        array("items", "Items of the list: each one is the current item of the blocks of its line", required = true)
        blocks("content", "Blocks shown in each line, one under the other", required = true)
        tone(
            "tone",
            "Tone of each line. A binding is read in each line, where \$item reads the item of the line."
        )
    },
)
