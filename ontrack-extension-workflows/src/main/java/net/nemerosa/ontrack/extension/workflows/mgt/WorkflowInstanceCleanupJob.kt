package net.nemerosa.ontrack.extension.workflows.mgt

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.workflows.repository.WorkflowInstanceRepository
import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.model.settings.CachedSettingsService
import net.nemerosa.ontrack.model.support.JobProvider
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.temporal.ChronoUnit

@Component
class WorkflowInstanceCleanupJob(
    private val cachedSettingsService: CachedSettingsService,
    private val workflowInstanceRepository: WorkflowInstanceRepository,
) : JobProvider {
    override val startingJobs: Collection<JobRegistration> get() =
        listOf(
            createWorkflowInstanceCleanupJobRegistration()
        )

    private fun createWorkflowInstanceCleanupJobRegistration() = JobRegistration(
        job = createWorkflowInstanceCleanupJob(),
        schedule = Schedule.EVERY_DAY,
    )

    private fun createWorkflowInstanceCleanupJob() = object : Job {

        override val key: JobKey get() =
            WorkflowJobs.TYPE_CLEANUP.getKey("main")

        override val task get() = JobRun {
            val settings = cachedSettingsService.getCachedSettings(WorkflowSettings::class.java)
            val time = Time.now - Duration.of(settings.retentionDuration, ChronoUnit.MILLIS)
            workflowInstanceRepository.cleanup(time)
        }

        override val description: String get() = "Cleanup of workflow instances past their retention time"

        override val isDisabled: Boolean get() = false

    }
}