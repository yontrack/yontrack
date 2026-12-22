import dayjs from "dayjs";
import utc from 'dayjs/plugin/utc';
import relativeTime from 'dayjs/plugin/relativeTime';

dayjs.extend(utc)
dayjs.extend(relativeTime)

/**
 * The formatters of a binding: a fixed list, the one of `ViewFormatter` on the backend - see
 * `doc/dev-guide/ui/widget-blocks.md`.
 *
 * A formatter given a value it does not apply to returns that value unchanged.
 */

const isNumber = (value) => typeof value === 'number' && Number.isFinite(value)

const ISO_TIMESTAMP = /^\d{4}-\d{2}-\d{2}([T ]\d{2}:\d{2}.*)?$/

// The formats of `TimestampText`
const DATE_FORMATS = {
    date: "YYYY MMM DD",
    time: "HH:mm",
    datetime: "YYYY MMM DD, HH:mm",
}

const date = (value, {style = 'datetime'}) => {
    if (typeof value !== 'string' || !ISO_TIMESTAMP.test(value)) return value
    // In the time zone of the reader, as everywhere else in the UI
    const local = dayjs.utc(value).local()
    if (!local.isValid()) return value
    if (style === 'relative') return local.fromNow()
    const format = DATE_FORMATS[style]
    return format ? local.format(format) : value
}

const MILLISECONDS = {
    milliseconds: 1,
    seconds: 1000,
    minutes: 60 * 1000,
    hours: 60 * 60 * 1000,
    days: 24 * 60 * 60 * 1000,
}

const DURATION_PARTS = [
    ['d', MILLISECONDS.days],
    ['h', MILLISECONDS.hours],
    ['m', MILLISECONDS.minutes],
    ['s', MILLISECONDS.seconds],
]

/**
 * The largest unit of the duration and, when it is not zero, the one under it: "2h 5m", "1d",
 * "12s". Under one second, the milliseconds: "450ms".
 */
const duration = (value, {unit = 'seconds'}) => {
    const factor = MILLISECONDS[unit]
    if (!isNumber(value) || value < 0 || !factor) return value
    let rest = Math.round(value * factor)
    if (rest === 0) return '0s'
    if (rest < MILLISECONDS.seconds) return `${rest}ms`
    const parts = DURATION_PARTS.map(([suffix, size]) => {
        const amount = Math.floor(rest / size)
        rest -= amount * size
        return {suffix, amount}
    })
    const first = parts.findIndex(it => it.amount > 0)
    return parts.slice(first, first + 2)
        .filter(it => it.amount > 0)
        .map(it => `${it.amount}${it.suffix}`)
        .join(' ')
}

const number = (value, {decimals, unit}) => {
    if (!isNumber(value)) return value
    let options = {maximumFractionDigits: 20}
    if (decimals !== undefined) {
        if (!Number.isInteger(decimals) || decimals < 0 || decimals > 20) return value
        options = {minimumFractionDigits: decimals, maximumFractionDigits: decimals}
    }
    const text = value.toLocaleString(undefined, options)
    return typeof unit === 'string' ? `${text}${unit}` : text
}

const isObject = (value) => value !== null && typeof value === 'object' && !Array.isArray(value)

/**
 * The value of the key equal to the value as a text; else the default; else the value itself.
 */
const lookup = (value, {values, default: fallback}) => {
    if (!isObject(values)) return value
    const key = typeof value === 'object' ? JSON.stringify(value) : String(value)
    if (Object.prototype.hasOwnProperty.call(values, key)) return values[key]
    return typeof fallback === 'string' ? fallback : value
}

/**
 * The tone of the step with the highest `from` which is not above the number; else the default,
 * which is no value when not set.
 */
const threshold = (value, {steps, default: fallback}) => {
    const tone = typeof fallback === 'string' ? fallback : undefined
    if (!Array.isArray(steps) || !isNumber(value)) return tone
    let best = undefined
    steps.forEach(step => {
        if (isObject(step) && isNumber(step.from) && typeof step.tone === 'string' && step.from <= value) {
            if (best === undefined || step.from > best.from) best = step
        }
    })
    return best ? best.tone : tone
}

const formatters = new Map([
    ['date', date],
    ['duration', duration],
    ['number', number],
    ['lookup', lookup],
    ['threshold', threshold],
])

/**
 * Applies the formatter of a binding.
 *
 * @param value What the pointer and the transforms of the binding gave
 * @param format The `format` of the binding, if any
 * @returns The text to display, or the value itself when the formatter does not apply to it
 */
export function applyFormat(value, format) {
    if (value === undefined || value === null) return undefined
    const apply = format && typeof format === 'object' ? formatters.get(format.type) : undefined
    return apply ? apply(value, format) : value
}
