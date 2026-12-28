import {EXPECTATION_DISPLAY} from "@components/branches/validationExpectations";

/**
 * Status of a row whose level the build has.
 */
export const GRANTED = 'GRANTED'

/**
 * Status of a row whose level the build does not have, and which has no auto promotion: it has no
 * state of its own.
 */
export const NOT_GRANTED = 'NOT_GRANTED'

/**
 * The rows of the Promotions section of the build page (#2307): one per promotion level of the branch,
 * in the branch's order, whatever their state - a level is never left out (rule 1 of #2307).
 *
 * @param promotionLevels Promotion levels of the branch, in the branch's order
 * @param promotionRuns Promotion runs of the build, all of them
 * @param conditions Auto promotion conditions of the levels not granted, by promotion level ID, with
 * their state for the build (`Build.autoPromotionConditions`): `null` for a level without auto
 * promotion, `undefined` while not known
 * @return Rows, each having its `promotionLevel`, its `runs` (latest first), its `latestRun` (or null),
 * its `status` - `GRANTED`, a `NotGrantedPromotionState`, `NOT_GRANTED`, or `undefined` while not
 * known - and its `conditions` when not granted
 */
export const buildPromotionRows = ({promotionLevels, promotionRuns, conditions = {}}) =>
    promotionLevels.map(promotionLevel => {
        const runs = promotionRuns
            .filter(run => String(run.promotionLevel.id) === String(promotionLevel.id))
            .sort((a, b) => (b.creation?.time ?? '').localeCompare(a.creation?.time ?? ''))
        if (runs.length > 0) {
            return {promotionLevel, runs, latestRun: runs[0], status: GRANTED}
        }
        const levelConditions = conditions[promotionLevel.id]
        let status
        if (levelConditions === null) {
            status = NOT_GRANTED
        } else if (levelConditions) {
            status = levelConditions.state ?? NOT_GRANTED
        }
        return {promotionLevel, runs, latestRun: null, status, conditions: levelConditions}
    })

/**
 * One short fact about the conditions of a level not granted, for its row: what stands between the
 * build and the level - "2 failed · 1 not run" - or null when nothing is known, or nothing is left.
 *
 * Built from the same fields as the popover's summary, so that the row never says something the
 * popover does not.
 *
 * @param conditions Auto promotion conditions of the level with their state for the build
 */
export const notGrantedFact = (conditions) => {
    if (!conditions) return null
    const validationStamps = conditions.validationStamps ?? []
    const promotionLevels = conditions.promotionLevels ?? []
    const parts = []
    const failed = validationStamps.filter(it => it.failed).length
    if (failed > 0) parts.push(`${failed} failed`)
    // Expected and not reported yet (#2283, #2284), in the order of their display
    Object.keys(EXPECTATION_DISPLAY).forEach(expectation => {
        const count = validationStamps.filter(it => !it.lastRun && it.expectation === expectation).length
        if (count > 0) parts.push(`${count} ${EXPECTATION_DISPLAY[expectation].label.toLowerCase()}`)
    })
    const notRun = validationStamps.filter(it => !it.lastRun && !it.expectation).length
    if (notRun > 0) parts.push(`${notRun} not run`)
    const missingPromotions = promotionLevels.filter(it => !it.promotionRun).length
    if (missingPromotions > 0) {
        parts.push(`${missingPromotions} ${missingPromotions === 1 ? 'promotion' : 'promotions'} missing`)
    }
    return parts.length > 0 ? parts.join(' · ') : null
}

/**
 * Whether all the conditions of the auto promotion of a level are met, for its promote action to be
 * tinted (#2307) - the promotion then only waits for the auto promotion, or for a person.
 */
export const allConditionsMet = (conditions) => {
    if (!conditions) return false
    const validationStamps = conditions.validationStamps ?? []
    const promotionLevels = conditions.promotionLevels ?? []
    return (validationStamps.length > 0 || promotionLevels.length > 0) &&
        validationStamps.every(it => it.passed) &&
        promotionLevels.every(it => it.promotionRun)
}
