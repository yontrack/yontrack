package net.nemerosa.ontrack.service

import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.model.metrics.MetricsReexportJobProvider
import net.nemerosa.ontrack.model.structure.StructureService
import net.nemerosa.ontrack.model.support.JobProvider
import net.nemerosa.ontrack.model.support.RestorationJobs
import org.springframework.stereotype.Component

/**
 * Job to re-export all validation run data metrics.
 */
@Component
class ValidationRunDataMetricsRestorationJob(
        private val structureService: StructureService
) : JobProvider, Job, MetricsReexportJobProvider {

    override val startingJobs: Collection<JobRegistration> get() = listOf(
            JobRegistration(
                    this,
                    Schedule.NONE
            )
    )

    override val isDisabled: Boolean get() = false

    override fun getReexportJobKey() = key

    override val key: JobKey get() =
            RestorationJobs.RESTORATION_JOB_TYPE.getKey("validation-run-data-metrics-restoration")

    override val description: String get() = "Restoration of validation run data metrics"

    override val task get() = JobRun { listener ->
        structureService.restoreValidationRunDataMetrics {
            listener.message(it)
        }
    }

}