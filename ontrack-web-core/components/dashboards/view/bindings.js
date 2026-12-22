import {readPointer} from "@components/dashboards/view/pointer";
import {applyTransforms} from "@components/dashboards/view/transforms";
import {applyFormat} from "@components/dashboards/view/formatters";

/**
 * Resolution of the bindings of a view - see `doc/dev-guide/ui/widget-blocks.md`.
 *
 * Nothing here is an expression language: a binding is a JSON Pointer, an ordered list of named
 * transforms and one named formatter, and nothing a user writes is ever evaluated.
 *
 * A **scope** is what a binding reads: `{data, item, datasets, variables}`, where `data` is the
 * result of the query, `item` the current item - `undefined` outside any repeat - `datasets` the
 * datasets of the view, by name, and `variables` the values of the variables of the definition.
 */

const isObject = (value) => value !== null && typeof value === 'object' && !Array.isArray(value)

const has = (object, name) => Object.prototype.hasOwnProperty.call(object, name)

/**
 * What a binding reads: one of these, and one only.
 */
const SOURCES = ['$path', '$item', '$data', '$var']

/**
 * A binding is a JSON object with `$path`, `$item`, `$data` or `$var`. A literal is never an object.
 */
export function isBinding(value) {
    return isObject(value) && SOURCES.some(source => has(value, source))
}

/**
 * Value of a variable, `undefined` for none.
 */
const readVariable = (variables, name) => {
    if (!isObject(variables) || typeof name !== 'string' || !has(variables, name)) return undefined
    const value = variables[name]
    return value === null ? undefined : value
}

const BLOCK_FIELDS = ['type', 'options', 'repeat']

/**
 * A block, as an option holds one: a JSON object with a `type`, and nothing but a `type`, some
 * `options` and a `repeat`.
 */
export function isBlock(value) {
    return isObject(value) &&
        typeof value.type === 'string' &&
        Object.keys(value).every(it => BLOCK_FIELDS.includes(it))
}

/**
 * Value of a binding: the pointer, then the transforms, then the format.
 *
 * @returns The value, or `undefined` for no value. Never throws.
 */
export function resolveBinding(binding, scope) {
    if (!isBinding(binding)) return undefined
    const sources = SOURCES.filter(source => has(binding, source))
    // Exactly one source
    if (sources.length !== 1) return undefined
    let value
    switch (sources[0]) {
        case '$path':
            value = readPointer(scope?.data, binding.$path)
            break
        case '$item':
            // `$item` without a current item gives no value, even with an empty pointer
            if (scope?.item === undefined) return undefined
            value = readPointer(scope.item, binding.$item)
            break
        case '$data':
            // The pointer starts with the name of a dataset: the whole object of datasets is no value
            if (typeof binding.$data !== 'string' || !binding.$data.startsWith('/')) return undefined
            value = readPointer(scope?.datasets ?? {}, binding.$data)
            break
        default:
            value = readVariable(scope?.variables, binding.$var)
    }
    if (value === undefined) return undefined
    return applyFormat(applyTransforms(value, binding.transforms, scope), binding.format)
}

/**
 * The datasets of a view, computed once, in their order: a dataset reads the result of the query
 * (`$path`) or a dataset above it (`$data`), never the current item, and gives no value otherwise.
 *
 * @param datasets The `datasets` of the view, if any
 * @param data The result of the query
 * @param variables Values of the variables of the definition
 * @returns The value of each dataset, by name - `undefined` for a dataset giving no value
 */
export function computeDatasets(datasets, data, variables) {
    const result = {}
    if (!isObject(datasets)) return result
    Object.keys(datasets).forEach(name => {
        const dataset = datasets[name]
        const readable = isObject(dataset) && !has(dataset, '$item') && !has(dataset, '$var') &&
            (has(dataset, '$path') !== has(dataset, '$data'))
        // Only the datasets above this one are visible from it
        result[name] = readable
            ? resolveBinding(dataset, {data, item: undefined, datasets: {...result}, variables})
            : undefined
    })
    return result
}

const resolveValue = (value, scope) => {
    if (Array.isArray(value)) {
        return value.map(it => resolveValue(it, scope))
    } else if (isBinding(value)) {
        return resolveBinding(value, scope)
    } else if (isBlock(value)) {
        // The block which holds it decides of its current item, and renders it
        return value
    } else if (isObject(value)) {
        return resolveOptions(value, scope)
    } else {
        return value
    }
}

/**
 * Options of a block, with their bindings resolved: this is what the component of a block gets.
 *
 * * a literal is kept as it is;
 * * a binding is replaced by its value, `undefined` when it has none - what it reads in the result
 *   of the query is never read as a binding again;
 * * a list, and an object of a list of objects, are resolved item by item;
 * * a block held by an option is left **as it is written**: its bindings depend on the current item
 *   the holding block sets for it. The holding block renders it with `ViewBlocks`.
 */
export function resolveOptions(options, scope) {
    if (!isObject(options)) return {}
    const resolved = {}
    Object.keys(options).forEach(name => {
        resolved[name] = resolveValue(options[name], scope)
    })
    return resolved
}

/**
 * Text of a resolved value, for the blocks which display one.
 *
 * No value is an empty text. An object or an array - a path which stopped too early - is displayed
 * as JSON, so that the author of the view sees what the path leads to.
 */
export function displayText(value) {
    if (value === undefined || value === null) return ''
    if (typeof value === 'object') return JSON.stringify(value)
    return String(value)
}
