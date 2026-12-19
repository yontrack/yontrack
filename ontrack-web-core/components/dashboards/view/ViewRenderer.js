import {Alert} from "antd";
import {ViewData} from "@components/dashboards/view/ViewScope";
import {ViewBlocks} from "@components/dashboards/view/ViewBlocks";

/**
 * Version of the shape of a view: `ViewSchema.VERSION` on the backend.
 */
export const VIEW_VERSION = 1

/**
 * Displays the view of a widget definition over the result of its query: the blocks of the view,
 * in their order. See `doc/dev-guide/ui/widget-blocks.md`.
 *
 * It runs no query and knows nothing of dashboards: the configurable widget and the preview of the
 * designer give it what they have.
 *
 * It never fails on what it is given: a path which leads nowhere displays nothing, an unknown
 * block displays a placeholder, and a block which fails displays an error in its own place.
 *
 * @param view The view: `{version: 1, blocks: [...]}`
 * @param data The result of the query: the `data` of the GraphQL response
 */
export default function ViewRenderer({view, data}) {
    if (view === null || typeof view !== 'object') return null
    if (view.version !== VIEW_VERSION) {
        return (
            <Alert
                data-testid="view-version-unknown"
                type="warning"
                showIcon
                title={`This view has the version ${JSON.stringify(view.version)}, which this version of Yontrack cannot display.`}
            />
        )
    }
    return (
        <div data-testid="view">
            <ViewData data={data}>
                <ViewBlocks blocks={view.blocks}/>
            </ViewData>
        </div>
    )
}
