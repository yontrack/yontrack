/**
 * Pure logic of the Validations section of the build page (#2307): the status quick filters and
 * the order of the status groups.
 *
 * A filter is the list of the selected keys: status IDs (`FAILED`, `PASSED`...) and `NOT_RUN` for
 * the validation stamps without a run on the build. An empty list means *All*.
 */

/**
 * Key of the pseudo-status of the validation stamps without any run on the build.
 */
export const NOT_RUN = 'NOT_RUN'

/**
 * Key of the status whose group comes last and starts collapsed.
 */
export const PASSED = 'PASSED'

/**
 * The views of the section.
 */
export const GROUPED_VIEW = 'GROUPED'
export const STAMP_VIEW = 'STAMP'
export const TABLE_VIEW = 'TABLE'

/**
 * Turns one quick filter on or off, leaving the others as they are.
 *
 * @param selected Current selection (empty for All)
 * @param key Status ID or `NOT_RUN`
 * @return The new selection
 */
export function toggleStatusFilter(selected, key) {
    return selected.includes(key) ?
        selected.filter(it => it !== key) :
        [...selected, key]
}

/**
 * Is a key shown by the selection? Everything is, when nothing is selected.
 */
export function isShown(selected, key) {
    return selected.length === 0 || selected.includes(key)
}

const tier = (statusID) => {
    if (statusID.id === PASSED) {
        return 2
    } else if (statusID.passed === false) {
        return 0
    } else {
        return 1
    }
}

/**
 * The statuses of the summary in the order of their groups: the failures first (statuses which
 * have not passed), then the others, `PASSED` last. Within a tier, the order of the summary is kept.
 *
 * @param statuses `validationStatusSummary.statuses` - list of `{statusID: {id, name, passed}, count}`
 * @return The same items, ordered
 */
export function orderStatusGroups(statuses) {
    return (statuses ?? [])
        .filter(it => it.count > 0)
        .map((it, index) => ({it, index}))
        .sort((a, b) => (tier(a.it.statusID) - tier(b.it.statusID)) || (a.index - b.index))
        .map(({it}) => it)
}

/**
 * Does the group of this status start collapsed? Only the passed runs do: they are the ones
 * nobody needs to look at first.
 */
export function isGroupCollapsedByDefault(statusId) {
    return statusId === PASSED
}

/**
 * The quick filters of the header, in the order of the groups, `NOT_RUN` last when there are
 * stamps without a run.
 *
 * @param summary `validationStatusSummary`
 * @return List of `{key, statusID, name, count}` - `statusID` is undefined for `NOT_RUN`
 */
export function statusChips(summary) {
    const chips = orderStatusGroups(summary?.statuses).map(it => ({
        key: it.statusID.id,
        statusID: it.statusID,
        name: it.statusID.name,
        count: it.count,
    }))
    if (summary?.notRunCount > 0) {
        chips.push({
            key: NOT_RUN,
            statusID: undefined,
            name: 'Not run',
            count: summary.notRunCount,
        })
    }
    return chips
}

/**
 * Total number of runs of the summary, the count of the section.
 */
export function totalRuns(summary) {
    return (summary?.statuses ?? []).reduce((total, it) => total + it.count, 0)
}

/**
 * The `statuses` filter of the table view for a selection.
 *
 * @return `null` for no filter at all, or the list of status IDs. An empty list means that only
 * `NOT_RUN` is selected: the table, listing runs, has nothing to show.
 */
export function tableStatusFilter(selected) {
    if (selected.length === 0) {
        return null
    } else {
        return selected.filter(it => it !== NOT_RUN)
    }
}

/**
 * The `validationStampFilter` variable of the queries for a text typed in the stamp filter.
 *
 * @return The trimmed text, or `null` when it is blank (no filter)
 */
export function stampFilterVariable(text) {
    const trimmed = (text ?? '').trim()
    return trimmed ? trimmed : null
}

/**
 * Does the name of a stamp match the stamp filter? Case-insensitive "contains", the same as the
 * `validationStampFilter` argument of the API; everything matches a blank filter.
 */
export function matchesStampFilter(name, text) {
    const filter = stampFilterVariable(text)
    return !filter || (name ?? '').toLowerCase().includes(filter.toLowerCase())
}
