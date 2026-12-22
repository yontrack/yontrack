package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.PromotionLevel
import net.nemerosa.ontrack.model.structure.PromotionRun

/**
 * Exposes the conditions of an auto promotion, as [AutoPromotionPrerequisites] evaluates them.
 *
 * These are the *current* conditions and states: the auto promotion property is not versioned, so
 * this is not a record of what triggered a given promotion.
 */
interface AutoPromotionConditionsService {

    /**
     * Conditions of the auto promotion of a promotion level, or `null` when it has none.
     */
    fun getConditions(promotionLevel: PromotionLevel): AutoPromotionConditions?

    /**
     * Conditions of the auto promotion of the run's promotion level, with their state for the run's
     * build, or `null` when the promotion level has no auto promotion.
     */
    fun getBuildConditions(promotionRun: PromotionRun): AutoPromotionBuildConditions?

    /**
     * Conditions of the auto promotion of a promotion level, with their state for a build, whether
     * the build is promoted to this level or not - `null` when the promotion level has no auto promotion.
     *
     * @throws AutoPromotionConditionsBranchMismatchException When the promotion level is not on the
     * build's branch
     */
    fun getBuildConditions(build: Build, promotionLevel: PromotionLevel): AutoPromotionBuildConditions?

    /**
     * Auto-promoted levels of the build's branch which the build does not have, in branch order, with
     * their state (#2280). A level without auto promotion is not listed.
     *
     * @param build Build to get the levels of
     * @param expectations Expected validations of the build's branch (#2283), computed when `null` - a
     * caller listing several builds of a branch computes them once and passes them
     */
    fun getNotGrantedPromotions(
        build: Build,
        expectations: BranchValidationExpectations? = null,
    ): List<NotGrantedPromotion>
}
