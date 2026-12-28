/**
 * Pure logic of the *By stamp* view of the Validations section of the build page (#2312): which
 * stamps it lists, in which order, and the strip of their last runs.
 *
 * A validation is an item of `Build.validations`: `{validationStamp, runStatusCounts,
 * validationRuns}`, its runs newest first.
 */
import {NOT_RUN} from "@components/builds/validations/validationStatusFilters";

/**
 * Number of runs of a stamp loaded for its strip.
 */
export const STRIP_SIZE = 20

const latestRun = (validation) => validation.validationRuns?.[0]

/**
 * Has the latest run passed? Read from the counts of the stamp, whose statuses carry the `passed`
 * flag, the status of a run loaded by `ValidationRunTableContent` not having it.
 */
const latestPassed = (validation, latest) => {
    const statusId = latest.lastStatus?.statusID?.id
    const counted = (validation.runStatusCounts ?? []).find(it => it.statusID.id === statusId)
    return counted?.statusID?.passed ?? latest.lastStatus?.statusID?.passed
}

const tier = (validation) => {
    const latest = latestRun(validation)
    if (!latest) {
        return 2
    } else if (latestPassed(validation, latest) === false) {
        return 0
    } else {
        return 1
    }
}

const isStampShown = (selected, validation) => {
    if (selected.length === 0) {
        return true
    } else if (!latestRun(validation)) {
        return selected.includes(NOT_RUN)
    } else {
        return (validation.runStatusCounts ?? []).some(it => it.count > 0 && selected.includes(it.statusID.id))
    }
}

/**
 * The rows of the view: the stamps kept by the quick filters - those with a run in a selected
 * status, `NOT_RUN` for those without a run - ordered with first the stamps whose latest run has
 * not passed, then the other stamps with runs, then the stamps without a run. Within a tier, the
 * order of the branch's stamps is kept.
 *
 * @param validations `Build.validations`
 * @param selected Selected quick filters, empty for All
 * @return The validations to list, ordered
 */
export function stampRows(validations, selected) {
    return (validations ?? [])
        .filter(it => isStampShown(selected, it))
        .map((it, index) => ({it, index}))
        .sort((a, b) => (tier(a.it) - tier(b.it)) || (a.index - b.index))
        .map(({it}) => it)
}

/**
 * Total number of runs of a stamp on the build, loaded or not.
 */
export function runCount(validation) {
    return (validation.runStatusCounts ?? []).reduce((total, it) => total + it.count, 0)
}

/**
 * Number of runs in the history of a stamp: its runs in the selected statuses (all of them for an
 * empty selection), but its latest run, already shown on its row.
 *
 * @param validation Item of `Build.validations`
 * @param selected Selected quick filters, empty for All
 */
export function historyCount(validation, selected) {
    const latestStatus = latestRun(validation)?.lastStatus?.statusID?.id
    if (!latestStatus) {
        return 0
    }
    const inSelection = (statusId) => selected.length === 0 || selected.includes(statusId)
    const count = (validation.runStatusCounts ?? [])
        .filter(it => inSelection(it.statusID.id))
        .reduce((total, it) => total + it.count, 0)
    return inSelection(latestStatus) ? count - 1 : count
}

/**
 * The runs of the strip of a stamp: its `STRIP_SIZE` last runs, oldest first.
 */
export function stripRuns(validation) {
    return (validation.validationRuns ?? []).slice(0, STRIP_SIZE).reverse()
}

/**
 * Text of the strip for assistive technologies, the most frequent status first, and the most
 * recent one among equals - for example `Last 20 runs of SOAK.TEST: 17 passed, 3 failed`.
 *
 * @param stampName Name of the stamp
 * @param runs Runs of the strip
 */
export function stripSummary(stampName, runs) {
    const counts = []
    // Newest first, so that the most recent status comes first among equal counts
    const newestFirst = [...runs].reverse()
    newestFirst.forEach(run => {
        const name = (run.lastStatus?.statusID?.name ?? 'Unknown').toLowerCase()
        const count = counts.find(it => it.name === name)
        if (count) {
            count.count++
        } else {
            counts.push({name, count: 1})
        }
    })
    if (runs.length === 1) {
        return `Last run of ${stampName}: ${counts[0].name}`
    }
    const details = counts
        .map((it, index) => ({...it, index}))
        .sort((a, b) => (b.count - a.count) || (a.index - b.index))
        .map(it => `${it.count} ${it.name}`)
        .join(', ')
    return `Last ${runs.length} runs of ${stampName}: ${details}`
}
