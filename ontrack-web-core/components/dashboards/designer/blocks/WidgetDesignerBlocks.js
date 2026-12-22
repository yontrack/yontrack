import {useState} from "react";
import {Alert, ConfigProvider, Space, Typography} from "antd";
import {parseViewText} from "@components/dashboards/designer/widgetDesignerModel";
import {getIn, movedPath, outlineOf} from "@components/dashboards/designer/blocks/viewEdit";
import BlocksOutline from "@components/dashboards/designer/blocks/BlocksOutline";
import DatasetForm from "@components/dashboards/designer/blocks/DatasetForm";
import BlockForm from "@components/dashboards/designer/blocks/BlockForm";

const pathKey = (path) => path.join(".")

/**
 * The *Blocks* tab of the designer: the view as an outline of its datasets and blocks, and the
 * form of the selected one, generated from the schema of the views.
 *
 * The text of the *View* tab stays the source of truth: the tab reads the view out of it, and a
 * change rewrites the whole view as JSON with a 2-space indent, keeping the order of the keys - so
 * that the *View* tab shows it, and Ace's undo takes it back. While the text is not JSON, the tab
 * shows the last view which was, read-only, under a notice.
 *
 * @param viewText Text of the view
 * @param onChange Called with the new text of the view
 * @param schema JSON schema of the views (`widgetViewSchema`), `null` while it loads
 * @param data Result of the query in the preview, what the values shown under the bindings come from
 * @param variables Sample values of the variables in the preview, by name
 * @param variableNames Names of the variables of the definition, for `$var`
 */
export default function WidgetDesignerBlocks({viewText, onChange, schema, data, variables, variableNames = []}) {

    const parsed = parseViewText(viewText)
    // The last text which was JSON, whose view is shown while the text is not
    const [lastText, setLastText] = useState(viewText)
    if (parsed.ok && viewText !== lastText) setLastText(viewText)
    const view = parsed.ok ? parsed.view : parseViewText(lastText).view
    const readOnly = !parsed.ok

    const [selected, setSelected] = useState(null)

    const outline = outlineOf(view)
    const nodes = [...outline.datasets, ...outline.blocks]
    const current = nodes.find(it => pathKey(it.path) === selected) ?? nodes[0] ?? null

    const update = (newView, select) => {
        if (readOnly) return
        onChange(JSON.stringify(newView, null, 2))
        if (select !== undefined) setSelected(select ? pathKey(select) : null)
    }

    // The selection follows an item of a list of objects - a column holding the selected cell
    const moved = (listPath, index, delta) => {
        if (current) setSelected(pathKey(movedPath(current.path, listPath, index, delta)))
    }

    const scopeContext = {data, variables: variables ?? {}}

    return (
        <Space orientation="vertical" style={{width: '100%'}} data-testid="widget-designer-blocks">
            {
                readOnly &&
                <Alert
                    type="warning"
                    showIcon={true}
                    title="The view in the View tab is not valid JSON. The Blocks tab is read-only until the JSON is fixed."
                    data-testid="widget-designer-blocks-invalid"
                />
            }
            {
                !schema &&
                <Typography.Text type="secondary">Loading the schema of the views…</Typography.Text>
            }
            {
                schema && view &&
                <ConfigProvider componentDisabled={readOnly}>
                    <div
                        style={{
                            display: 'grid',
                            gridTemplateColumns: 'minmax(10em, 14em) minmax(0, 1fr)',
                            gap: 12,
                            alignItems: 'start',
                        }}
                    >
                        <BlocksOutline
                            view={view}
                            outline={outline}
                            schema={schema}
                            selected={current ? pathKey(current.path) : null}
                            onSelect={path => setSelected(pathKey(path))}
                            onChange={update}
                            readOnly={readOnly}
                        />
                        <div data-testid="widget-designer-node-form" style={{minWidth: 0}}>
                            {
                                current?.path[0] === "datasets" &&
                                <DatasetForm
                                    key={pathKey(current.path)}
                                    view={view}
                                    name={current.path[1]}
                                    schema={schema}
                                    scopeContext={scopeContext}
                                    onChange={update}
                                    readOnly={readOnly}
                                />
                            }
                            {
                                current?.path[0] === "blocks" &&
                                <BlockForm
                                    key={pathKey(current.path)}
                                    view={view}
                                    path={current.path}
                                    block={getIn(view, current.path)}
                                    schema={schema}
                                    scopeContext={scopeContext}
                                    variableNames={variableNames}
                                    onChange={update}
                                    onSelect={path => setSelected(pathKey(path))}
                                    onMoved={moved}
                                    readOnly={readOnly}
                                />
                            }
                            {
                                !current &&
                                <Typography.Text type="secondary">
                                    The view has no dataset and no block yet: add one.
                                </Typography.Text>
                            }
                        </div>
                    </div>
                </ConfigProvider>
            }
        </Space>
    )
}
