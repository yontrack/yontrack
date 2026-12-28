/**
 * How the build page reads a build's journey (#2307): one row per slot, saying first of all
 * whether **this build** is deployed there.
 *
 * The journey strip's chips said it as "staging — Deployed" next to "production — Eligible", two
 * chips of the same shape and size: whether the build was there had to be read word by word.
 * A row answers the question first - *Deployed* or *Not deployed* - and qualifies it after.
 */

/**
 * Display of each journey state on a row:
 *
 * - `deployed` - whether this build is in the slot now: the one thing a row must say at a glance;
 * - `label` - the headline of the row's state;
 * - `detail` - what qualifies it, muted.
 */
export const environmentRowStates = {
    DEPLOYED: {deployed: true, label: 'Deployed', detail: 'this build is running here'},
    IN_PROGRESS: {deployed: false, label: 'Deploying', detail: 'a deployment of this build is under way'},
    SUPERSEDED: {deployed: false, label: 'Not deployed', detail: 'was deployed, replaced by a newer build'},
    ELIGIBLE: {deployed: false, label: 'Not deployed', detail: 'can be deployed'},
    NOT_ELIGIBLE: {deployed: false, label: 'Not deployed', detail: 'not eligible'},
}

/**
 * Display of a journey state, with a fallback for a state this UI does not know yet.
 */
export const environmentRowState = (state) =>
    environmentRowStates[state] ?? {deployed: false, label: state ?? 'Unknown', detail: ''}

/**
 * How many slots of the journey hold the build now, out of how many - the count of the section.
 *
 * @param {?Array} journey The entries of `Build.journey`
 * @return {{deployed: number, total: number}}
 */
export const deployedCount = (journey) => {
    const entries = journey ?? []
    return {
        deployed: entries.filter(entry => entry?.state === 'DEPLOYED').length,
        total: entries.length,
    }
}

/**
 * Whether the row of a journey entry links to its deployment: when the build is in the slot, on its
 * way there, or was there.
 */
export const hasPipelineLink = (entry) =>
    !!entry?.pipeline?.id && ['DEPLOYED', 'IN_PROGRESS', 'SUPERSEDED'].includes(entry.state)

/**
 * The build deployed in the slot of a journey entry now, when it is another build than the one of
 * the page - `null` when the slot holds this build, or nothing.
 *
 * @param {Object} entry One entry of `Build.journey`, with `slot.lastDeployedPipeline`
 * @param {?Object} build The build of the page, with its `id`
 * @return {?{build: Object, pipeline: Object}}
 */
export const otherDeployedBuild = (entry, build) => {
    const pipeline = entry?.slot?.lastDeployedPipeline
    if (!pipeline?.build) return null
    if (entry.state === 'DEPLOYED') return null
    if (build && String(pipeline.build.id) === String(build.id)) return null
    return {build: pipeline.build, pipeline}
}
