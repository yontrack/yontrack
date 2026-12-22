package net.nemerosa.ontrack.extension.casc

import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.model.support.JobProvider
import org.springframework.stereotype.Component

/**
 * Job to regularly reload the CasC locations.
 */
@Component
class CascReloadingJob(
    private val cascConfigurationProperties: CascConfigurationProperties,
    private val cascLoadingService: CascLoadingService,
) : JobProvider {
    override val startingJobs get() =
        if (cascConfigurationProperties.enabled && cascConfigurationProperties.reloading.enabled) {
            listOf(
                JobRegistration(
                    createCascReloadingJob(),
                    if (cascConfigurationProperties.reloading.cron.isNotBlank()) {
                        Schedule.cron(cascConfigurationProperties.reloading.cron)
                    } else {
                        Schedule.NONE
                    }
                )
            )
        } else {
            emptyList()
        }

    private fun createCascReloadingJob() = object : Job {

        override val key: JobKey get() =
            JobCategory.CORE.getType("casc").withName("CasC")
                .getKey("reloading")

        override val task get() = JobRun {
            cascLoadingService.load()
        }

        override val description: String get() = "Reloading the Casc configuration"

        override val isDisabled: Boolean get() = !cascConfigurationProperties.enabled
    }
}