package net.nemerosa.ontrack.model.dashboards.blocks

import org.springframework.stereotype.Component

/**
 * One row per item of an array, with columns made of a title and of the block of their cells.
 */
@Component
class TableBlock : AbstractBlock(
    key = "Table",
    name = "Table",
    description = "A table with one row per item of an array. A column has a title and the block shown in " +
            "its cells. Each row sets the current item for the blocks of its cells: in a cell, \$item reads " +
            "the item of the row.",
    options = blockOptions {
        array("rows", "Rows of the table: each one is the current item of the blocks of its cells", required = true)
        objects("columns", "Columns of the table, in their order", required = true) {
            text("title", "Title of the column. A binding is read outside the rows.", required = true)
            block("cell", "What a cell of the column shows, the row being its current item", required = true)
            tone(
                "tone",
                "Tone of the cells of the column. A binding is read in each row, where \$item reads the item of the row."
            )
        }
    },
)
