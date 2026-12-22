package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.model.structure.*
import org.springframework.stereotype.Service

@Service
class AutoPromotionConditionsServiceImpl(
    private val propertyService: PropertyService,
    private val structureService: StructureService,
    private val validationRunService: ValidationRunService,
    private val validationExpectationService: ValidationExpectationService,
) : AutoPromotionConditionsService {

    override fun getConditions(promotionLevel: PromotionLevel): AutoPromotionConditions? =
        effectivePropertyOf(promotionLevel)?.let { (property, effective) ->
            AutoPromotionConditions(
                include = property.include,
                exclude = property.exclude,
                autoRevoke = property.autoRevoke,
                validationStamps = effective.validationStamps,
                promotionLevels = effective.promotionLevels,
            )
        }

    override fun getBuildConditions(promotionRun: PromotionRun): AutoPromotionBuildConditions? =
        getBuildConditions(promotionRun.build, promotionRun.promotionLevel)

    override fun getBuildConditions(build: Build, promotionLevel: PromotionLevel): AutoPromotionBuildConditions? {
        if (promotionLevel.branch.id != build.branch.id) {
            throw AutoPromotionConditionsBranchMismatchException(build, promotionLevel)
        }
        return effectivePropertyOf(promotionLevel)?.let { effectiveProperty ->
            val granted = structureService.getLastPromotionRunForBuildAndPromotionLevel(build, promotionLevel).isPresent
            buildConditions(build, effectiveProperty, granted)
        }
    }

    override fun getNotGrantedPromotions(
        build: Build,
        expectations: BranchValidationExpectations?,
    ): List<NotGrantedPromotion> {
        val branchId = build.branch.id
        val actualExpectations by lazy { expectations ?: validationExpectationService.getBranchExpectations(build.branch) }
        // Read once for all the levels of the branch
        val branchValidationStamps = structureService.getValidationStampListForBranch(branchId)
        val branchPromotionLevels = structureService.getPromotionLevelListForBranch(branchId)
        val granted = structureService.getLastPromotionRunsForBuild(build, branchPromotionLevels).map { it.promotionLevel.id }.toSet()
        return branchPromotionLevels
            .filter { it.id !in granted }
            .mapNotNull { promotionLevel ->
                effectivePropertyOf(promotionLevel, branchValidationStamps, branchPromotionLevels)
                    ?.let { (_, effective) ->
                        // Only the validations decide the state: the required promotions are not read
                        NotGrantedPromotion(
                            promotionLevel = promotionLevel,
                            state = NotGrantedPromotionState.of(validationStampConditions(build, effective, actualExpectations)),
                        )
                    }
            }
    }

    private fun buildConditions(
        build: Build,
        effectiveProperty: EffectiveProperty,
        granted: Boolean,
    ): AutoPromotionBuildConditions {
        val (property, effective) = effectiveProperty
        val validationStamps = validationStampConditions(
            build,
            effective,
            // Granted or not, so that a validation reads the same in every popover (#2283)
            validationExpectationService.getBranchExpectations(build.branch),
        )
        return AutoPromotionBuildConditions(
            include = property.include,
            exclude = property.exclude,
            autoRevoke = property.autoRevoke,
            state = if (granted) null else NotGrantedPromotionState.of(validationStamps),
            validationStamps = validationStamps,
            promotionLevels = effective.promotionLevels.map { pl ->
                AutoPromotionPromotionLevelCondition(
                    promotionLevel = pl,
                    promotionRun = structureService.getLastPromotionRunForBuildAndPromotionLevel(build, pl)
                        .orElse(null),
                )
            },
        )
    }

    private fun validationStampConditions(
        build: Build,
        effective: AutoPromotionEffectivePrerequisites,
        expectations: BranchValidationExpectations,
    ): List<AutoPromotionValidationStampCondition> =
        effective.validationStamps.map { vs ->
            AutoPromotionValidationStampCondition(
                validationStamp = vs,
                lastRun = structureService.getValidationRunsForBuildAndValidationStamp(
                    build = build,
                    validationStamp = vs,
                    offset = 0,
                    count = 1,
                ).firstOrNull(),
                // Same rule as the auto promotion itself
                passed = validationRunService.isValidationRunPassedForAutoPromotion(build, vs),
                expectation = expectations.stateOf(build, vs.id()),
            )
        }

    /**
     * Auto promotion property of the promotion level, with what it requires on its branch - `null`
     * when the promotion level has no auto promotion.
     */
    private fun effectivePropertyOf(
        promotionLevel: PromotionLevel,
        branchValidationStamps: List<ValidationStamp>? = null,
        branchPromotionLevels: List<PromotionLevel>? = null,
    ): EffectiveProperty? {
        val property = propertyService.getPropertyValue(promotionLevel, AutoPromotionPropertyType::class.java)
        if (property == null || property.isEmpty()) return null
        val branchId = promotionLevel.branch.id
        return EffectiveProperty(
            property = property,
            effective = AutoPromotionEffectivePrerequisites.of(
                property = property,
                branchValidationStamps = branchValidationStamps
                    ?: structureService.getValidationStampListForBranch(branchId),
                branchPromotionLevels = branchPromotionLevels
                    ?: structureService.getPromotionLevelListForBranch(branchId),
            ),
        )
    }

    private data class EffectiveProperty(
        val property: AutoPromotionProperty,
        val effective: AutoPromotionEffectivePrerequisites,
    )
}
