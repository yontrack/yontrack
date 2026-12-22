import {useState} from "react";
import {Button, Dropdown, Input, InputNumber, Segmented, Select, Space, Switch, Typography} from "antd";
import {FaArrowDown, FaArrowUp, FaPlus, FaTimes} from "react-icons/fa";
import {isBinding, isBlock} from "@components/dashboards/view/bindings";
import {
    blockTypes,
    initialOption,
    LITERAL_OR_BINDING_KINDS,
    newBlock,
    newOptions,
    tones,
} from "@components/dashboards/designer/blocks/viewSchemaModel";
import BindingEditor from "@components/dashboards/designer/blocks/BindingEditor";
import PointerPicker from "@components/dashboards/designer/blocks/PointerPicker";
import {JsonField} from "@components/dashboards/designer/blocks/ArgumentFields";

const mono = {fontFamily: 'ui-monospace, Menlo, monospace', fontSize: 12.5}

const boxStyle = {
    border: '1px solid var(--ant-color-border-secondary, #e5e5e5)',
    borderRadius: 8,
    padding: '8px 10px',
}

const isObject = (value) => value !== null && typeof value === 'object' && !Array.isArray(value)

/**
 * Is a literal fit for the literal editor of a kind? A list of values - the content of a Text -
 * or any other object is not, and is edited as JSON.
 */
const isEditableLiteral = (kind, value) => value === undefined || (value !== null && typeof value !== 'object')

function LiteralInput({id, spec, value, onChange, schema}) {
    const optional = (changed) => onChange(!spec.required && (changed === "" || changed === null) ? undefined : changed)
    switch (spec.kind) {
        case "number":
            return <InputNumber id={id} data-testid={id} size="small" value={typeof value === 'number' ? value : null}
                                onChange={optional}/>
        case "boolean":
            return <Switch id={id} data-testid={id} size="small" checked={value === true} onChange={onChange}/>
        case "tone":
            return <Select
                id={id}
                data-testid={id}
                size="small"
                style={{minWidth: '9em'}}
                allowClear={!spec.required}
                value={value}
                options={tones(schema).map(it => ({value: it, label: it}))}
                onChange={tone => onChange(tone ?? undefined)}
            />
        case "value":
            return <Input
                id={id}
                data-testid={id}
                size="small"
                value={value === undefined ? "" : String(value)}
                onChange={e => {
                    const text = e.target.value
                    // A number stays a number as long as it reads as one
                    optional(typeof value === 'number' && text !== "" && !Number.isNaN(Number(text)) ? Number(text) : text)
                }}
            />
        default:
            return <Input id={id} data-testid={id} size="small" value={value ?? ""}
                          onChange={e => optional(e.target.value)}/>
    }
}

function BlockTypeMenu({id, schema, label, onPick, disabled}) {
    return (
        <Dropdown
            trigger={['click']}
            disabled={disabled}
            menu={{
                items: blockTypes(schema).map(type => ({
                    key: type.key,
                    label: <span data-testid={`${id}-${type.key}`} title={type.description}>{type.name}</span>,
                })),
                onClick: ({key}) => onPick(key),
            }}
        >
            <Button size="small" type="link" icon={<FaPlus aria-hidden={true}/>} data-testid={id} disabled={disabled}>
                {label}
            </Button>
        </Dropdown>
    )
}

function PointerField({id, value, onChange, sample, required}) {
    const [picking, setPicking] = useState(false)
    return (
        <Space orientation="vertical" size={2} style={{width: '100%'}}>
            <Space size={8}>
                <Input id={id} data-testid={`${id}-literal`} size="small" style={{...mono, width: '16em'}}
                       placeholder="/field" value={value ?? ""}
                       onChange={e => onChange(!required && e.target.value === "" ? undefined : e.target.value)}/>
                {
                    sample !== undefined &&
                    <Button size="small" aria-pressed={picking} type={picking ? "primary" : "default"}
                            data-testid={`${id}-pick`} onClick={() => setPicking(!picking)}>
                        Pick…
                    </Button>
                }
            </Space>
            {
                picking &&
                <PointerPicker id={`${id}-picker`} value={sample} selected={value} onPick={pointer => {
                    onChange(pointer)
                    setPicking(false)
                }}/>
            }
        </Space>
    )
}

/**
 * The field of one option of a block, generated from its schema (`optionKind`):
 *
 * * a text, a number, a boolean, a value or a tone switches between **Literal** and **Binding**;
 * * an array is a binding, a pointer - in each item - and a choice are literals;
 * * a block, or a list of blocks, is selected in the outline, and added or replaced here;
 * * a list of objects - the columns of a table, the series of a chart - is edited item by item,
 *   each with the fields of its own options;
 * * anything else is edited as JSON.
 *
 * @param id Prefix of the test IDs
 * @param spec The option (`blockOptionSpecs`)
 * @param value Its value, `undefined` for none
 * @param onChange Called with the new value, `undefined` to remove the option
 * @param path Path of the option in the view, for the blocks it holds
 * @param onSelect Called with the path of a block to select in the outline
 * @param schema The schema of the views
 * @param scope What a binding of the option reads in the preview
 * @param rowScope What it reads when the block reads it in each of its rows or lines: a tone - of a
 * List, of the columns of a Table - is read so, with the first row as the current item
 * @param onMoved Called with `(listPath, index, delta)` once an item of a list of objects was moved,
 * so that the selection follows it
 * @param sample An item of the array of the block, what its pointers are picked in
 * @param variableNames Names of the variables, for `$var`
 * @param readOnly If nothing can be changed
 */
export default function OptionField({
                                        id, spec, value, onChange, path, onSelect, onMoved, schema, scope,
                                        rowScope, sample, variableNames, readOnly
                                    }) {

    const literalOrBinding = LITERAL_OR_BINDING_KINDS.includes(spec.kind)
    const bound = isBinding(value)

    const bindingEditor = (binding) => (
        <BindingEditor
            id={`${id}-binding`}
            binding={binding}
            onChange={onChange}
            schema={schema}
            scope={spec.kind === "tone" && rowScope ? rowScope : scope}
            variableNames={variableNames}
            readOnly={readOnly}
        />
    )

    const body = () => {
        if (literalOrBinding) {
            if (bound) return bindingEditor(value)
            if (!isEditableLiteral(spec.kind, value)) {
                return <JsonField id={`${id}-literal`} value={value} onChange={onChange}/>
            }
            return <LiteralInput id={`${id}-literal`} spec={spec} value={value} onChange={onChange} schema={schema}/>
        }
        switch (spec.kind) {
            case "array":
            case "binding":
                if (bound) return bindingEditor(value)
                return <Button size="small" data-testid={`${id}-bind`} onClick={() => onChange({"$path": ""})}>
                    Bind to the result
                </Button>
            case "pointer":
                return <PointerField id={id} value={value} onChange={onChange} sample={sample} required={spec.required}/>
            case "choice":
                return <Select
                    id={`${id}-literal`}
                    data-testid={`${id}-literal`}
                    size="small"
                    style={{minWidth: '9em'}}
                    allowClear={!spec.required}
                    value={value}
                    options={(spec.choices ?? []).map(it => ({value: it, label: it}))}
                    onChange={choice => onChange(choice ?? undefined)}
                />
            case "block":
                return (
                    <Space size={8} wrap={true}>
                        {
                            isBlock(value) &&
                            <Button size="small" data-testid={`${id}-open`} onClick={() => onSelect(path)}>
                                {value.type}…
                            </Button>
                        }
                        <BlockTypeMenu
                            id={`${id}-set`}
                            schema={schema}
                            label={isBlock(value) ? "Replace" : "Set a block"}
                            disabled={readOnly}
                            onPick={type => {
                                onChange(newBlock(schema, type))
                                onSelect(path)
                            }}
                        />
                    </Space>
                )
            case "blocks": {
                const blocks = Array.isArray(value) ? value : []
                return (
                    <Space size={8} wrap={true}>
                        {blocks.map((block, index) => (
                            <Button key={index} size="small" data-testid={`${id}-${index}-open`}
                                    onClick={() => onSelect([...path, index])}>
                                {block?.type ?? "?"}…
                            </Button>
                        ))}
                        <BlockTypeMenu
                            id={`${id}-add`}
                            schema={schema}
                            label="Add a block"
                            disabled={readOnly}
                            onPick={type => {
                                onChange([...blocks, newBlock(schema, type)])
                                onSelect([...path, blocks.length])
                            }}
                        />
                    </Space>
                )
            }
            case "objects": {
                const items = Array.isArray(value) ? value : []
                const move = (index, delta) => {
                    const copy = [...items]
                    const [item] = copy.splice(index, 1)
                    copy.splice(index + delta, 0, item)
                    onChange(copy)
                    onMoved?.(path, index, delta)
                }
                return (
                    <Space orientation="vertical" style={{width: '100%'}}>
                        {items.map((item, index) => {
                            const object = isObject(item) ? item : {}
                            return (
                                <div key={index} style={boxStyle} data-testid={`${id}-${index}`}>
                                    <div style={{display: 'flex', alignItems: 'center', marginBottom: 4}}>
                                        <Typography.Text type="secondary" style={{fontSize: 12, flex: '1 1 auto'}}>
                                            {spec.name} {index + 1}
                                        </Typography.Text>
                                        <Button size="small" type="text" icon={<FaArrowUp aria-hidden={true}/>}
                                                title="Move up" aria-label="Move up" disabled={index === 0}
                                                data-testid={`${id}-${index}-up`} onClick={() => move(index, -1)}/>
                                        <Button size="small" type="text" icon={<FaArrowDown aria-hidden={true}/>}
                                                title="Move down" aria-label="Move down"
                                                disabled={index === items.length - 1}
                                                data-testid={`${id}-${index}-down`} onClick={() => move(index, 1)}/>
                                        <Button size="small" type="text" icon={<FaTimes aria-hidden={true}/>}
                                                title="Remove" aria-label="Remove"
                                                data-testid={`${id}-${index}-remove`}
                                                onClick={() => onChange(items.filter((_, i) => i !== index))}/>
                                    </div>
                                    <Space orientation="vertical" style={{width: '100%'}}>
                                        {(spec.items ?? []).map(itemSpec => (
                                            <OptionField
                                                key={itemSpec.name}
                                                id={`${id}-${index}-${itemSpec.name}`}
                                                spec={itemSpec}
                                                value={object[itemSpec.name]}
                                                path={[...path, index, itemSpec.name]}
                                                onSelect={onSelect}
                                                onMoved={onMoved}
                                                schema={schema}
                                                scope={scope}
                                                rowScope={rowScope}
                                                sample={sample}
                                                variableNames={variableNames}
                                                readOnly={readOnly}
                                                onChange={changed => {
                                                    const copy = {...object}
                                                    if (changed === undefined) delete copy[itemSpec.name]
                                                    else copy[itemSpec.name] = changed
                                                    onChange(items.map((it, i) => i === index ? copy : it))
                                                }}
                                            />
                                        ))}
                                    </Space>
                                </div>
                            )
                        })}
                        <Button size="small" type="link" icon={<FaPlus aria-hidden={true}/>}
                                data-testid={`${id}-add`}
                                onClick={() => onChange([...items, newOptions(schema, spec.items ?? [])])}>
                            Add
                        </Button>
                    </Space>
                )
            }
            default:
                return <JsonField id={`${id}-literal`} value={value} onChange={onChange}/>
        }
    }

    return (
        <div style={boxStyle} data-testid={id}>
            <div style={{display: 'flex', alignItems: 'center', gap: 8, marginBottom: 4}}>
                <Typography.Text strong>
                    <label htmlFor={`${id}-literal`}>{spec.name}</label>
                </Typography.Text>
                {spec.required && <Typography.Text type="danger" title="Required">*</Typography.Text>}
                <Typography.Text type="secondary" code style={{fontSize: 11}}>{spec.kind}</Typography.Text>
                {
                    literalOrBinding &&
                    <Segmented
                        size="small"
                        style={{marginLeft: 'auto'}}
                        data-testid={`${id}-mode`}
                        value={bound ? "Binding" : "Literal"}
                        options={["Literal", "Binding"]}
                        onChange={mode => onChange(mode === "Binding" ? {"$path": ""} : initialOption(schema, spec))}
                    />
                }
            </div>
            {
                spec.description &&
                <Typography.Paragraph type="secondary" style={{fontSize: 12, marginBottom: 6}}>
                    {spec.description}
                </Typography.Paragraph>
            }
            {body()}
        </div>
    )
}
