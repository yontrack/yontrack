package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.model.support.JobProvider
import org.springframework.stereotype.Component

/**
 * Scan of the stuck validations of the active branches (#2293), every 5 minutes, once for the cluster.
 */
@Component
class ValidationStuckAlertJob(
    private val validationStuckAlertService: ValidationStuckAlertService,
) : JobProvider, Job {

    override val startingJobs: Collection<JobRegistration> get() = listOf(
        JobRegistration(this, Schedule.everyMinutes(INTERVAL_MINUTES))
    )

    override val key: JobKey get() = JOB_TYPE.getKey("scan")

    override val description: String get() = "Alerts on the stuck validations of the active branches"

    override val isDisabled: Boolean get() = false

    override val task get() = JobRun { listener ->
        val scan = validationStuckAlertService.scan()
        listener.message(
            "${scan.branches} branch(es) scanned, ${scan.notified} stuck validation(s) notified, " +
                    "${scan.recorded} recorded without notification"
        )
    }

    companion object {
        /**
         * Interval between two scans
         */
        const val INTERVAL_MINUTES = 5L

        private val JOB_TYPE: JobType = JobCategory.of("validation").withName("Validations")
            .getType("stuck-alerts").withName("Alerts on stuck validations")
    }
}
