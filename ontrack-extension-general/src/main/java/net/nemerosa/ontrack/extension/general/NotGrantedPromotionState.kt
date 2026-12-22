package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.common.api.APIDescription
import net.nemerosa.ontrack.model.structure.PromotionLevel

/**
 * State of an auto-promoted level which a build does not have (#2280). It is computed from the
 * conditions of the auto promotion whenever it is asked for, and never stored.
 *
 * The values are declared in **precedence order**: when several states apply, the first one is the
 * state of the promotion. A state added later takes its place in this order.
 */
@APIDescription(
    "State of an auto-promoted level which a build does not have, the first of these values which applies: " +
            "FAILED when the latest run of a required validation does not pass, BLOCKED when a required validation " +
            "is stuck, PENDING when a required validation is in flight, MISSING otherwise."
)
enum class NotGrantedPromotionState {

    /**
     * The latest run of at least one required validation does not count as passed for the auto
     * promotion.
     */
    FAILED,

    /**
     * A required validation is expected and stuck (#2283).
     */
    BLOCKED,

    /**
     * A required validation is expected and in flight (#2283).
     */
    PENDING,

    /**
     * Anything else: a required validation which has not run yet, or a required promotion which the
     * build does not have - whatever the state of the latter, so that a failure does not cascade.
     */
    MISSING;

    companion object {
        /**
         * State of a promotion not granted, from the state of its required validations.
         */
        fun of(validationStamps: List<AutoPromotionValidationStampCondition>): NotGrantedPromotionState =
            when {
                validationStamps.any { it.failed } -> FAILED
                validationStamps.any { it.expectation == ValidationExpectationState.STUCK } -> BLOCKED
                validationStamps.any { it.expectation == ValidationExpectationState.IN_FLIGHT } -> PENDING
                else -> MISSING
            }
    }
}

@APIDescription("Auto-promoted level which a build does not have, with its state")
data class NotGrantedPromotion(
    @APIDescription("Promotion level the build does not have")
    val promotionLevel: PromotionLevel,
    @APIDescription("State of the promotion for the build")
    val state: NotGrantedPromotionState,
)
