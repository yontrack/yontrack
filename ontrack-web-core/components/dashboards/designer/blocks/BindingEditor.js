import {useState} from "react";
import {AutoComplete, Button, Input, Segmented, Select, Space, Typography} from "antd";
import {resolveBinding} from "@components/dashboards/view/bindings";
import {formatterSpecs, newTyped} from "@components/dashboards/designer/blocks/viewSchemaModel";
import {removeIn, renameKey} from "@components/dashboards/designer/blocks/viewEdit";
import ArgumentFields from "@components/dashboards/designer/blocks/ArgumentFields";
import PointerPicker from "@components/dashboards/designer/blocks/PointerPicker";
import ResolvedValue from "@components/dashboards/designer/blocks/ResolvedValue";
import TransformList from "@components/dashboards/designer/blocks/TransformList";

export const BINDING_SOURCES = ["$path", "$data", "$item", "$var"]

const SOURCE_TITLES = {
    "$path": "A pointer in the result of the query",
    "$data": "A pointer in the datasets of the view, starting with the name of a dataset",
    "$item": "A pointer in the current item: the row of a table, the line of a list",
    "$var": "The value of a variable of the definition",
}

const mono = {fontFamily: 'ui-monospace, Menlo, monospace', fontSize: 12.5}

const has = (object, name) => Object.prototype.hasOwnProperty.call(object, name)

/**
 * The editor of a binding - or of a dataset, which is one: its source, its pointer - typed, or
 * picked in a tree of what the source reads in the preview - its transforms and its format, and
 * the value it resolves to in the preview.
 *
 * @param id Prefix of the test IDs
 * @param binding The binding
 * @param onChange Called with the new binding
 * @param sources The sources the binding may read: all of them for an option, `$path` and `$data`
 * for a dataset
 * @param schema The schema of the views
 * @param scope What the binding reads in the preview: `{data, item, datasets, variables}`
 * @param variableNames The names of the variables, for `$var`
 * @param readOnly If nothing can be changed
 */
export default function BindingEditor({id, binding, onChange, sources = BINDING_SOURCES, schema, scope, variableNames = [], readOnly}) {

    const [picking, setPicking] = useState(false)

    const source = BINDING_SOURCES.find(it => has(binding, it)) ?? sources[0]
    const reference = binding[source] ?? ""
    const transforms = Array.isArray(binding.transforms) ? binding.transforms : []
    const formatters = formatterSpecs(schema)
    const format = binding.format
    const formatSpec = formatters.find(it => it.type === format?.type)

    const changeSource = (newSource) => {
        const keepsReference = (newSource === "$var") === (source === "$var")
        const renamed = has(binding, source) ? renameKey(binding, source, newSource) : {[newSource]: "", ...binding}
        onChange({...renamed, [newSource]: keepsReference ? reference : ""})
    }

    const pickIn = {
        "$path": scope?.data,
        "$data": scope?.datasets,
        "$item": scope?.item,
    }[source]

    return (
        <Space orientation="vertical" size={4} style={{width: '100%'}} data-testid={`${id}`}>
            <Space size={8} wrap={true}>
                <Typography.Text type="secondary" style={{fontSize: 12, minWidth: '4em'}}>Source</Typography.Text>
                <Segmented
                    size="small"
                    data-testid={`${id}-source`}
                    value={source}
                    options={sources.map(it => ({value: it, label: <span title={SOURCE_TITLES[it]}>{it}</span>}))}
                    onChange={changeSource}
                />
            </Space>
            <Space size={8} wrap={true} style={{width: '100%'}}>
                {
                    source === "$var"
                        ? <>
                            <Typography.Text type="secondary" style={{fontSize: 12, minWidth: '4em'}}>
                                <label htmlFor={`${id}-variable`}>Variable</label>
                            </Typography.Text>
                            <AutoComplete
                                id={`${id}-variable`}
                                data-testid={`${id}-variable`}
                                style={{...mono, width: '16em'}}
                                value={reference}
                                options={variableNames.map(name => ({value: name}))}
                                onChange={value => onChange({...binding, "$var": value})}
                            />
                        </>
                        : <>
                            <Typography.Text type="secondary" style={{fontSize: 12, minWidth: '4em'}}>
                                <label htmlFor={`${id}-pointer`}>Pointer</label>
                            </Typography.Text>
                            <Input
                                id={`${id}-pointer`}
                                data-testid={`${id}-pointer`}
                                size="small"
                                style={{...mono, width: '16em'}}
                                placeholder={source === "$data" ? "/dataset/field" : "/field"}
                                value={reference}
                                onChange={e => onChange({...binding, [source]: e.target.value})}
                            />
                            <Button
                                size="small"
                                type={picking ? "primary" : "default"}
                                aria-pressed={picking}
                                data-testid={`${id}-pick`}
                                disabled={readOnly}
                                onClick={() => setPicking(!picking)}
                            >
                                Pick…
                            </Button>
                        </>
                }
            </Space>
            {
                picking && source !== "$var" && !readOnly &&
                <PointerPicker
                    id={`${id}-picker`}
                    value={pickIn}
                    selected={reference}
                    onPick={pointer => {
                        onChange({...binding, [source]: pointer})
                        setPicking(false)
                    }}
                />
            }
            <TransformList
                id={id}
                transforms={transforms}
                schema={schema}
                readOnly={readOnly}
                onChange={changed => onChange(changed.length > 0 ? {...binding, transforms: changed} : removeIn(binding, ["transforms"]))}
            />
            <Space size={8} wrap={true} align="start">
                <Typography.Text type="secondary" style={{fontSize: 12, minWidth: '4em'}}>Format</Typography.Text>
                <Select
                    size="small"
                    style={{minWidth: '9em'}}
                    data-testid={`${id}-format`}
                    aria-label="Format"
                    allowClear={true}
                    placeholder="None"
                    value={format?.type}
                    options={formatters.map(it => ({value: it.type, label: it.type, title: it.description}))}
                    onChange={type => onChange(type ? {...binding, format: newTyped(formatters, type)} : removeIn(binding, ["format"]))}
                />
                {
                    formatSpec && formatSpec.args.length > 0 &&
                    <ArgumentFields
                        id={`${id}-format`}
                        specs={formatSpec.args}
                        value={format}
                        onChange={changed => onChange({...binding, format: changed})}
                        schema={schema}
                    />
                }
            </Space>
            <ResolvedValue id={`${id}-resolved`} value={resolveBinding(binding, scope)}/>
        </Space>
    )
}
