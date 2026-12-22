package net.nemerosa.ontrack.extension.stale

import net.nemerosa.ontrack.extension.api.ExtensionManager
import net.nemerosa.ontrack.extension.stale.StaleBranchStatus.Companion.min
import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.job.JobCategory.Companion.of
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.Project
import net.nemerosa.ontrack.model.structure.StructureService
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import kotlin.jvm.optionals.getOrNull

@Component
class StaleJobServiceImpl(
    extensionManager: ExtensionManager,
    private val structureService: StructureService
) : StaleJobService {

    private val logger: Logger = LoggerFactory.getLogger(StaleJobServiceImpl::class.java)

    private val checks: Set<StaleBranchCheck> by lazy {
        extensionManager.getExtensions(StaleBranchCheck::class.java).toSet()
    }

    override val jobRegistrations: Collection<JobRegistration>
        get() = structureService.projectList
            // ... which have a StaleProperty
            .filter { project -> isProjectEligible(project) }
            // ... and associates a job with them
            .map { project -> createStaleJob(project) }

    private fun isProjectEligible(project: Project) = checks.any { it.isProjectEligible(project) }

    protected fun createStaleJob(project: Project): JobRegistration = JobRegistration(
        object : Job {
            override val key: JobKey get() {
                return getStaleJobKey(project)
            }

            override val task: JobRun get() {
                return JobRun { runListener: JobRunListener -> detectAndManageStaleBranches(runListener, project) }
            }

            override val description: String get() {
                return "Detection and management of stale branches for " + project.name
            }

            override val isDisabled: Boolean get() {
                return project.isDisabled
            }

            override val isValid: Boolean get() = isProjectEligible(project)
        },
        Schedule.EVERY_DAY
    )

    protected fun getStaleJobKey(project: Project): JobKey {
        return STALE_BRANCH_JOB.getKey(project.id.toString())
    }

    override fun detectAndManageStaleBranches(runListener: JobRunListener, project: Project) {
        if (isProjectEligible(project)) {
            val context = DefaultStaleBranchCheckContext()

            val branches = context.getContext(StaleBranchCheckContext.ALL_BRANCHES) {
                structureService.getBranchesForProject(project.id)
            }

            branches.forEach { branch ->
                // Last build on this branch
                val lastBuild: Build? = structureService.getLastBuild(branch.id).getOrNull()
                detectAndManageStaleBranch(context, branch, lastBuild)
            }
        }
    }

    fun detectAndManageStaleBranch(context: StaleBranchCheckContext, branch: Branch, lastBuild: Build?) {
        logger.debug("[{}] Scanning branch for staleness", branch.entityDisplayName)
        // Gets all results
        val status: StaleBranchStatus? = checks.fold(null) { acc: StaleBranchStatus?, check: StaleBranchCheck ->
            if (check.isBranchEligible(branch)) {
                when (acc) {
                    null -> check.getBranchStaleness(context, branch, lastBuild)
                    StaleBranchStatus.KEEP -> StaleBranchStatus.KEEP
                    else -> min(acc, check.getBranchStaleness(context, branch, lastBuild))
                }
            } else {
                acc
            }
        }
        // Logging
        logger.debug("[{}] Branch staleness status: {}", branch.entityDisplayName, status)
        // Actions
        when (status) {
            StaleBranchStatus.DELETE -> structureService.deleteBranch(branch.id)
            StaleBranchStatus.DISABLE -> if (!branch.isDisabled) {
                structureService.disableBranch(branch)
            }
            // NUll or KEEP
            else -> {
            }
        }
    }

    companion object {
        val STALE_BRANCH_JOB: JobType = of("cleanup").withName("Cleanup")
            .getType("stale-branches").withName("Stale branches cleanup")
    }
}