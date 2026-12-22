package net.nemerosa.ontrack.extension.git.service

import net.nemerosa.ontrack.extension.git.GitConfigProperties
import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.model.support.JobProvider
import org.springframework.stereotype.Component

/**
 * Job to cleanup existing indexations: run on one replica, it resets the clones of every replica,
 * which each makes them again on its next use (#2085).
 */
@Component
class GitIndexationCleanupJob(
    private val gitConfigProperties: GitConfigProperties,
    private val gitCloneGenerationService: GitCloneGenerationService,
) : JobProvider {

    override val startingJobs get() = if (gitConfigProperties.indexation.cleanup.enabled) {
        listOf(
            createGitIndexationCleanupJobRegistration()
        )
    } else {
        emptyList()
    }

    private fun createGitIndexationCleanupJobRegistration() = JobRegistration(
        createGitIndexationCleanupJob(),
        if (gitConfigProperties.indexation.cleanup.cron.isNotBlank()) {
            Schedule.cron(gitConfigProperties.indexation.cleanup.cron)
        } else {
            Schedule.NONE
        }
    )

    private fun createGitIndexationCleanupJob() = object : Job {

        override val key: JobKey get() =
            GIT_JOB_CATEGORY.getType("indexation-cleanup").withName("Git Indexation Cleanup")
                .getKey("main")

        override val task get() = JobRun {
            gitCloneGenerationService.resetAll()
        }

        override val description: String get() = "Resetting all Git indexations."

        override val isDisabled: Boolean get() = false

    }

}