import {readPointer} from "@components/dashboards/view/pointer";

/**
 * The transforms of a binding: a fixed list, the one of `ViewTransform` on the backend - see
 * `doc/dev-guide/ui/widget-blocks.md`.
 *
 * A transform takes an array. Given anything else - the number a `count` or a `sum` left, for
 * instance - it gives no value (`undefined`).
 */

const isNumber = (value) => typeof value === 'number' && Number.isFinite(value)

const asText = (value) => typeof value === 'object' ? JSON.stringify(value) : String(value)

/**
 * Rank of a value in a sort: numbers first, then anything else, as text, and no value last.
 */
const rank = (value) => {
    if (value === undefined || value === null) return 2
    return isNumber(value) ? 0 : 1
}

const sort = (items, {by = '', order = 'asc'}) => {
    const direction = order === 'desc' ? -1 : 1
    return items
        .map(item => ({item, value: readPointer(item, by)}))
        // Array.prototype.sort is stable
        .sort((a, b) => {
            const rankA = rank(a.value)
            const rankB = rank(b.value)
            // No value is last whatever the order
            if (rankA === 2 || rankB === 2) return rankA - rankB
            if (rankA !== rankB) return direction * (rankA - rankB)
            if (rankA === 0) return direction * (a.value - b.value)
            return direction * asText(a.value).localeCompare(asText(b.value))
        })
        .map(it => it.item)
}

const limit = (items, {count}) =>
    Number.isInteger(count) && count >= 0 ? items.slice(0, count) : undefined

const count = (items) => items.length

const sum = (items, {by = ''}) =>
    items.reduce((total, item) => {
        const value = readPointer(item, by)
        return isNumber(value) ? total + value : total
    }, 0)

const groupBy = (items, {by}) => {
    if (typeof by !== 'string') return undefined
    const groups = new Map()
    items.forEach(item => {
        const value = readPointer(item, by)
        const key = value === undefined ? null : value
        // The number 1 and the text "1" are two groups
        const id = `${typeof key}:${asText(key)}`
        if (!groups.has(id)) {
            groups.set(id, {key, items: []})
        }
        groups.get(id).items.push(item)
    })
    return Array.from(groups.values())
}

const transforms = new Map([
    ['sort', sort],
    ['limit', limit],
    ['count', count],
    ['sum', sum],
    ['group-by', groupBy],
])

/**
 * Applies the transforms of a binding, in their order.
 *
 * @param value What the pointer of the binding led to
 * @param list The `transforms` of the binding, if any
 * @returns The transformed value, or `undefined` when a transform could not apply
 */
export function applyTransforms(value, list) {
    if (list === undefined || list === null) return value
    if (!Array.isArray(list)) return undefined
    let current = value
    for (const transform of list) {
        if (!Array.isArray(current)) return undefined
        const apply = transform && typeof transform === 'object' ? transforms.get(transform.type) : undefined
        if (!apply) return undefined
        current = apply(current, transform)
    }
    return current
}
