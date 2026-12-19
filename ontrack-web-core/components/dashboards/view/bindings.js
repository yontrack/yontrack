import {readPointer} from "@components/dashboards/view/pointer";
import {applyTransforms} from "@components/dashboards/view/transforms";
import {applyFormat} from "@components/dashboards/view/formatters";

/**
 * Resolution of the bindings of a view - see `doc/dev-guide/ui/widget-blocks.md`.
 *
 * Nothing here is an expression language: a binding is a JSON Pointer, an ordered list of named
 * transforms and one named formatter, and nothing a user writes is ever evaluated.
 *
 * A **scope** is what a binding reads: `{data, item}`, where `data` is the result of the query and
 * `item` the current item - `undefined` outside any repeat.
 */

const isObject = (value) => value !== null && typeof value === 'object' && !Array.isArray(value)

const has = (object, name) => Object.prototype.hasOwnProperty.call(object, name)

/**
 * A binding is a JSON object with `$path` or `$item`. A literal is never an object.
 */
export function isBinding(value) {
    return isObject(value) && (has(value, '$path') || has(value, '$item'))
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
    const path = has(binding, '$path')
    const item = has(binding, '$item')
    // Exactly one of the two
    if (path && item) return undefined
    // `$item` without a current item gives no value, even with an empty pointer
    if (item && scope?.item === undefined) return undefined
    const value = path
        ? readPointer(scope?.data, binding.$path)
        : readPointer(scope.item, binding.$item)
    if (value === undefined) return undefined
    return applyFormat(applyTransforms(value, binding.transforms), binding.format)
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
