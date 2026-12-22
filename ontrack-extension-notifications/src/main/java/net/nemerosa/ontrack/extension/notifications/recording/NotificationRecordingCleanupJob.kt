package net.nemerosa.ontrack.extension.notifications.recording

import net.nemerosa.ontrack.extension.notifications.NotificationsJobs
import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.job.orchestrator.JobOrchestratorSupplier
import net.nemerosa.ontrack.model.settings.CachedSettingsService
import org.springframework.stereotype.Component
import java.util.stream.Stream

@Component
class NotificationRecordingCleanupJob(
        private val cachedSettingsService: CachedSettingsService,
        private val notificationRecordingService: NotificationRecordingService,
) : JobOrchestratorSupplier {

    override val jobRegistrations: Collection<JobRegistration>
        get() = listOf(
                createNotificationRecordingCleanupJobRegistration()
        )

    private fun createNotificationRecordingCleanupJobRegistration() = JobRegistration(
            job = createNotificationRecordingCleanupJob(),
            schedule = Schedule.everySeconds(cachedSettingsService.getCachedSettings(NotificationRecordingSettings::class.java).cleanupIntervalSeconds),
    )

    private fun createNotificationRecordingCleanupJob() = object : Job {

        override val key: JobKey get() =
                NotificationsJobs.category
                        .getType("recording-cleanup").withName("Notification recordings cleanup")
                        .getKey("main")

        override val task get() = JobRun {
            val settings = cachedSettingsService.getCachedSettings(NotificationRecordingSettings::class.java)
            notificationRecordingService.clear(settings.retentionSeconds)
        }

        override val description: String get() =
                "Cleanup of notification recordings"

        override val isDisabled: Boolean get() = false
    }
}