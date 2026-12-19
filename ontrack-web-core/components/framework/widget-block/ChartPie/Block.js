import {Cell, Legend, Pie, PieChart, Tooltip} from "recharts";
import {chartLegendProps, chartTooltipProps} from "@components/charts/chartTheme";
import ChartBlockFrame from "@components/dashboards/view/charts/ChartBlockFrame";
import {pieChartSlices} from "@components/dashboards/view/charts/chartData";

/**
 * `ChartPie` block: a pie chart over the items of an array, one slice per item.
 */
export default function ChartPieBlock({options}) {
    const {data, name, value, height} = options
    const slices = pieChartSlices(data, name, value)
    return (
        <ChartBlockFrame testId="block-chart-pie" height={height} empty={slices.length === 0}>
            <PieChart accessibilityLayer>
                <Pie
                    data={slices}
                    dataKey="value"
                    nameKey="name"
                    // Drawn at once: a widget draws again each time its query is refreshed
                    isAnimationActive={false}
                    // The slices are told apart by a gap of the colour of the page, not by colour alone
                    stroke="var(--ot-chart-tooltip-bg)"
                    label={{fill: 'var(--ot-chart-text)'}}
                >
                    {
                        // Each `Cell` is a direct child of the `Pie`, never under a Fragment (#2175)
                        slices.map((slice, index) => <Cell key={index} fill={slice.color}/>)
                    }
                </Pie>
                <Tooltip {...chartTooltipProps}/>
                <Legend {...chartLegendProps}/>
            </PieChart>
        </ChartBlockFrame>
    )
}
