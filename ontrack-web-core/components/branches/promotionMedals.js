import {DEFAULT_NOT_GRANTED_STATE} from "@components/promotionLevels/notGrantedPromotionStates";

/**
 * The medals of a build in the branch builds view, in the branch's order of promotion levels, so that
 * a medal stays in place when its level gets granted.
 *
 * A granted level is drawn by its run, and a level not granted only when the branch shows these medals
 * and it has an auto promotion, since this is what its medal has to show. A run whose level is not
 * known (yet) still gets its medal, after the others: the levels are loaded apart from the builds.
 *
 * @param promotionLevels Promotion levels of the branch, in the branch's order
 * @param promotionRuns Promotion runs of the build
 * @param notGrantedMedals Whether the branch shows the levels not granted (`Branch.notGrantedMedals`)
 * @param notGrantedPromotions State of each level not granted (`Build.notGrantedPromotions`, #2280): a
 * level whose state is not known (yet) is missing
 * @return Medals, each one having a `key`, its `position` and either a `run` or a `promotionLevel` not
 * granted, with its `state` (`FAILED` or `MISSING`)
 */
export const promotionMedals = ({promotionLevels, promotionRuns, notGrantedMedals, notGrantedPromotions}) => {
    const positions = new Map(promotionLevels.map((promotionLevel, index) => [promotionLevel.id, index]))
    const positionOf = id => positions.get(id) ?? promotionLevels.length
    const granted = new Set(promotionRuns.map(run => run.promotionLevel.id))
    const states = new Map((notGrantedPromotions ?? []).map(it => [String(it.promotionLevel.id), it.state]))
    return [
        ...promotionRuns.map(run => ({
            key: `run-${run.id}`,
            position: positionOf(run.promotionLevel.id),
            run,
        })),
        ...promotionLevels
            .filter(promotionLevel => notGrantedMedals && promotionLevel.autoPromotionConditions && !granted.has(promotionLevel.id))
            .map(promotionLevel => ({
                key: `level-${promotionLevel.id}`,
                position: positionOf(promotionLevel.id),
                promotionLevel,
                state: states.get(String(promotionLevel.id)) ?? DEFAULT_NOT_GRANTED_STATE,
            })),
    ].sort((a, b) => a.position - b.position)
}
