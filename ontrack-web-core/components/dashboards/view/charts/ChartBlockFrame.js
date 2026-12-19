import {Empty} from "antd";
import ChartContainer from "@components/charts/ChartContainer";
import {chartHeight} from "@components/dashboards/view/charts/chartData";

/**
 * Where a chart block draws: as wide as what holds it, and of a fixed height - a chart has no
 * height of its own. Without anything to draw, the empty state is displayed, never an empty chart.
 *
 * @param testId `data-testid` of the chart
 * @param height Height in pixels, as the options of the block give it
 * @param empty `true` when there is nothing to draw
 * @param children The chart: one recharts chart
 */
export default function ChartBlockFrame({testId, height, empty, children}) {
    if (empty) {
        return <Empty data-testid="block-chart-empty" image={Empty.PRESENTED_IMAGE_SIMPLE}/>
    }
    return (
        <div data-testid={testId} style={{width: '100%', height: chartHeight(height)}}>
            <ChartContainer>
                {children}
            </ChartContainer>
        </div>
    )
}
