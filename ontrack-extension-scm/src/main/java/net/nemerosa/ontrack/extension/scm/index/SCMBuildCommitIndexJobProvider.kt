package net.nemerosa.ontrack.extension.scm.index

import net.nemerosa.ontrack.extension.scm.SCMJobs
import net.nemerosa.ontrack.extension.scm.service.SCMDetector
import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.model.structure.StructureService
import net.nemerosa.ontrack.model.support.JobProvider
import org.springframework.stereotype.Component

@Component
class SCMBuildCommitIndexJobProvider(
    private val structureService: StructureService,
    private val scmBuildCommitIndexService: SCMBuildCommitIndexService,
    private val scmDetector: SCMDetector,
) : JobProvider {

    override val startingJobs: Collection<JobRegistration> get() =
        listOf(
            JobRegistration(
                createSCMBuildCommitIndexJob(),
                Schedule.EVERY_DAY,
            ),
            JobRegistration(
                createSCMBuildCommitIndexCleanupJob(),
                Schedule.NONE,
            ),
        )

    private fun createSCMBuildCommitIndexJob() = object : Job {
        override val key: JobKey get() =
            SCMJobs.category
                .getType("build-commit-index").withName("SCM Build Commit Indexes")
                .getKey("indexation")

        override val task get() = JobRun { listener ->
            val projects = structureService.projectList
            projects.forEach { project ->
                listener.message("Indexation of SCM build/commit links for ${project.name}...")
                val count = scmBuildCommitIndexService.indexBuildCommits(project)
                if (count < 0) {
                    listener.message("Indexation of SCM build/commit links for ${project.name}: not possible for this project.")
                } else {
                    listener.message("Indexation of SCM build/commit links for ${project.name}: $count commits indexed.")
                }
            }
        }

        override val description: String get() = "SCM Build Commit Indexation"

        override val isDisabled: Boolean get() = false

    }

    private fun createSCMBuildCommitIndexCleanupJob() = object : Job {
        override val key: JobKey get() =
            SCMJobs.category
                .getType("build-commit-index").withName("SCM Build Commit Indexes")
                .getKey("cleanup")

        override val task get() = JobRun { listener ->
            listener.message("Clearing the SCM build/commit links for all projects...")
            scmBuildCommitIndexService.clearBuildCommits()
        }

        override val description: String get() = "SCM Build Commit Index Cleanup"

        override val isDisabled: Boolean get() = false

    }

}