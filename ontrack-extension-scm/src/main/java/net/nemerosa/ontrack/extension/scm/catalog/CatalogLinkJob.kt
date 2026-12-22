package net.nemerosa.ontrack.extension.scm.catalog

import net.nemerosa.ontrack.extension.scm.SCMExtensionConfigProperties
import net.nemerosa.ontrack.extension.scm.SCMJobs
import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.model.support.JobProvider
import org.springframework.stereotype.Component

@Component
class CatalogLinkJob(
    private val catalogLinkService: CatalogLinkService,
    private val scmExtensionConfigProperties: SCMExtensionConfigProperties,
) : JobProvider {

    override val startingJobs: Collection<JobRegistration> get() =
        if (scmExtensionConfigProperties.catalog.enabled) {
            listOf(
                JobRegistration(
                    createCatalogLinkJob(),
                    Schedule.EVERY_DAY
                )
            )
        } else {
            emptyList()
        }

    private fun createCatalogLinkJob() = object : Job {

        override val isDisabled: Boolean get() = false

        override val key: JobKey get() = SCMJobs.category
            .getType("catalog-link").withName("Getting catalog links")
            .getKey("catalog-link")

        override val description: String get() = "Catalog links collection"

        override val task get() = JobRun {
            catalogLinkService.computeCatalogLinks()
        }

    }

}