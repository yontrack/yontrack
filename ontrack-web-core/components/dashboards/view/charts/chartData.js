import {readPointer} from "@components/dashboards/view/pointer";
import {displayText} from "@components/dashboards/view/bindings";
import {brand} from "@components/common/brand/Colors";

/**
 * What the chart blocks draw - see `doc/dev-guide/ui/widget-blocks.md`.
 *
 * A chart is given an array and **fields**: JSON Pointers read in each item of the array, the way
 * the `by` of a transform is. Nothing is computed here: counting, adding and grouping are the
 * transforms of the binding of the array.
 */

/**
 * Default height of a chart, in pixels.
 */
export const CHART_HEIGHT = 240

/**
 * Colours of the series, in their order: the series of the chart theme, which follow the theme.
 */
const SERIES_COLORS = [brand.series.lilac, brand.series.purple, brand.series.green]

/**
 * Colour of the series - or of the slice - at an index, the colours being used again in their
 * order once all are taken.
 *
 * @param index Index of the series
 * @param count Number of series when they are drawn **in a circle**, the last one beside the
 * first one: the last one then never takes the colour of the first one
 */
export function seriesColor(index, count) {
    const colors = SERIES_COLORS.length
    if (count > 1 && index === count - 1 && index % colors === 0) {
        return SERIES_COLORS[1]
    }
    return SERIES_COLORS[index % colors]
}

/**
 * A number to draw, or `undefined`: what a field leads to is whatever the result holds.
 */
const numberOf = (value) => (typeof value === 'number' && Number.isFinite(value)) ? value : undefined

const isObject = (value) => value !== null && typeof value === 'object' && !Array.isArray(value)

/**
 * Height of a chart: the one of its options when it is one, the default one otherwise.
 */
export function chartHeight(height) {
    const value = numberOf(height)
    return value !== undefined && value > 0 ? value : CHART_HEIGHT
}

/**
 * Data of a chart with a category axis.
 *
 * @param data Array of the chart: one item per category
 * @param category Pointer, in each item, to the category
 * @param series Series of the chart: `{field, label}`, the field being a pointer in each item
 * @returns `{points, series}`: the series which have a field, each with the `key` of its value
 * in a point, its `label` and its `color`, and one point per item, `{category, <key>: number}`.
 * Without any item or without any series, there is no point at all.
 */
export function cartesianChartData(data, category, series) {
    const drawn = (Array.isArray(series) ? series : [])
        .filter(it => isObject(it) && typeof it.field === 'string')
        .map((it, index) => ({
            key: `series-${index}`,
            field: it.field,
            // A series is found by its name in the legend: its field stands for a missing label
            label: displayText(it.label) || it.field,
            color: seriesColor(index),
        }))
    const items = Array.isArray(data) && drawn.length > 0 ? data : []
    const points = items.map(item => {
        const point = {category: displayText(readPointer(item, category))}
        drawn.forEach(it => {
            point[it.key] = numberOf(readPointer(item, it.field))
        })
        return point
    })
    return {points, series: drawn}
}

/**
 * Slices of a pie chart: one per item having a number above zero, with its `name`, its `value`
 * and its `color`.
 *
 * @param data Array of the chart: one item per slice
 * @param name Pointer, in each item, to the name of the slice
 * @param value Pointer, in each item, to the value of the slice
 */
export function pieChartSlices(data, name, value) {
    const slices = (Array.isArray(data) ? data : [])
        .map(item => ({
            name: displayText(readPointer(item, name)),
            value: numberOf(readPointer(item, value)),
        }))
        .filter(it => it.value !== undefined && it.value > 0)
    return slices.map((it, index) => ({...it, color: seriesColor(index, slices.length)}))
}
