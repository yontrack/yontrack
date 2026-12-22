package net.nemerosa.ontrack.service

import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.StructureService
import net.nemerosa.ontrack.repository.StructureRepository
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * Gets each last build for each promotion level
 */
@Component
@Transactional
class PromotionLevelBuildFilterProvider(
    private val structureService: StructureService,
    private val structureRepository: StructureRepository,
) : AbstractPredefinedBuildFilterProvider() {

    override val type: String = PromotionLevelBuildFilterProvider::class.java.name

    override val name: String = "Last per promotion level"

    override fun filterBranchBuilds(branch: Branch, data: Any?): List<Build> {
        // Gets the list of promotion levels for this branch
        val promotionLevels = structureService.getPromotionLevelListForBranch(branch.id)
        // Index of promotion levels
        val index: MutableSet<Int> = promotionLevels.map { it.id() }.toMutableSet()
        // List of results
        val builds = mutableListOf<Build>()
        // Index of added builds
        val addedBuilds = mutableSetOf<Int>()
        // Looping over the builds until all promotion levels are filled in
        structureRepository.builds(branch) { build ->
            // Gets the promotions for this build
            val promotionRuns = structureRepository.getPromotionRunsForBuild(build)
            // For each promotion...
            promotionRuns.forEach { run ->
                val promotionLevelId = run.promotionLevel.id()
                if (index.contains(promotionLevelId)) {
                    index.remove(promotionLevelId)
                    if (!addedBuilds.contains(build.id())) {
                        builds.add(build)
                        addedBuilds.add(build.id())
                    }
                }
            }
            // Going on if index is not empty
            index.isNotEmpty()
        }
        // OK
        return builds
    }

}
