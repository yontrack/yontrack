/**
 * The logic behind the display of the run data types (#2279): the status a config gives a value,
 * and the texts and scales which draw the config next to it.
 *
 * The statuses are computed the way the server computes them (`ThresholdConfig`,
 * `CHMLValidationDataType`), for the display only: the status of a run stays the one the server
 * gave it.
 */

import {severityName} from "@components/extension/findings/findingsModel";

/** The severities of CHML and of the findings counts, the most severe first. */
export const CHML_SEVERITIES = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW']

/**
 * Colours of the statuses, with a contrast of at least 3:1 against the light and the dark
 * backgrounds, and of 4.5:1 for a white text on them (WCAG 2.2 AA) - shared with the history of a
 * validation cell (#2278).
 */
export const STATUS_COLORS = {
    PASSED: '#237804',
    WARNING: '#ad6800',
    FAILED: '#cf1322',
}

/** Total of counts per severity. */
export const severityTotal = (levels) =>
    CHML_SEVERITIES.reduce((sum, severity) => sum + (levels?.[severity] ?? 0), 0)

/** Total of the findings of a scan: per severity, unknown and accepted. */
export const findingsTotal = ({levels, unknown = 0, accepted = 0}) =>
    severityTotal(levels) + unknown + accepted

/** Sizes of a run data display. */
export const RUN_DATA_INLINE = 'inline'
export const RUN_DATA_CARD = 'card'

const hasThreshold = (config) =>
    typeof config?.warningThreshold === 'number' || typeof config?.failureThreshold === 'number'

/** Whether a greater value is better: the default of `ThresholdConfig`. */
const greaterIsBetter = (config) => config?.okIfGreater !== false

/**
 * The status a threshold config gives a value: `FAILED`, `WARNING` or `PASSED`, `null` without
 * any threshold.
 */
export function thresholdStatus(config, value) {
    if (!hasThreshold(config)) return null
    const {warningThreshold, failureThreshold} = config
    const beyond = greaterIsBetter(config) ?
        (threshold) => typeof threshold === 'number' && value < threshold :
        (threshold) => typeof threshold === 'number' && value > threshold
    if (beyond(failureThreshold)) return 'FAILED'
    if (beyond(warningThreshold)) return 'WARNING'
    return 'PASSED'
}

/**
 * The thresholds in words: `{warning, failure}`, such as "Warns below 70%", `null` for a missing
 * threshold.
 */
export function thresholdTexts(config, unit = '') {
    const way = greaterIsBetter(config) ? 'below' : 'above'
    const text = (verb, threshold) =>
        typeof threshold === 'number' ? `${verb} ${way} ${threshold}${unit}` : null
    return {
        warning: text('Warns', config?.warningThreshold),
        failure: text('Fails', config?.failureThreshold),
    }
}

/**
 * The scale of a gauge drawing a value against its thresholds: `{max, zones, ticks}`, the zones
 * going from 0 to `max` with their status, `null` without any threshold.
 *
 * @param config Threshold config
 * @param value Value drawn on the gauge
 * @param scale Upper end of the scale, 100 for a percentage; by default, half as much again as
 *   the greatest of the value and the thresholds
 */
export function thresholdZones(config, value, scale) {
    if (!hasThreshold(config)) return null
    const ticks = [config.failureThreshold, config.warningThreshold]
        .filter(it => typeof it === 'number')
        .sort((a, b) => a - b)
    const max = scale ?? Math.ceil(Math.max(value ?? 0, ...ticks) * 1.5)
    const bounds = [0, ...ticks, max]
    const zones = []
    for (let i = 0; i < bounds.length - 1; i++) {
        const from = bounds[i]
        const to = bounds[i + 1]
        if (to > from) {
            // The status of a value inside the zone
            const middle = (from + to) / 2
            zones.push({status: thresholdStatus(config, middle), from, to})
        }
    }
    return {max, zones, ticks}
}

const activeLevel = (level) => level && level.value > 0 ? level : null

/**
 * The status a CHML config gives counts per severity, and the level which gave it:
 * `{status, level}`, `level` being `null` for a pass; `null` without a config.
 */
export function chmlStatus(config, levels) {
    if (!config) return null
    const tripped = (level) => level && (levels?.[level.level] ?? 0) >= level.value
    const failed = activeLevel(config.failedLevel)
    if (tripped(failed)) return {status: 'FAILED', level: failed.level}
    const warning = activeLevel(config.warningLevel)
    if (tripped(warning)) return {status: 'WARNING', level: warning.level}
    return {status: 'PASSED', level: null}
}

/**
 * The CHML levels in words: `{warning, failure}`, such as "Fails at 1 Critical", `null` for a
 * level which is not set.
 */
export function chmlThresholdTexts(config) {
    const text = (verb, level) => {
        const active = activeLevel(level)
        return active ? `${verb} at ${active.value} ${severityName(active.level)}` : null
    }
    return {
        warning: text('Warns', config?.warningLevel),
        failure: text('Fails', config?.failedLevel),
    }
}

/**
 * The share of passed tests, in percent to one decimal, floored so that a failure never reads as
 * 100%; `null` without tests.
 */
export function testSummaryRate({passed = 0, skipped = 0, failed = 0}) {
    const total = passed + skipped + failed
    if (total === 0) return null
    return Math.floor(passed * 1000 / total) / 10
}

/**
 * The metrics to show, sorted by name: `{shown, more}`, `shown` being `[name, value]` pairs, at
 * most `cap` of them, and `more` the number of the others.
 */
export function metricsEntries(metrics, cap) {
    const entries = Object.entries(metrics ?? {}).sort(([a], [b]) => a.localeCompare(b))
    return {
        shown: entries.slice(0, cap),
        more: Math.max(0, entries.length - cap),
    }
}

const COUNT_FORMAT = new Intl.NumberFormat('en-US', {maximumFractionDigits: 6})

/** A count, its thousands grouped: "1,199". */
export const formatCount = (value) =>
    typeof value === 'number' ? COUNT_FORMAT.format(value) : String(value ?? '')
