package net.nemerosa.ontrack.extension.scm.catalog.sync

import net.nemerosa.ontrack.extension.scm.SCMExtensionConfigProperties
import net.nemerosa.ontrack.extension.scm.SCMJobs
import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.model.settings.CachedSettingsService
import net.nemerosa.ontrack.model.support.JobProvider
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * Job which disables the orphan projects after some inactivity.
 */
@Component
class SCMOrphanDisablingJob(
    private val scmOrphanDisablingService: SCMOrphanDisablingService,
    private val cachedSettingsService: CachedSettingsService,
    private val scmExtensionConfigProperties: SCMExtensionConfigProperties,
) : JobProvider {

    override val startingJobs get() =
        if (scmExtensionConfigProperties.catalog.enabled) {
            listOf(
                JobRegistration(
                    createSCMOrphanDisablingJob(),
                    Schedule.EVERY_WEEK.after(Duration.ofDays(7))
                )
            )
        } else {
            emptyList()
        }

    private fun createSCMOrphanDisablingJob() = object : Job {
        override val key: JobKey get() = SCMJobs.category
            .getType("orphan-management").withName("Orphan management")
            .getKey("orphan-disabling")

        override val task get() = JobRun {
            scmOrphanDisablingService.disableOrphanProjects()
        }

        override val description: String get() = "Disabling all orphan projects"

        override val isDisabled: Boolean get() =
            !cachedSettingsService.getCachedSettings(SCMCatalogSyncSettings::class.java).orphanDisablingEnabled
    }
}