import {Alert, Space, Typography} from "antd";
import {isBinding, resolveBinding} from "@components/dashboards/view/bindings";
import {blockOptionSpecs, blockTypes} from "@components/dashboards/designer/blocks/viewSchemaModel";
import {removeIn, scopeAt, setIn} from "@components/dashboards/designer/blocks/viewEdit";
import OptionField from "@components/dashboards/designer/blocks/OptionField";

const REPEAT = {
    name: "repeat",
    description: "The block is displayed once per item of this array, the item being what $item reads",
    required: false,
    kind: "array",
}

/**
 * The form of a block of the view, generated from the schema of its options: one field per
 * option, and its repeat. A block which is not registered has no form.
 *
 * @param view The view
 * @param path Path of the block in the view
 * @param block The block
 * @param schema The schema of the views
 * @param scopeContext `{data, variables}` of the preview
 * @param variableNames Names of the variables, for `$var`
 * @param onChange Called with the new view, and the path of the node to select then
 * @param onSelect Called with the path of a block to select
 * @param onMoved Called with `(listPath, index, delta)` once an item of a list of objects was moved
 * @param readOnly If nothing can be changed
 */
export default function BlockForm({view, path, block, schema, scopeContext, variableNames, onChange, onSelect, onMoved, readOnly}) {

    const type = blockTypes(schema).find(it => it.key === block?.type)
    const specs = blockOptionSpecs(schema, block?.type)
    const options = block?.options ?? {}
    const scope = scopeAt(view, path, scopeContext)
    // What an option read in each row of the block reads - its tones
    const rowScope = scopeAt(view, path, scopeContext, {inRows: true})

    // An item of the array the block shows, what the pointers of its options are picked in
    const array = specs
        .filter(spec => spec.kind === "array" && isBinding(options[spec.name]))
        .map(spec => resolveBinding(options[spec.name], scope))
        .find(Array.isArray)
    const sample = array?.[0]

    const change = (optionPath, value) => onChange(
        value === undefined ? removeIn(view, optionPath) : setIn(view, optionPath, value)
    )

    const field = (spec, optionPath, value) => (
        <OptionField
            key={spec.name}
            id={`widget-designer-option-${spec.name}`}
            spec={spec}
            value={value}
            path={optionPath}
            onChange={changed => change(optionPath, changed)}
            onSelect={onSelect}
            onMoved={onMoved}
            schema={schema}
            scope={scope}
            rowScope={rowScope}
            sample={sample}
            variableNames={variableNames}
            readOnly={readOnly}
        />
    )

    return (
        <Space orientation="vertical" style={{width: '100%'}}>
            <div>
                <Typography.Title level={5} style={{margin: 0}}>
                    {type?.name ?? block?.type}
                    {
                        typeof options.title === 'string' && options.title &&
                        <Typography.Text type="secondary" style={{fontWeight: 'normal'}}> · {options.title}</Typography.Text>
                    }
                </Typography.Title>
                {
                    type?.description &&
                    <Typography.Text type="secondary" style={{fontSize: 12}}>{type.description}</Typography.Text>
                }
            </div>
            {
                !type &&
                <Alert type="warning" showIcon={true} title={`${block?.type} is not a registered block: edit it in the View tab.`}/>
            }
            {type && specs.map(spec => field(spec, [...path, "options", spec.name], options[spec.name]))}
            {type && field(REPEAT, [...path, "repeat"], block.repeat)}
        </Space>
    )
}
