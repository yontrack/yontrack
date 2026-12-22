import dayjs from "dayjs";
import utc from "dayjs/plugin/utc";
import {readPointer} from "@components/dashboards/view/pointer";

dayjs.extend(utc)

/**
 * The transforms of a binding: a fixed list, the one of `ViewTransform` on the backend - see
 * `doc/dev-guide/ui/widget-blocks.md`.
 *
 * A transform takes an array. Given anything else - the number a `count` or a `sum` left, for
 * instance - it gives no value (`undefined`), except `derive`, which also applies to the one object
 * a `first`, a `last` or an `aggregate` left.
 *
 * Nothing here evaluates anything: every operation is one of a fixed list, applied to data.
 */

const isNumber = (value) => typeof value === 'number' && Number.isFinite(value)

const isObject = (value) => value !== null && typeof value === 'object' && !Array.isArray(value)

const asText = (value) => typeof value === 'object' ? JSON.stringify(value) : String(value)

/**
 * Identity of a value, for grouping and for `distinct`: the number 1 and the text "1" differ.
 */
const identity = (value) => {
    const key = value === undefined ? null : value
    return `${typeof key}:${asText(key)}`
}

// Conditions

const VARIABLE = (value) => isObject(value) && typeof value.$var === 'string'

/**
 * What a condition compares with: a literal, or the value of a variable.
 */
const conditionValue = (value, scope) =>
    VARIABLE(value) ? readVariable(scope, value.$var) : value

const readVariable = (scope, name) => {
    const variables = scope?.variables
    if (!isObject(variables) || !Object.prototype.hasOwnProperty.call(variables, name)) return undefined
    const value = variables[name]
    return value === null ? undefined : value
}

/**
 * Two values in an order: two numbers, or two texts. Anything else is in no order.
 */
const ordered = (a, b) =>
    (isNumber(a) && isNumber(b)) || (typeof a === 'string' && typeof b === 'string')

const OPERATORS = {
    eq: (actual, expected) => actual !== undefined && actual === expected,
    ne: (actual, expected) => actual !== expected,
    lt: (actual, expected) => ordered(actual, expected) && actual < expected,
    le: (actual, expected) => ordered(actual, expected) && actual <= expected,
    gt: (actual, expected) => ordered(actual, expected) && actual > expected,
    ge: (actual, expected) => ordered(actual, expected) && actual >= expected,
    in: (actual, expected) => Array.isArray(expected) && actual !== undefined && expected.includes(actual),
    contains: (actual, expected) =>
        typeof actual === 'string' && expected !== undefined && expected !== null && actual.includes(String(expected)),
    exists: (actual) => actual !== undefined,
    missing: (actual) => actual === undefined,
}

/**
 * A condition as a test of an item, or `undefined` when it is not well formed.
 */
const conditionTest = (condition, scope) => {
    if (!isObject(condition) || typeof condition.by !== 'string') return undefined
    const operator = OPERATORS[condition.op]
    if (!operator) return undefined
    const expected = conditionValue(condition.value, scope)
    return (item) => operator(readPointer(item, condition.by), expected)
}

/**
 * The items an aggregation applies to: all of them, or the ones matching its `where`.
 */
const matching = (items, where, scope) => {
    if (where === undefined) return items
    const test = conditionTest(where, scope)
    return test ? items.filter(test) : undefined
}

// Reductions to a number

const numbers = (items, by = '') =>
    items.map(item => readPointer(item, by)).filter(isNumber)

const REDUCTIONS = {
    count: (items) => items.length,
    sum: (items, {by}) => numbers(items, by).reduce((total, value) => total + value, 0),
    min: (items, {by}) => {
        const values = numbers(items, by)
        return values.length > 0 ? Math.min(...values) : undefined
    },
    max: (items, {by}) => {
        const values = numbers(items, by)
        return values.length > 0 ? Math.max(...values) : undefined
    },
    avg: (items, {by}) => {
        const values = numbers(items, by)
        return values.length > 0 ? values.reduce((total, value) => total + value, 0) / values.length : undefined
    },
}

const reduction = (type) => (items, args, scope) => {
    const kept = matching(items, args.where, scope)
    return kept ? REDUCTIONS[type](kept, args) : undefined
}

/**
 * The fields of the aggregations of some items, or `undefined` when one is not well formed.
 */
const aggregations = (items, aggregate, scope) => {
    if (!isObject(aggregate)) return undefined
    const fields = {}
    for (const [name, aggregation] of Object.entries(aggregate)) {
        if (name === 'key' || name === 'items') return undefined
        if (!isObject(aggregation) || !REDUCTIONS[aggregation.type]) return undefined
        const kept = matching(items, aggregation.where, scope)
        if (!kept) return undefined
        fields[name] = REDUCTIONS[aggregation.type](kept, aggregation)
    }
    return fields
}

/**
 * Adds the aggregations of each group to it, when the transform has some.
 */
const withAggregations = (groups, aggregate, scope) => {
    if (aggregate === undefined) return groups
    const result = []
    for (const group of groups) {
        const fields = aggregations(group.items, aggregate, scope)
        if (!fields) return undefined
        result.push({...group, ...fields})
    }
    return result
}

// Transforms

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

const filter = (items, condition, scope) => {
    const test = conditionTest(condition, scope)
    return test ? items.filter(test) : undefined
}

const operand = (item, value) => typeof value === 'string' ? readPointer(item, value) : value

const timestamp = (value) => {
    if (typeof value !== 'string') return undefined
    const time = Date.parse(value)
    return Number.isNaN(time) ? undefined : time
}

const DERIVATIONS = {
    ratio: (a, b) => isNumber(a) && isNumber(b) && b !== 0 ? a / b : undefined,
    percent: (a, b) => isNumber(a) && isNumber(b) && b !== 0 ? a / b * 100 : undefined,
    difference: (a, b) => isNumber(a) && isNumber(b) ? a - b : undefined,
    between: (a, b) => {
        const start = timestamp(a)
        const end = timestamp(b)
        return start !== undefined && end !== undefined ? (end - start) / 1000 : undefined
    },
}

/**
 * The derived field of one item: a new object, the item itself being left as it is.
 */
const deriveOne = (item, {name, op, of}) => {
    if (!isObject(item)) return item
    const value = DERIVATIONS[op](operand(item, of[0]), operand(item, of[1]))
    return {...item, [name]: value}
}

const deriveWellFormed = ({name, op, of}) =>
    typeof name === 'string' && name !== '' && DERIVATIONS[op] !== undefined &&
    Array.isArray(of) && of.length === 2 && of.every(it => typeof it === 'string' || isNumber(it))

const flatten = (items, {by}) => {
    if (typeof by !== 'string') return undefined
    return items.flatMap(item => {
        const value = readPointer(item, by)
        return Array.isArray(value) ? value : []
    })
}

const pluck = (items, {by}) => {
    if (typeof by !== 'string') return undefined
    return items.map(item => readPointer(item, by))
}

const distinct = (items, {by = ''}) => {
    const seen = new Set()
    return items.filter(item => {
        const id = identity(readPointer(item, by))
        if (seen.has(id)) return false
        seen.add(id)
        return true
    })
}

const groupBy = (items, {by, aggregate}, scope) => {
    if (typeof by !== 'string') return undefined
    const groups = new Map()
    items.forEach(item => {
        const value = readPointer(item, by)
        const key = value === undefined ? null : value
        const id = identity(key)
        if (!groups.has(id)) {
            groups.set(id, {key, items: []})
        }
        groups.get(id).items.push(item)
    })
    return withAggregations(Array.from(groups.values()), aggregate, scope)
}

/**
 * Start of the period of a timestamp, in the time zone of the reader.
 */
const PERIODS = {
    day: (time) => time.startOf('day'),
    // A week starts on Monday, whatever the locale
    week: (time) => time.startOf('day').subtract((time.day() + 6) % 7, 'day'),
    month: (time) => time.startOf('month'),
}

/**
 * Most periods a bucket fills in: beyond, it keeps only the periods having items.
 */
const MAX_PERIODS = 1000

const bucket = (items, {by, unit, aggregate}, scope) => {
    const period = PERIODS[unit]
    if (typeof by !== 'string' || !period) return undefined
    const buckets = new Map()
    items.forEach(item => {
        const value = readPointer(item, by)
        if (typeof value !== 'string') return
        const time = dayjs.utc(value)
        if (!time.isValid()) return
        const key = period(time.local()).format('YYYY-MM-DD')
        if (!buckets.has(key)) {
            buckets.set(key, [])
        }
        buckets.get(key).push(item)
    })
    const keys = Array.from(buckets.keys()).sort()
    if (keys.length === 0) return withAggregations([], aggregate, scope)
    const start = dayjs(keys[0])
    const end = dayjs(keys[keys.length - 1])
    // Beyond MAX_PERIODS - an outlier timestamp, say - only the periods having items
    if (end.diff(start, unit) + 1 > MAX_PERIODS) {
        return withAggregations(keys.map(key => ({key, items: buckets.get(key)})), aggregate, scope)
    }
    // Every period from the first to the last, the empty ones included
    const groups = []
    for (let current = start; !current.isAfter(end); current = current.add(1, unit)) {
        const key = current.format('YYYY-MM-DD')
        groups.push({key, items: buckets.get(key) ?? []})
    }
    return withAggregations(groups, aggregate, scope)
}

const first = (items) => items.length > 0 ? items[0] : undefined

const last = (items) => items.length > 0 ? items[items.length - 1] : undefined

const aggregateAll = (items, {aggregate}, scope) => aggregations(items, aggregate, scope)

const transforms = new Map([
    ['sort', sort],
    ['limit', limit],
    ['filter', filter],
    ['flatten', flatten],
    ['pluck', pluck],
    ['distinct', distinct],
    ['reverse', (items) => [...items].reverse()],
    ['group-by', groupBy],
    ['bucket', bucket],
    ['count', reduction('count')],
    ['sum', reduction('sum')],
    ['min', reduction('min')],
    ['max', reduction('max')],
    ['avg', reduction('avg')],
    ['first', first],
    ['last', last],
    ['aggregate', aggregateAll],
])

/**
 * Applies the transforms of a binding, in their order.
 *
 * @param value What the pointer of the binding led to
 * @param list The `transforms` of the binding, if any
 * @param scope What the binding is resolved in: `variables` is what a `$var` of a condition reads
 * @returns The transformed value, or `undefined` when a transform could not apply
 */
export function applyTransforms(value, list, scope) {
    if (list === undefined || list === null) return value
    if (!Array.isArray(list)) return undefined
    let current = value
    for (const transform of list) {
        if (!transform || typeof transform !== 'object') return undefined
        if (transform.type === 'derive') {
            if (!deriveWellFormed(transform)) return undefined
            if (Array.isArray(current)) {
                current = current.map(item => deriveOne(item, transform))
            } else if (isObject(current)) {
                current = deriveOne(current, transform)
            } else {
                return undefined
            }
            continue
        }
        if (!Array.isArray(current)) return undefined
        const apply = transforms.get(transform.type)
        if (!apply) return undefined
        current = apply(current, transform, scope)
    }
    return current
}
