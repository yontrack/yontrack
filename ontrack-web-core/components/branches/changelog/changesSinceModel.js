import {
    singleBuildCriteria,
    STANDARD_BUILD_FILTER_TYPE,
    usesSinceCriterion,
} from "@components/framework/build-filter/singleBuildFilter";

/**
 * The model of the "Changes since" dropdown of the branch page: with one build selected, the
 * reference builds its change log can start from.
 */

/** Why a saved filter using a `since*` criterion is not offered. */
export const SINCE_DISABLED_REASON = `uses "since", which does not depend on the selected build`

/**
 * The entries of the dropdown, in order: the previous build, one per promotion level of the branch,
 * then the saved standard filters of the branch.
 *
 * @param promotionLevels Promotion levels of the branch, in the branch's order, `{id, name, ...}`
 * @param buildFilterResources Saved build filters of the branch, `{type, name, error, data}`
 * @returns {Array} `{key, group, label, filter, promotionLevel?}`, or `{..., disabledReason}` for a
 * filter which cannot be resolved; `group` is `previous`, `promotion` or `filter`
 */
export function changesSinceEntries({promotionLevels = [], buildFilterResources = []} = {}) {
    const entries = [
        {key: 'previous', group: 'previous', label: 'Previous build', filter: {}},
    ]
    promotionLevels.forEach(promotionLevel => entries.push({
        key: `promotion-${promotionLevel.id}`,
        group: 'promotion',
        label: `Last ${promotionLevel.name}`,
        promotionLevel,
        filter: {withPromotionLevel: promotionLevel.name},
    }))
    buildFilterResources
        .filter(resource => resource.type === STANDARD_BUILD_FILTER_TYPE)
        // A private filter and a shared one may have the same name
        .forEach((resource, index) => {
            const entry = {key: `filter-${index}`, group: 'filter', label: resource.name}
            if (resource.error) {
                entries.push({...entry, disabledReason: resource.error})
            } else if (usesSinceCriterion(resource.data)) {
                entries.push({...entry, disabledReason: SINCE_DISABLED_REASON})
            } else {
                entries.push({...entry, filter: singleBuildCriteria(resource.data)})
            }
        })
    return entries
}

/** The fields read for each resolved entry. */
export const BUILD_BEFORE_FIELDS = `
    build {
        id
        name
        displayName
        creation {
            time
        }
    }
    distance
    error
`

/**
 * The one query resolving every entry which has a filter: one aliased `lastBuildBefore` per entry.
 *
 * @param entries Entries of the dropdown, from `changesSinceEntries`
 * @returns {{query: string, variables: object, aliases: object}} The query, its variables but the
 * build ID, and the alias of each entry key
 */
export function changesSinceQuery(entries) {
    const resolved = entries.filter(entry => entry.filter)
    const aliases = {}
    const variables = {}
    resolved.forEach((entry, index) => {
        aliases[entry.key] = `e${index}`
        variables[`f${index}`] = entry.filter
    })
    const declarations = resolved.map((_, index) => `, $f${index}: StandardBuildFilter!`).join('')
    const fields = resolved.map((_, index) =>
        `e${index}: lastBuildBefore(filter: $f${index}) {${BUILD_BEFORE_FIELDS}}`
    ).join('\n')
    const query = `query ChangesSince($id: Int!${declarations}) {
        build(id: $id) {
            ${fields}
        }
    }`
    return {query, variables, aliases}
}

/** How far back a reference build is: "1 build back", "3 builds back". */
export const distanceText = (distance) =>
    distance ? `${distance} build${distance > 1 ? 's' : ''} back` : ''

/**
 * The entries with what the query returned for them: `{..., build, distance}` when resolved,
 * `{..., disabledReason}` when nothing matches or the filter cannot apply.
 */
export function resolvedEntries(entries, aliases, build) {
    return entries.map(entry => {
        if (entry.disabledReason) return entry
        const result = build?.[aliases[entry.key]]
        if (!result) return entry
        if (result.error) return {...entry, disabledReason: result.error}
        if (!result.build) return {...entry, disabledReason: NONE_BEFORE}
        return {...entry, build: result.build, distance: result.distance}
    })
}

/** No build before the selected one matches. */
export const NONE_BEFORE = 'none before this build'
