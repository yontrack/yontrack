import CartesianChartBlock from "@components/dashboards/view/charts/CartesianChartBlock";

/**
 * `ChartBar` block: a bar chart over the items of an array, one bar per series.
 */
export default function ChartBarBlock({options}) {
    return <CartesianChartBlock mark="bar" options={options}/>
}
