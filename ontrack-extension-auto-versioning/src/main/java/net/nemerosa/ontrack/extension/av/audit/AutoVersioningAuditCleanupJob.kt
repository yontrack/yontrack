package net.nemerosa.ontrack.extension.av.audit

import net.nemerosa.ontrack.extension.av.AutoVersioningJobs
import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.model.support.JobProvider
import org.springframework.stereotype.Component

@Component
class AutoVersioningAuditCleanupJob(
    private val autoVersioningAuditCleanupService: AutoVersioningAuditCleanupService,
) : JobProvider {

    override val startingJobs get() = listOf(
        JobRegistration(
            createAutoVersioningAuditCleanupJob(),
            Schedule.EVERY_DAY
        )
    )

    private fun createAutoVersioningAuditCleanupJob() = object : Job {

        override val key: JobKey get() =
            AutoVersioningJobs.category
                .getType("auto-versioning-audit-cleanup")
                .withName("Auto versioning audit cleanup")
                .getKey("main")

        override val task get() = JobRun { listener ->
            val count = autoVersioningAuditCleanupService.cleanup()
            listener.message("Number of non-running audit entries having been removed: ${count.nonRunning}")
            listener.message("Number of audit entries having been removed, whatever their running state: ${count.anyState}")
        }

        override val description: String get() = "Cleanup of old auto versioning requests audit entries"

        override val isDisabled: Boolean get() = false

    }

}