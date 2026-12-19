import {Bar, CartesianGrid, ComposedChart, Legend, Line, Tooltip, XAxis, YAxis} from "recharts";
import {chartAxisProps, chartGridProps, chartLegendProps, chartTooltipProps} from "@components/charts/chartTheme";
import ChartBlockFrame from "@components/dashboards/view/charts/ChartBlockFrame";
import {cartesianChartData} from "@components/dashboards/view/charts/chartData";

/**
 * What the `ChartLine` and the `ChartBar` blocks share: a chart with a category axis, and one
 * line or one bar per series.
 *
 * @param mark `line` or `bar`: what a series is drawn as
 * @param options Resolved options of the block: `data`, `category`, `series`, `height`
 */
export default function CartesianChartBlock({mark, options}) {
    const {data, category, series, height} = options
    const chart = cartesianChartData(data, category, series)
    return (
        <ChartBlockFrame testId={`block-chart-${mark}`} height={height} empty={chart.points.length === 0}>
            <ComposedChart data={chart.points} accessibilityLayer>
                <CartesianGrid strokeDasharray="3 3" {...chartGridProps}/>
                <XAxis dataKey="category" {...chartAxisProps}/>
                <YAxis {...chartAxisProps}/>
                <Tooltip {...chartTooltipProps}/>
                <Legend {...chartLegendProps}/>
                {
                    // Each series is a direct child of the chart, never under a Fragment nor behind
                    // a component of our own: recharts finds its series among the children, and
                    // does not look any further under React 19 (#2175)
                    chart.series.map(it =>
                        mark === 'bar'
                            ? <Bar key={it.key}
                                   dataKey={it.key}
                                   name={it.label}
                                   fill={it.color}
                                   // Drawn at once: a widget draws again each time its query is refreshed
                                   isAnimationActive={false}
                            />
                            : <Line key={it.key}
                                    type="monotone"
                                    connectNulls={true}
                                    dataKey={it.key}
                                    name={it.label}
                                    stroke={it.color}
                                    // Drawn at once: a widget draws again each time its query is refreshed
                                    isAnimationActive={false}
                            />
                    )
                }
            </ComposedChart>
        </ChartBlockFrame>
    )
}
