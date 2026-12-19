package net.nemerosa.ontrack.model.dashboards.blocks

import net.nemerosa.ontrack.model.dashboards.blocks.ChartOptions.chartData
import net.nemerosa.ontrack.model.dashboards.blocks.ChartOptions.chartHeight
import org.springframework.stereotype.Component

/**
 * A pie chart over the items of an array.
 */
@Component
class ChartPieBlock : AbstractBlock(
    key = "ChartPie",
    name = "Pie chart",
    description = "A pie chart over the items of an array, for the parts of a whole: one slice per item, " +
            "a field of the items for its name and another one for its value, a number. Best with a few " +
            "slices. " + ChartOptions.DATA_NOTE,
    options = blockOptions {
        chartData("Slices of the pie: one item per slice")
        pointer("name", "Field of the name of a slice: a pointer, in each item, to a text, as in /key", required = true)
        pointer(
            "value",
            "Field of the value of a slice: a pointer, in each item, to a number, as in /count. " +
                    "An item without a number above zero has no slice.",
            required = true,
        )
        chartHeight()
    },
)
