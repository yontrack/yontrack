package net.nemerosa.ontrack.extension.scm.catalog.sync

import net.nemerosa.ontrack.extension.scm.SCMExtensionConfigProperties
import net.nemerosa.ontrack.extension.scm.SCMJobs
import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.model.settings.CachedSettingsService
import net.nemerosa.ontrack.model.support.JobProvider
import org.springframework.stereotype.Component

/**
 * Importing the SCM catalog entries as Ontrack projects
 */
@Component
class SCMCatalogImportJob(
    private val cachedSettingsService: CachedSettingsService,
    private val scmCatalogImportService: SCMCatalogImportService,
    private val scmExtensionConfigProperties: SCMExtensionConfigProperties,
) : JobProvider {

    override val startingJobs: Collection<JobRegistration> get() =
        if (scmExtensionConfigProperties.catalog.enabled) {
            listOf(
                JobRegistration.of(
                    createSCMCatalogImportJob()
                ).withSchedule(Schedule.EVERY_DAY)
            )
        } else {
            emptyList()
        }

    private fun createSCMCatalogImportJob() = object : Job {

        override val isDisabled: Boolean get() =
            !cachedSettingsService.getCachedSettings(SCMCatalogSyncSettings::class.java).syncEnabled

        override val key: JobKey get() =
            SCMJobs.category
                .getType("catalog").withName("SCM Catalog")
                .getKey("import")

        override val description: String get() = "Importing the SCM Catalog as projects"

        override val task get() = JobRun { listener ->
            scmCatalogImportService.importCatalog {
                listener.message(it)
            }
        }

    }

}