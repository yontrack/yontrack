/**
 * What the Blocks tab of the designer reads in the JSON schema of the views (`widgetViewSchema`):
 * the blocks, the kinds of their options, the transforms, the formatters, the aggregations and the
 * tones. Everything here is pure, and nothing is known of any block: a new block gets its form
 * from its schema alone.
 *
 * The schema is the one of `ViewSchema` (backend), whose shapes are written down in
 * `doc/dev-guide/ui/widget-blocks.md`.
 */

const REF_PREFIX = "#/$defs/"

const BLOCK_PREFIX = "block:"

/**
 * The kinds of an option which are given by a shared definition of the schema, by its name.
 */
const OPTION_KINDS = ["text", "number", "boolean", "value", "tone", "array", "pointer", "block", "blocks", "binding"]

/**
 * The kinds of an option which are literal or binding, as the author chooses.
 */
export const LITERAL_OR_BINDING_KINDS = ["text", "number", "boolean", "value", "tone"]

/**
 * Name of the definition a `$ref` of the schema refers to, `null` for none.
 */
export const refName = (ref) =>
    typeof ref === 'string' && ref.startsWith(REF_PREFIX)
        ? ref.substring(REF_PREFIX.length).replace(/~1/g, '/').replace(/~0/g, '~')
        : null

const defs = (schema) => schema?.$defs ?? {}

/**
 * The registered blocks: `{key, name, description}`, in the order of the schema.
 */
export const blockTypes = (schema) =>
    Object.keys(defs(schema))
        .filter(name => name.startsWith(BLOCK_PREFIX))
        .map(name => {
            const def = defs(schema)[name]
            return {
                key: name.substring(BLOCK_PREFIX.length),
                name: def.title ?? name.substring(BLOCK_PREFIX.length),
                description: def.description ?? "",
            }
        })

/**
 * Kind of an option of a block, out of its schema.
 *
 * One of `text`, `number`, `boolean`, `value`, `tone` (literal or binding), `array` (binding only),
 * `pointer`, `choice` (literal only), `block`, `blocks`, `objects` (a list of objects, each with
 * options of its own) and `json` for anything else - edited as JSON.
 */
export const optionKind = (property) => {
    const ref = refName(property?.$ref)
    if (ref && OPTION_KINDS.includes(ref)) return ref
    const firstRef = refName(property?.anyOf?.[0]?.$ref)
    if (firstRef && OPTION_KINDS.includes(firstRef)) return firstRef
    if (Array.isArray(property?.enum)) return "choice"
    if (property?.type === "array" && property.items?.type === "object") return "objects"
    return "json"
}

/**
 * The options of an object schema: `{name, description, required, kind, choices, items}`, `items`
 * being the options of each object of an `objects` option.
 */
const optionSpecs = (objectSchema) => {
    const properties = objectSchema?.properties ?? {}
    const required = objectSchema?.required ?? []
    return Object.keys(properties).map(name => {
        const property = properties[name]
        const kind = optionKind(property)
        return {
            name,
            description: property.description ?? "",
            required: required.includes(name),
            kind,
            choices: kind === "choice" ? property.enum : undefined,
            items: kind === "objects" ? optionSpecs(property.items) : undefined,
        }
    })
}

/**
 * The options of a block, `[]` for a block which is not registered.
 */
export const blockOptionSpecs = (schema, key) =>
    optionSpecs(defs(schema)[`${BLOCK_PREFIX}${key}`]?.properties?.options)

/**
 * The tones an option may take as a literal.
 */
export const tones = (schema) =>
    defs(schema).tone?.anyOf?.find(it => Array.isArray(it.enum))?.enum ?? []

/**
 * Kind of an argument of a transform, a formatter, an aggregation or a condition.
 *
 * One of `pointer`, `condition` (a `where`), `aggregate`, `choice`, `integer`, `number`, `string`,
 * `boolean`, `conditionValue` (a literal, a list of literals or a `$var`), `operands` (the two of a
 * `derive`), `objects`, `map` (texts by text) and `json`.
 */
export const argumentKind = (property) => {
    const ref = refName(property?.$ref)
    if (ref === "pointer" || ref === "condition" || ref === "aggregate") return ref
    if (Array.isArray(property?.enum)) return "choice"
    if (Array.isArray(property?.anyOf) && property.anyOf.some(it => it.properties?.$var)) return "conditionValue"
    switch (property?.type) {
        case "integer":
        case "number":
        case "string":
        case "boolean":
            return property.type
        case "array":
            if (Array.isArray(property.items?.anyOf)) return "operands"
            if (property.items?.type === "object") return "objects"
            return "json"
        case "object":
            if (property.additionalProperties?.type === "string") return "map"
            return "json"
        default:
            return "json"
    }
}

const argumentSpecs = (objectSchema) => {
    const properties = objectSchema?.properties ?? {}
    const required = objectSchema?.required ?? []
    return Object.keys(properties)
        .filter(name => name !== "type")
        .map(name => {
            const property = properties[name]
            const kind = argumentKind(property)
            return {
                name,
                description: property.description ?? "",
                required: required.includes(name),
                kind,
                choices: kind === "choice" ? property.enum : undefined,
                minimum: typeof property.minimum === 'number' ? property.minimum : undefined,
                items: kind === "objects" ? argumentSpecs(property.items) : undefined,
            }
        })
}

const typedSpecs = (def) =>
    (def?.oneOf ?? []).map(it => ({
        type: it.properties?.type?.const,
        description: it.description ?? "",
        args: argumentSpecs(it),
    }))

/**
 * The transforms: `{type, description, args}`, `args` being argument specs.
 */
export const transformSpecs = (schema) => typedSpecs(defs(schema).transform)

/**
 * The formatters: `{type, description, args}`.
 */
export const formatterSpecs = (schema) => typedSpecs(defs(schema).formatter)

/**
 * The aggregations of an `aggregate`: `{type, description, args}`.
 */
export const aggregationSpecs = (schema) => typedSpecs(defs(schema).aggregation)

/**
 * The arguments of a condition - `by`, `op`, `value` - as argument specs.
 */
export const conditionSpecs = (schema) => argumentSpecs(defs(schema).condition)

/**
 * The block a new cell, or any required `block` option, starts with.
 */
const defaultBlockType = (schema) => {
    const keys = blockTypes(schema).map(it => it.key)
    return keys.includes("Text") ? "Text" : keys[0]
}

/**
 * The literal an option of a kind starts with, `undefined` when it has none.
 */
export const initialOption = (schema, spec, depth = 0) => {
    switch (spec.kind) {
        case "text":
        case "value":
        case "pointer":
            return ""
        case "number":
            return 0
        case "boolean":
            return false
        case "tone":
            return "neutral"
        case "array":
        case "binding":
            return {"$path": ""}
        case "choice":
            return spec.choices?.[0]
        case "blocks":
        case "objects":
            return []
        case "block":
            return depth < 3 ? newBlock(schema, defaultBlockType(schema), depth + 1) : undefined
        default:
            return undefined
    }
}

/**
 * A new object of some options: the required ones only, each with its initial literal.
 */
export const newOptions = (schema, specs, depth = 0) => {
    const options = {}
    specs.filter(spec => spec.required).forEach(spec => {
        const value = initialOption(schema, spec, depth)
        if (value !== undefined) options[spec.name] = value
    })
    return options
}

/**
 * A new block of a type, with its required options.
 */
export const newBlock = (schema, type, depth = 0) => {
    const options = newOptions(schema, blockOptionSpecs(schema, type), depth)
    return Object.keys(options).length > 0 ? {type, options} : {type}
}

/**
 * The value an argument of a kind starts with, `undefined` when it has none.
 */
export const initialArgument = (spec) => {
    switch (spec.kind) {
        case "pointer":
        case "string":
            return ""
        case "integer":
        case "number":
            return Math.max(spec.minimum ?? 1, 1)
        case "boolean":
            return false
        case "choice":
            return spec.choices?.[0]
        case "operands":
            return ["", ""]
        case "aggregate":
            return {count: {type: "count"}}
        case "map":
            return {}
        case "objects":
            return [newArguments(spec.items ?? [])]
        default:
            return undefined
    }
}

/**
 * New arguments: the required ones only, each with its initial value.
 */
export const newArguments = (specs) => {
    const args = {}
    specs.filter(spec => spec.required).forEach(spec => {
        const value = initialArgument(spec)
        if (value !== undefined) args[spec.name] = value
    })
    return args
}

/**
 * A new transform, formatter or aggregation of a type, with its required arguments: `{type, ...}`.
 */
export const newTyped = (specs, type) => {
    const spec = specs.find(it => it.type === type)
    return {type, ...newArguments(spec?.args ?? [])}
}
