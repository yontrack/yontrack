package net.nemerosa.ontrack.extension.notifications.webhooks

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.model.settings.CachedSettingsService
import net.nemerosa.ontrack.model.support.JobProvider
import org.springframework.stereotype.Component

@Component
class WebhookDeliveriesCleanupJob(
    private val cachedSettingsService: CachedSettingsService,
    private val webhookExchangeService: WebhookExchangeService,
) : JobProvider {
    override val startingJobs get() = listOf(
        JobRegistration(
            createWebhookDeliveriesCleanupJob(),
            Schedule.EVERY_DAY
        )
    )

    private fun createWebhookDeliveriesCleanupJob() = object : Job {

        override val key: JobKey get() = WebhookJobs.type.getKey("delivery-cleanup")

        override val task get() = JobRun {
            val settings = cachedSettingsService.getCachedSettings(WebhookSettings::class.java)
            webhookExchangeService.clearBefore(Time.now().minusDays(settings.deliveriesRetentionDays.toLong()))
        }

        override val description: String get() = "Cleanup of webhook deliveries"

        override val isDisabled: Boolean get() = false
    }
}