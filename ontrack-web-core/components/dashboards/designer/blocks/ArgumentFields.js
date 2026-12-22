import {useState} from "react";
import {Button, Input, InputNumber, Select, Space, Switch, Typography} from "antd";
import {FaPlus, FaTimes} from "react-icons/fa";
import {
    aggregationSpecs,
    conditionSpecs,
    newArguments,
    newTyped,
} from "@components/dashboards/designer/blocks/viewSchemaModel";
import {renameKey} from "@components/dashboards/designer/blocks/viewEdit";
import CommittedInput from "@components/dashboards/designer/blocks/CommittedInput";

/**
 * The fields of the arguments of a transform, a formatter, an aggregation or a condition,
 * generated from their schema (`argumentKind` of `viewSchemaModel`): a new argument of a known kind
 * gets its field with no UI work, and an argument of an unknown kind is edited as JSON.
 */

const mono = {fontFamily: 'ui-monospace, Menlo, monospace', fontSize: 12.5}

const isObject = (value) => value !== null && typeof value === 'object' && !Array.isArray(value)

const without = (object, name) => {
    const copy = {}
    Object.keys(object).filter(it => it !== name).forEach(it => {
        copy[it] = object[it]
    })
    return copy
}

const literalText = (value) =>
    value === undefined || value === null ? "" : typeof value === 'string' ? value : JSON.stringify(value)

const VALUE_TYPES = [
    {value: "text", label: "Text"},
    {value: "number", label: "Number"},
    {value: "boolean", label: "Boolean"},
    {value: "list", label: "List of texts"},
    {value: "variable", label: "Variable"},
]

/**
 * Type of a condition value, `null` for no value.
 */
const valueType = (value) => {
    if (value === undefined || value === null) return null
    if (isObject(value) && typeof value.$var === 'string') return "variable"
    if (Array.isArray(value)) return "list"
    if (typeof value === 'number') return "number"
    if (typeof value === 'boolean') return "boolean"
    return "text"
}

/**
 * A condition value under another type, kept as far as it can be.
 */
const asType = (value, type) => {
    switch (type) {
        case "number": {
            const number = Number(value)
            return value !== undefined && value !== "" && Number.isFinite(number) ? number : undefined
        }
        case "boolean":
            return value === true || value === "true"
        case "list":
            return Array.isArray(value) ? value : value === undefined ? [] : [literalText(value)]
        case "variable":
            return {"$var": ""}
        default: {
            const text = Array.isArray(value) ? value.join(", ") : literalText(value)
            return text === "" ? undefined : text
        }
    }
}

/**
 * The value of a condition: of the type the author chooses - a text stays a text, even when it
 * reads as a number - or a variable.
 */
function ConditionValueField({id, value, onChange}) {
    // The type chosen while there is no value yet
    const [chosen, setChosen] = useState("text")
    const type = valueType(value) ?? chosen
    const input = () => {
        switch (type) {
            case "variable":
                return <Input size="small" style={{...mono, width: '10em'}} data-testid={id}
                              aria-label="Name of the variable" value={value?.$var ?? ""}
                              onChange={e => onChange({"$var": e.target.value})}/>
            case "number":
                return <InputNumber size="small" data-testid={id} aria-label="Value"
                                    value={typeof value === 'number' ? value : null}
                                    onChange={number => onChange(number ?? undefined)}/>
            case "boolean":
                return <Switch size="small" data-testid={id} aria-label="Value" checked={value === true}
                               onChange={onChange}/>
            case "list":
                return <Input size="small" style={{...mono, width: '12em'}} data-testid={id}
                              aria-label="Values, separated by commas" placeholder="A, B"
                              value={Array.isArray(value) ? value.join(", ") : ""}
                              onChange={e => onChange(e.target.value.split(",").map(it => it.trim()).filter(it => it !== ""))}/>
            default:
                return <Input size="small" style={{...mono, width: '10em'}} data-testid={id} aria-label="Value"
                              value={literalText(value)}
                              onChange={e => onChange(e.target.value === "" ? undefined : e.target.value)}/>
        }
    }
    return (
        <Space size={4}>
            <Select
                size="small"
                style={{width: '8em'}}
                data-testid={`${id}-type`}
                aria-label="Type of the value"
                value={type}
                options={VALUE_TYPES}
                onChange={newType => {
                    setChosen(newType)
                    onChange(asType(value, newType))
                }}
            />
            {input()}
        </Space>
    )
}

function OperandsField({id, value, onChange}) {
    const operands = Array.isArray(value) ? value : ["", ""]
    const operand = (text) => text !== "" && !text.startsWith("/") && !Number.isNaN(Number(text)) ? Number(text) : text
    return (
        <Space size={4}>
            {[0, 1].map(index => (
                <Input
                    key={index}
                    size="small"
                    style={{...mono, width: '8em'}}
                    data-testid={`${id}-${index}`}
                    aria-label={index === 0 ? "First operand" : "Second operand"}
                    placeholder="/field or 100"
                    value={literalText(operands[index])}
                    onChange={e => {
                        const copy = [...operands]
                        copy[index] = operand(e.target.value)
                        onChange(copy)
                    }}
                />
            ))}
        </Space>
    )
}

/**
 * A value edited as JSON, committed when the field is left.
 */
export function JsonField({id, value, onChange}) {
    const [error, setError] = useState(null)
    return (
        <Space orientation="vertical" size={2} style={{width: '100%'}}>
            <CommittedInput
                id={id}
                size="small"
                style={mono}
                value={value === undefined ? "" : JSON.stringify(value)}
                onCommit={text => {
                    if (text.trim() === "") {
                        setError(null)
                        onChange(undefined)
                        return
                    }
                    try {
                        onChange(JSON.parse(text))
                        setError(null)
                    } catch (e) {
                        setError("Not JSON")
                    }
                }}
            />
            {error && <Typography.Text type="danger" style={{fontSize: 12}}>{error}</Typography.Text>}
        </Space>
    )
}

function MapField({id, value, onChange}) {
    const map = isObject(value) ? value : {}
    const keys = Object.keys(map)
    return (
        <Space orientation="vertical" size={2}>
            {keys.map((key, index) => (
                <Space key={key} size={4}>
                    <CommittedInput
                        id={`${id}-${index}-key`}
                        size="small"
                        style={{...mono, width: '8em'}}
                        aria-label="Value to replace"
                        value={key}
                        onCommit={text => {
                            if (!text || keys.includes(text)) return false
                            onChange(renameKey(map, key, text))
                        }}
                    />
                    →
                    <Input
                        size="small"
                        style={{...mono, width: '8em'}}
                        data-testid={`${id}-${index}-value`}
                        aria-label={`What ${key} becomes`}
                        value={map[key]}
                        onChange={e => onChange({...map, [key]: e.target.value})}
                    />
                    <Button size="small" type="text" icon={<FaTimes aria-hidden={true}/>} title="Remove"
                            aria-label="Remove" data-testid={`${id}-${index}-remove`}
                            onClick={() => onChange(without(map, key))}/>
                </Space>
            ))}
            <Button size="small" type="link" icon={<FaPlus aria-hidden={true}/>} data-testid={`${id}-add`}
                    onClick={() => {
                        let index = keys.length + 1
                        while (keys.includes(`VALUE${index}`)) index++
                        onChange({...map, [`VALUE${index}`]: ""})
                    }}>
                Add a value
            </Button>
        </Space>
    )
}

function ObjectsField({id, spec, value, onChange, schema}) {
    const items = Array.isArray(value) ? value : []
    return (
        <Space orientation="vertical" size={2}>
            {items.map((item, index) => (
                <Space key={index} size={4} align="start">
                    <ArgumentFields
                        id={`${id}-${index}`}
                        specs={spec.items ?? []}
                        value={isObject(item) ? item : {}}
                        onChange={changed => onChange(items.map((it, i) => i === index ? changed : it))}
                        schema={schema}
                    />
                    <Button size="small" type="text" icon={<FaTimes aria-hidden={true}/>} title="Remove"
                            aria-label="Remove" data-testid={`${id}-${index}-remove`}
                            onClick={() => onChange(items.filter((_, i) => i !== index))}/>
                </Space>
            ))}
            <Button size="small" type="link" icon={<FaPlus aria-hidden={true}/>} data-testid={`${id}-add`}
                    onClick={() => onChange([...items, newArguments(spec.items ?? [])])}>
                Add
            </Button>
        </Space>
    )
}

function ConditionField({id, value, onChange, schema}) {
    if (!isObject(value)) {
        return (
            <Button size="small" type="link" icon={<FaPlus aria-hidden={true}/>} data-testid={`${id}-add`}
                    onClick={() => onChange(newArguments(conditionSpecs(schema)))}>
                Add a condition
            </Button>
        )
    }
    return (
        <Space size={4} align="start">
            <ArgumentFields id={id} specs={conditionSpecs(schema)} value={value} onChange={onChange} schema={schema}/>
            <Button size="small" type="text" icon={<FaTimes aria-hidden={true}/>} title="Remove the condition"
                    aria-label="Remove the condition" data-testid={`${id}-remove`}
                    onClick={() => onChange(undefined)}/>
        </Space>
    )
}

/**
 * The aggregations of an `aggregate`, `group-by` or `bucket`: each one a name - the field it gives
 * - an aggregation and its arguments.
 */
function AggregateField({id, value, onChange, schema}) {
    const aggregate = isObject(value) ? value : {}
    const names = Object.keys(aggregate)
    const specs = aggregationSpecs(schema)
    return (
        <Space orientation="vertical" size={2} style={{marginLeft: 16}}>
            {names.map((name, index) => {
                const aggregation = isObject(aggregate[name]) ? aggregate[name] : {}
                const spec = specs.find(it => it.type === aggregation.type)
                return (
                    <Space key={name} size={4} wrap={true} align="start">
                        <CommittedInput
                            id={`${id}-${index}-name`}
                            size="small"
                            style={{...mono, width: '7em'}}
                            aria-label="Name of the field"
                            value={name}
                            onCommit={text => {
                                // A name taken, or the name of a field of a group, is refused
                                if (!text || names.includes(text) || text === "key" || text === "items") return false
                                onChange(renameKey(aggregate, name, text))
                            }}
                        />
                        =
                        <Select
                            size="small"
                            style={{width: '7em'}}
                            data-testid={`${id}-${index}-type`}
                            aria-label="Aggregation"
                            value={aggregation.type}
                            options={specs.map(it => ({value: it.type, label: it.type, title: it.description}))}
                            onChange={type => onChange({...aggregate, [name]: newTyped(specs, type)})}
                        />
                        {
                            spec &&
                            <ArgumentFields
                                id={`${id}-${index}`}
                                specs={spec.args}
                                value={aggregation}
                                onChange={changed => onChange({...aggregate, [name]: changed})}
                                schema={schema}
                            />
                        }
                        <Button size="small" type="text" icon={<FaTimes aria-hidden={true}/>}
                                title="Remove the aggregation" aria-label="Remove the aggregation"
                                data-testid={`${id}-${index}-remove`}
                                onClick={() => onChange(without(aggregate, name))}/>
                    </Space>
                )
            })}
            <Button size="small" type="link" icon={<FaPlus aria-hidden={true}/>} data-testid={`${id}-add`}
                    onClick={() => {
                        let index = names.length + 1
                        while (names.includes(`count${index}`)) index++
                        onChange({...aggregate, [`count${index}`]: {type: "count"}})
                    }}>
                Add an aggregation
            </Button>
        </Space>
    )
}

function ArgumentField({id, spec, value, onChange, schema}) {
    const optional = (changed) => onChange(!spec.required && (changed === "" || changed === null) ? undefined : changed)
    switch (spec.kind) {
        case "pointer":
        case "string":
            return <Input
                size="small"
                style={{...(spec.kind === "pointer" ? mono : {}), width: '10em'}}
                data-testid={id}
                aria-label={spec.name}
                placeholder={spec.kind === "pointer" ? "/field" : undefined}
                value={value ?? ""}
                onChange={e => optional(e.target.value)}
            />
        case "integer":
        case "number":
            return <InputNumber
                size="small"
                data-testid={id}
                aria-label={spec.name}
                min={spec.minimum}
                precision={spec.kind === "integer" ? 0 : undefined}
                value={typeof value === 'number' ? value : null}
                onChange={optional}
            />
        case "boolean":
            return <Switch size="small" data-testid={id} aria-label={spec.name} checked={value === true}
                           onChange={onChange}/>
        case "choice":
            return <Select
                size="small"
                style={{minWidth: '7em'}}
                data-testid={id}
                aria-label={spec.name}
                allowClear={!spec.required}
                value={value}
                options={(spec.choices ?? []).map(it => ({value: it, label: it}))}
                onChange={choice => onChange(choice ?? undefined)}
            />
        case "condition":
            return <ConditionField id={id} value={value} onChange={onChange} schema={schema}/>
        case "conditionValue":
            return <ConditionValueField id={id} value={value} onChange={onChange}/>
        case "operands":
            return <OperandsField id={id} value={value} onChange={onChange}/>
        case "aggregate":
            return <AggregateField id={id} value={value} onChange={onChange} schema={schema}/>
        case "map":
            return <MapField id={id} value={value} onChange={onChange}/>
        case "objects":
            return <ObjectsField id={id} spec={spec} value={value} onChange={onChange} schema={schema}/>
        default:
            return <JsonField id={id} value={value} onChange={onChange}/>
    }
}

const BLOCK_KINDS = ["condition", "aggregate", "map", "objects"]

/**
 * @param id Prefix of the test IDs: each field is `{id}-{name}`
 * @param specs Argument specs (`transformSpecs`, `formatterSpecs`...)
 * @param value The object holding the arguments
 * @param onChange Called with the new object; an argument without a value is left out
 * @param schema The schema of the views
 */
export default function ArgumentFields({id, specs, value, onChange, schema}) {
    const object = isObject(value) ? value : {}
    const change = (name, changed) => onChange(changed === undefined ? without(object, name) : {...object, [name]: changed})
    const inline = specs.filter(spec => !BLOCK_KINDS.includes(spec.kind))
    const blocks = specs.filter(spec => BLOCK_KINDS.includes(spec.kind))
    const label = (spec) => (
        <Typography.Text type="secondary" style={{fontSize: 12}} title={spec.description}>
            {spec.name}{spec.required && <span aria-hidden={true}> *</span>}
        </Typography.Text>
    )
    return (
        <Space orientation="vertical" size={4} style={{minWidth: 0}}>
            {
                inline.length > 0 &&
                <Space size={[8, 4]} wrap={true}>
                    {inline.map(spec => (
                        <Space key={spec.name} size={4}>
                            {label(spec)}
                            <ArgumentField id={`${id}-${spec.name}`} spec={spec} value={object[spec.name]}
                                           onChange={changed => change(spec.name, changed)} schema={schema}/>
                        </Space>
                    ))}
                </Space>
            }
            {blocks.map(spec => (
                <div key={spec.name}>
                    {label(spec)}
                    <ArgumentField id={`${id}-${spec.name}`} spec={spec} value={object[spec.name]}
                                   onChange={changed => change(spec.name, changed)} schema={schema}/>
                </div>
            ))}
        </Space>
    )
}
