/**
 * Counting the validation runs of a build for one validation stamp (#2278).
 *
 * Each run counts by its last status: passed for the statuses which pass (`PASSED`, `FIXED`),
 * warning for `WARNING`, failed for all the others.
 */

/**
 * Bucket of a status: `passed`, `warning` or `failed`.
 */
export const bucketOf = (statusID) => {
    if (statusID?.passed) return 'passed'
    if (statusID?.id === 'WARNING') return 'warning'
    return 'failed'
}

const noCounts = () => ({passed: 0, warning: 0, failed: 0, total: 0})

/**
 * Counts per bucket.
 *
 * @param runStatusCounts List of `{statusID, count}`, as given by `Validation.runStatusCounts`
 * @return `{passed, warning, failed, total}`
 */
export const bucketCounts = (runStatusCounts) => {
    const counts = noCounts()
    ;(runStatusCounts ?? []).forEach(({statusID, count}) => {
        counts[bucketOf(statusID)] += count
        counts.total += count
    })
    return counts
}

/**
 * Counts per bucket of the runs before the latest one.
 *
 * @param runStatusCounts List of `{statusID, count}` of all the runs
 * @param latestStatusID Last status of the latest run, which is left out
 * @return `{passed, warning, failed, total}`
 */
export const earlierCounts = (runStatusCounts, latestStatusID) => {
    const counts = bucketCounts(runStatusCounts)
    const bucket = bucketOf(latestStatusID)
    if (counts[bucket] > 0) {
        counts[bucket] -= 1
        counts.total -= 1
    }
    return counts
}

/**
 * Pass rate, in percent, rounded; `null` without any run.
 */
export const passRate = ({passed, total}) => total > 0 ? Math.round(100 * passed / total) : null

/**
 * Text for the accessible name of a cell, e.g. "4 earlier warnings, 2 earlier failures"; empty
 * without any earlier warning or failure.
 */
export const earlierCountsText = ({warning, failed}) => {
    const parts = []
    if (warning > 0) parts.push(`${warning} earlier ${warning === 1 ? 'warning' : 'warnings'}`)
    if (failed > 0) parts.push(`${failed} earlier ${failed === 1 ? 'failure' : 'failures'}`)
    return parts.join(', ')
}
