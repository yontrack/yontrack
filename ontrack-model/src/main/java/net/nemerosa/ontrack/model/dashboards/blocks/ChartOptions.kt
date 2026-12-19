package net.nemerosa.ontrack.model.dashboards.blocks

/**
 * What the chart blocks share in their options and in their descriptions.
 */
internal object ChartOptions {

    /**
     * What every chart says of its data: a chart computes nothing.
     */
    const val DATA_NOTE = "The chart computes nothing: counting, adding and grouping are the transforms of " +
            "the binding of its data. Without any item, an empty state is shown in place of the chart."

    /**
     * The array a chart draws, one item per point.
     */
    fun BlockOptionsBuilder.chartData(description: String) =
        array("data", description, required = true)

    /**
     * Height of the chart, its width being the one it is given.
     */
    fun BlockOptionsBuilder.chartHeight() =
        number("height", "Height of the chart, in pixels: 240 by default")

    /**
     * Options of the charts with a category axis and a value axis.
     *
     * @param mark What a series is drawn as: a line, a bar
     */
    fun cartesian(mark: String) = blockOptions {
        chartData("Points of the chart: one item per category, in the order of the axis")
        pointer(
            "category",
            "Field of the category axis: a pointer, in each item, to the text shown on the axis, as in /key",
            required = true,
        )
        objects("series", "Series of the chart: one $mark each", required = true, minItems = 1) {
            pointer(
                "field",
                "Field of the series: a pointer, in each item, to a number, as in /count. " +
                        "An item without a number has no value in the series.",
                required = true,
            )
            text("label", "Name of the series, in the legend and in the tooltip", required = true)
        }
        chartHeight()
    }
}
