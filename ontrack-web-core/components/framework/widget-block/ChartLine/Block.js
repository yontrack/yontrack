import CartesianChartBlock from "@components/dashboards/view/charts/CartesianChartBlock";

/**
 * `ChartLine` block: a line chart over the items of an array, one line per series.
 */
export default function ChartLineBlock({options}) {
    return <CartesianChartBlock mark="line" options={options}/>
}
