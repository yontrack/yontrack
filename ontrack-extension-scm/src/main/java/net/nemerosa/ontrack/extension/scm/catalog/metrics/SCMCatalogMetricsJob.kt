package net.nemerosa.ontrack.extension.scm.catalog.metrics

import net.nemerosa.ontrack.extension.scm.SCMExtensionConfigProperties
import net.nemerosa.ontrack.extension.scm.SCMJobs
import net.nemerosa.ontrack.extension.scm.catalog.SCMCatalogFilterService
import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.model.support.JobProvider
import org.springframework.stereotype.Component

/**
 * Indexes the entries of the SCM catalog, and computes its counts, once a day in the cluster: the
 * counts are stored in the database, where the gauges of every replica read them (#2078).
 */
@Component
class SCMCatalogMetricsJob(
    private val scmCatalogMetricsStore: SCMCatalogMetricsStore,
    private val scmCatalogFilterService: SCMCatalogFilterService,
    private val scmExtensionConfigProperties: SCMExtensionConfigProperties,
) : JobProvider {
    override val startingJobs: Collection<JobRegistration> get() =
        if (scmExtensionConfigProperties.catalog.enabled) {
            setOf(
                JobRegistration(
                    createSCMCatalogMetricsJob(),
                    Schedule.EVERY_DAY
                )
            )
        } else {
            emptySet()
        }

    private fun createSCMCatalogMetricsJob() = object : Job {

        override val isDisabled: Boolean get() = false

        override val key: JobKey get() = SCMJobs.category
            .getType("catalog-metrics").withName("Getting catalog metrics")
            .getKey("catalog-metrics")

        override val description: String get() = "Collection of SCM Catalog metrics"

        override val task get() = JobRun {
            val counts = scmCatalogFilterService.indexCatalogProjectEntries()
            scmCatalogMetricsStore.store(counts)
        }

    }
}