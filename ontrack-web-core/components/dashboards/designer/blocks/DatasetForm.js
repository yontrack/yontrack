import {useState} from "react";
import {Space, Typography} from "antd";
import {renameDataset, scopeAt, setIn} from "@components/dashboards/designer/blocks/viewEdit";
import BindingEditor from "@components/dashboards/designer/blocks/BindingEditor";
import CommittedInput from "@components/dashboards/designer/blocks/CommittedInput";

const NAME_PATTERN = /^[A-Za-z_][A-Za-z0-9_-]*$/

/**
 * The form of a dataset of the view: its name, and the binding it is - `$path` or `$data`, its
 * transforms and its format - with the value it resolves to in the preview.
 *
 * Renaming a dataset does not change what reads it.
 *
 * @param view The view
 * @param name The name of the dataset
 * @param schema The schema of the views
 * @param scopeContext `{data, variables}` of the preview
 * @param onChange Called with the new view, and the path of the node to select then
 * @param readOnly If nothing can be changed
 */
export default function DatasetForm({view, name, schema, scopeContext, onChange, readOnly}) {

    const [error, setError] = useState(null)
    const dataset = view.datasets?.[name] ?? {}
    const path = ["datasets", name]

    const rename = (newName) => {
        if (!NAME_PATTERN.test(newName)) {
            setError("A name starts with a letter or _, followed by letters, digits, _ or -.")
        } else if (Object.prototype.hasOwnProperty.call(view.datasets ?? {}, newName)) {
            setError(`A dataset is already named ${newName}.`)
        } else {
            setError(null)
            onChange(renameDataset(view, name, newName), ["datasets", newName])
        }
    }

    return (
        <Space orientation="vertical" style={{width: '100%'}}>
            <div>
                <Typography.Title level={5} style={{margin: 0}}>
                    Dataset <Typography.Text code>{name}</Typography.Text>
                </Typography.Title>
                <Typography.Text type="secondary" style={{fontSize: 12}}>
                    Computed once, in the declared order, and read by the blocks
                    as <Typography.Text code>{`{"$data": "/${name}"}`}</Typography.Text>. It reads the result of
                    the query, or the datasets above it.
                </Typography.Text>
            </div>
            <Space orientation="vertical" size={2}>
                <Typography.Text type="secondary" style={{fontSize: 12}}>
                    <label htmlFor="widget-designer-dataset-name">Name</label>
                </Typography.Text>
                <CommittedInput
                    id="widget-designer-dataset-name"
                    size="small"
                    style={{width: '16em'}}
                    value={name}
                    status={error ? "error" : undefined}
                    onCommit={rename}
                    onUnchanged={() => setError(null)}
                />
                {
                    error &&
                    <Typography.Text type="danger" style={{fontSize: 12}} data-testid="widget-designer-dataset-name-error">
                        {error}
                    </Typography.Text>
                }
            </Space>
            <BindingEditor
                id="widget-designer-dataset-binding"
                binding={dataset}
                sources={["$path", "$data"]}
                schema={schema}
                scope={scopeAt(view, path, scopeContext)}
                readOnly={readOnly}
                onChange={changed => onChange(setIn(view, path, changed))}
            />
        </Space>
    )
}
