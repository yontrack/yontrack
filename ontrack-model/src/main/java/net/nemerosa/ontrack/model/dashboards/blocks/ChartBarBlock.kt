package net.nemerosa.ontrack.model.dashboards.blocks

import org.springframework.stereotype.Component

/**
 * A bar chart over the items of an array.
 */
@Component
class ChartBarBlock : AbstractBlock(
    key = "ChartBar",
    name = "Bar chart",
    description = "A bar chart over the items of an array, to compare a value between categories: one group " +
            "of bars per item, a field of the items for the category axis and one bar per series, each " +
            "reading a number in a field of the items. " + ChartOptions.DATA_NOTE,
    options = ChartOptions.cartesian(mark = "bar"),
)
