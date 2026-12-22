package net.nemerosa.ontrack.extension.scm.catalog

import net.nemerosa.ontrack.extension.scm.SCMExtensionConfigProperties
import net.nemerosa.ontrack.extension.scm.SCMJobs
import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.model.support.JobProvider
import org.springframework.stereotype.Component

@Component
class SCMCatalogJob(
    private val scmExtensionConfigProperties: SCMExtensionConfigProperties,
    private val scmCatalog: SCMCatalog
) : JobProvider {

    override val startingJobs: Collection<JobRegistration> get() = if (scmExtensionConfigProperties.catalog.enabled) {
        listOf(
            JobRegistration.of(
                createSCMCatalogJob()
            ).withSchedule(Schedule.EVERY_DAY)
        )
    } else {
        emptyList()
    }

    private fun createSCMCatalogJob() = object : Job {

        override val isDisabled: Boolean get() = false

        override val key: JobKey get() =
            SCMJobs.category
                .getType("catalog").withName("SCM Catalog")
                .getKey("collection")

        override val description: String get() = "Collection of SCM Catalog"

        override val task get() = JobRun { listener ->
            scmCatalog.collectSCMCatalog {
                listener.message(it)
            }
        }

    }
}