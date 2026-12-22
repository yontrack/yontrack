import {Alert} from "antd";
import PaddedContent from "@components/common/PaddedContent";
import {useMemo} from "react";
import {ViewData} from "@components/dashboards/view/ViewScope";
import {computeDatasets} from "@components/dashboards/view/bindings";
import {ViewBlocks} from "@components/dashboards/view/ViewBlocks";

/**
 * Version of the shape of a view: `ViewSchema.VERSION` on the backend.
 */
export const VIEW_VERSION = 1

const EMPTY = {}

/**
 * Padding around the blocks of a view, in pixels, unless the view says `"padding": false`.
 */
export const VIEW_PADDING = 16

/**
 * Displays the view of a widget definition over the result of its query: the blocks of the view,
 * in their order. See `doc/dev-guide/ui/widget-blocks.md`.
 *
 * It runs no query and knows nothing of dashboards: the configurable widget and the preview of the
 * designer give it what they have.
 *
 * It pads its blocks itself, unless the view says `"padding": false`: whatever holds it - the cell
 * of a dashboard, the card of the preview - adds no padding of its own, so that a view looks the
 * same in both, and a view made of a table can reach the edges as a built-in table widget does.
 *
 * It never fails on what it is given: a path which leads nowhere displays nothing, an unknown
 * block displays a placeholder, and a block which fails displays an error in its own place.
 *
 * @param view The view: `{version: 1, padding: true, datasets: {...}, blocks: [...]}`, `padding` and
 * `datasets` being optional
 * @param data The result of the query: the `data` of the GraphQL response
 * @param variables Values of the variables of the definition, by name: what `$var` reads
 */
export default function ViewRenderer({view, data, variables}) {
    const isView = view !== null && typeof view === 'object'
    // Computed once per result, in their order
    const datasets = useMemo(
        () => isView ? computeDatasets(view.datasets, data, variables ?? {}) : {},
        [isView, view, data, variables]
    )
    if (!isView) return null
    if (view.version !== VIEW_VERSION) {
        return (
            <PaddedContent padding={VIEW_PADDING}>
                <Alert
                    data-testid="view-version-unknown"
                    type="warning"
                    showIcon
                    title={`This view has the version ${JSON.stringify(view.version)}, which this version of Yontrack cannot display.`}
                />
            </PaddedContent>
        )
    }
    return (
        // Only an explicit `false` removes the padding: anything else is the default
        <div data-testid="view" style={{padding: view.padding === false ? 0 : VIEW_PADDING}}>
            <ViewData data={data} datasets={datasets} variables={variables ?? EMPTY}>
                <ViewBlocks blocks={view.blocks}/>
            </ViewData>
        </div>
    )
}
