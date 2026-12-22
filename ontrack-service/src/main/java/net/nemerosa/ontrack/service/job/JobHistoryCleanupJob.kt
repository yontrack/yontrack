package net.nemerosa.ontrack.service.job

import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.model.job.JobHistoryService
import net.nemerosa.ontrack.model.support.JobProvider
import org.springframework.stereotype.Component

@Component
class JobHistoryCleanupJob(
    private val jobHistoryService: JobHistoryService,
) : JobProvider {
    override val startingJobs: Collection<JobRegistration> get() = listOf(
        JobRegistration(
            job = createJobHistoryCleanupJob(),
            schedule = Schedule.EVERY_DAY,
        )
    )

    private fun createJobHistoryCleanupJob() = object : Job {

        override val key: JobKey get() =
            JobCategory.CORE.getType("jobs").withName("Jobs").getKey("history-cleanup")

        override val task get() = JobRun {
            jobHistoryService.cleanup()
        }

        override val description: String get() = "Cleanup of job histories"

        override val isDisabled: Boolean get() = false
    }
}