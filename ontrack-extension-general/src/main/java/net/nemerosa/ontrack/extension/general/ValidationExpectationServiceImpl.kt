package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.model.security.ProjectView
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.PropertyService
import net.nemerosa.ontrack.model.structure.StructureService
import net.nemerosa.ontrack.model.structure.ValidationRunStartService
import org.springframework.stereotype.Service

@Service
class ValidationExpectationServiceImpl(
    private val securityService: SecurityService,
    private val structureService: StructureService,
    private val propertyService: PropertyService,
    private val validationExpectationRepository: ValidationExpectationRepository,
    private val validationRunStartService: ValidationRunStartService,
) : ValidationExpectationService {

    override fun getBranchExpectations(branch: Branch): BranchValidationExpectations {
        securityService.checkProjectFunction(branch, ProjectView::class.java)
        val builds = validationExpectationRepository.getLatestBuilds(branch.id(), ValidationExpectations.TRACKED_BUILDS)
        if (builds.isEmpty()) {
            return BranchValidationExpectations(emptyMap())
        }
        val fromBuildId = builds.minOf { it.id }
        val runs = validationExpectationRepository.getRunTimes(branch.id(), fromBuildId)
        // Starts reported by the pipelines (#2291), per stamp, then per build, with the first run after each
        val starts = mutableMapOf<Int, MutableMap<Int, ValidationStartTime>>()
        val branchStarts = validationRunStartService.getBranchValidationRunStarts(branch, fromBuildId)
        if (branchStarts.isNotEmpty()) {
            val reported = validationExpectationRepository.getRunTimesAfterStarts(branch.id(), fromBuildId)
            branchStarts.forEach { start ->
                starts.getOrPut(start.validationStampId) { mutableMapOf() }[start.buildId] = ValidationStartTime(
                    startedAt = start.signature.time,
                    url = start.url,
                    reportedAt = reported[start.validationStampId]?.get(start.buildId),
                )
            }
        }
        val validationStamps = structureService.getValidationStampListForBranch(branch.id)
        val promotionLevels = structureService.getPromotionLevelListForBranch(branch.id)
        // Names of the auto-promoted levels requiring each stamp
        val requiredBy = mutableMapOf<Int, MutableList<String>>()
        promotionLevels.forEach { pl ->
            val property = propertyService.getPropertyValue(pl, AutoPromotionPropertyType::class.java)
            if (property != null && !property.isEmpty()) {
                AutoPromotionEffectivePrerequisites.of(property, validationStamps, promotionLevels)
                    .validationStamps
                    .forEach { vs -> requiredBy.getOrPut(vs.id()) { mutableListOf() } += pl.name }
            }
        }
        val stamps = validationStamps.map { vs ->
            val property = propertyService.getPropertyValue(vs, ValidationSchedulePropertyType::class.java)
            ExpectedStamp(
                id = vs.id(),
                requiredBy = requiredBy[vs.id()] ?: emptyList(),
                // A stored schedule which no longer parses is ignored, rather than failing the branch
                schedule = property?.let { runCatching { it.schedule() }.getOrNull() },
                runsOn = property?.effectiveRunsOn() ?: ValidationScheduleRunsOn.SAME_BUILD,
                timeoutMinutes = propertyService.getPropertyValue(vs, ValidationTimeoutPropertyType::class.java)
                    ?.minutes?.toLong(),
            )
        }
        return BranchValidationExpectations(
            ValidationExpectations.compute(Time.now(), builds, runs, stamps, starts)
        )
    }
}
