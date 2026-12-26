package net.nemerosa.ontrack.extension.scm.mock

import net.nemerosa.ontrack.extension.scm.branching.BranchingModel
import net.nemerosa.ontrack.extension.scm.branching.BranchingModelPropertyType
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.BranchModelMatcher
import net.nemerosa.ontrack.model.structure.BranchModelMatcherProvider
import net.nemerosa.ontrack.model.structure.Project
import net.nemerosa.ontrack.model.structure.PropertyService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component

/**
 * Branch model of a project on the mock SCM, for the tests and the demo: its branching model
 * property, matched on the SCM branch of each branch. A branch without any SCM branch is outside
 * of it.
 *
 * Unlike a Git project, a project on the mock SCM has no branch model by default — only when its
 * branching model property says which one. Every project on the mock SCM getting the default
 * model would set apart the feature branches of every test and demo project.
 */
@Component
@ConditionalOnProperty(
    prefix = "ontrack.config.extension.scm.mock",
    name = ["enabled"],
    havingValue = "true",
    matchIfMissing = false,
)
class MockSCMBranchModelMatcherProvider(
    private val propertyService: PropertyService,
) : BranchModelMatcherProvider {

    override fun getBranchModelMatcher(project: Project): BranchModelMatcher? {
        if (!propertyService.hasProperty(project, MockSCMProjectPropertyType::class.java)) return null
        val property = propertyService.getPropertyValue(project, BranchingModelPropertyType::class.java)
            ?: return null
        val branchingModel = BranchingModel(property.patterns)
        return object : BranchModelMatcher {
            override fun matches(branch: Branch): Boolean =
                propertyService.getPropertyValue(branch, MockSCMBranchPropertyType::class.java)
                    ?.name
                    ?.let { branchingModel.matches(it) }
                    ?: false
        }
    }
}
