package net.nemerosa.ontrack.extension.notifications.polling

import net.nemerosa.ontrack.extension.notifications.NotificationsJobs
import net.nemerosa.ontrack.extension.notifications.channels.NotificationResultType
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecordResult
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecordingService
import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.job.orchestrator.JobOrchestratorSupplier
import net.nemerosa.ontrack.model.security.SecurityService
import org.springframework.stereotype.Component

/**
 * Ends the background waits whose poll messages were lost (#2157): an asynchronous record still polled
 * after its deadline, plus a [grace period][GRACE_SECONDS], is an error. Nothing is posted again, so
 * that a wait is never polled twice.
 *
 * Only the records with a [polling state][NotificationPollingState] are concerned.
 */
@Component
class NotificationPollingAbandonedJob(
    private val notificationRecordingService: NotificationRecordingService,
    private val securityService: SecurityService,
    private val clock: NotificationPollingClock,
) : JobOrchestratorSupplier {

    override val jobRegistrations: Collection<JobRegistration>
        get() = listOf(
            JobRegistration(
                job = createJob(),
                schedule = Schedule.everyMinutes(INTERVAL_MINUTES),
            )
        )

    /**
     * Marks the abandoned records as errors.
     *
     * @return Number of records marked as errors
     */
    fun abandon(): Int = securityService.asAdmin {
        val limit = clock.now().minusSeconds(GRACE_SECONDS)
        notificationRecordingService.findAbandonedPolledRecords(limit).count { record ->
            notificationRecordingService.updateResult(
                record.id,
                NotificationRecordResult(
                    type = NotificationResultType.ERROR,
                    message = MESSAGE,
                    output = record.result.output,
                )
            )
        }
    }

    private fun createJob() = object : Job {

        override val key: JobKey
            get() = NotificationsJobs.category
                .getType("polling-abandoned").withName("Abandoned notification waits")
                .getKey("main")

        override val task
            get() = JobRun {
                abandon()
            }

        override val description: String
            get() = "Ending the abandoned waits of notifications"

        override val isDisabled: Boolean get() = false
    }

    companion object {
        /**
         * Grace period after the deadline
         */
        const val GRACE_SECONDS = 300L

        /**
         * Interval between two runs of the job
         */
        const val INTERVAL_MINUTES = 5L

        /**
         * Message of the error
         */
        const val MESSAGE = "Abandoned: no poll before the deadline."
    }
}
