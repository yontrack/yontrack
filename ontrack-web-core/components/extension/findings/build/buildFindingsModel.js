/**
 * The findings of a build (#2299): the filter of its findings page as the URL carries it, and the
 * texts of its *Findings* card.
 */

import {exclusiveComponent, FINDING_KINDS, FINDING_SEVERITIES} from "@components/extension/findings/findingsModel";

/** The criteria of the filter of the findings of a build, in the order of the URL. */
export const BUILD_FINDINGS_FILTER_FIELDS = ['severity', 'kind', 'scanner', 'validationStamp', 'component', 'noComponent', 'newOnly']

/** The criteria of the filter which apply only when they read `true`. */
const BOOLEAN_FIELDS = ['noComponent', 'newOnly']

/** Number of new findings the *Findings* card of the build page lists. */
export const BUILD_FINDINGS_CARD_NEW_SIZE = 5

// Read when a filter is parsed, never when the module loads: `Links` imports this module, and
// `findingsModel` imports `Links` back through `PeriodBuild`
const enumOf = (field) => ({
    severity: FINDING_SEVERITIES,
    kind: FINDING_KINDS,
})[field]

const single = (value) => Array.isArray(value) ? value[0] : value

/**
 * The filter of the findings of a build (`BuildFindingFilter`) from the query of the URL.
 *
 * A criterion which is absent, blank, or not one of the values of its enumeration is left out, so
 * that a hand-edited URL can never send the server a filter it would refuse. `newOnly` and
 * `noComponent` apply only when they read `true`, `noComponent` leaving `component` out.
 *
 * @param {object} query The query of the router
 * @returns {object} The filter, with only the criteria which apply
 */
export function buildFindingsFilterFromQuery(query = {}) {
    const filter = {}
    BUILD_FINDINGS_FILTER_FIELDS.forEach(field => {
        const value = single(query?.[field])
        if (BOOLEAN_FIELDS.includes(field)) {
            if (value === true || value === 'true') {
                filter[field] = true
            }
        } else if (typeof value === 'string' && value.trim() !== '') {
            const allowed = enumOf(field)
            if (!allowed || allowed.includes(value)) {
                filter[field] = value
            }
        }
    })
    return exclusiveComponent(filter)
}

/**
 * The query of the URL from a filter of the findings of a build: the criteria which apply only,
 * `newOnly` and `noComponent` as `true` when set and left out otherwise.
 */
export function buildFindingsFilterToQuery(filter = {}) {
    const query = {}
    BUILD_FINDINGS_FILTER_FIELDS.forEach(field => {
        const value = filter?.[field]
        if (BOOLEAN_FIELDS.includes(field)) {
            if (value === true) {
                query[field] = 'true'
            }
        } else if (value !== undefined && value !== null && value !== '') {
            query[field] = value
        }
    })
    return query
}

/** Name of a build as the findings pages show it. */
export const findingsBuildName = (build) => build?.displayName || build?.name || ''

/**
 * The scanners to choose from in the filter of the findings of a build: the ones the findings of
 * its project know of, sorted, with the one of the filter kept even when the project does not list
 * it, so that a shared URL still shows what it filters on.
 *
 * @param {Array} scanners `Project.findingsSummary.scanners`
 * @param {string} current Scanner of the filter, if any
 */
export function buildFindingsScanners(scanners = [], current) {
    const all = new Set((scanners ?? []).filter(Boolean))
    if (current) all.add(current)
    return [...all].sort((a, b) => a.localeCompare(b))
}

/**
 * The stamps to choose from in the filter of the findings of a build: the ones of its scans, by
 * name, with the one of the filter kept.
 *
 * @param {Array} scans `BuildFindingsSummary.scans`, runs with their `validationStamp`
 * @param {string} current Stamp of the filter, if any
 */
export function buildFindingsStamps(scans = [], current) {
    const all = new Set((scans ?? []).map(run => run?.validationStamp?.name).filter(Boolean))
    if (current) all.add(current)
    return [...all].sort((a, b) => a.localeCompare(b))
}

/**
 * What the build page selects on its build to know whether to show the *Findings* section: the
 * summary of its findings, which is null for a user not granted their view, and for a build which
 * was never scanned.
 */
export const gqlBuildFindingsProbe = `
    findingsSummary {
        count
    }
`

/**
 * Whether the build page shows the *Findings* section of a build.
 *
 * @param build Build selected with `gqlBuildFindingsProbe`
 */
export const hasFindingsSection = (build) => !!build?.findingsSummary
