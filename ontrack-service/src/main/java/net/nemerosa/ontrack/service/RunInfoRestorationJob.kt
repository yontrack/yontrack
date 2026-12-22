package net.nemerosa.ontrack.service

import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.model.metrics.MetricsReexportJobProvider
import net.nemerosa.ontrack.model.structure.RunInfoService
import net.nemerosa.ontrack.model.support.JobProvider
import net.nemerosa.ontrack.model.support.RestorationJobs
import org.springframework.stereotype.Component

/**
 * Job used to re-export all run infos into registered listeners.
 */
@Component
class RunInfoRestorationJob(
        private val runInfoService: RunInfoService
): JobProvider, Job, MetricsReexportJobProvider {

    override val startingJobs: Collection<JobRegistration> get() =
            listOf(
                    JobRegistration(
                            this,
                            Schedule.NONE // Manually only
                    )
            )

    override val isDisabled: Boolean get() = false

    override fun getReexportJobKey(): JobKey = key

    override val key: JobKey get() =
            RestorationJobs.RESTORATION_JOB_TYPE.getKey("run-info-restoration")

    override val description: String get() = "Run Info Restoration"

    override val task get() = JobRun { listener ->
        runInfoService.restore {
            listener.message(it)
        }
    }

}