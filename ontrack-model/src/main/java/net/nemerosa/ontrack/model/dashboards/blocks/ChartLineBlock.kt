package net.nemerosa.ontrack.model.dashboards.blocks

import org.springframework.stereotype.Component

/**
 * A line chart over the items of an array.
 */
@Component
class ChartLineBlock : AbstractBlock(
    key = "ChartLine",
    name = "Line chart",
    description = "A line chart over the items of an array, for a value which changes along an ordered axis " +
            "such as time: one point per item, a field of the items for the category axis and one line per " +
            "series, each reading a number in a field of the items. " + ChartOptions.DATA_NOTE,
    options = ChartOptions.cartesian(mark = "line"),
)
