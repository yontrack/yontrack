package net.nemerosa.ontrack.service.search

import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.job.orchestrator.JobOrchestratorSupplier
import net.nemerosa.ontrack.model.structure.SearchDocumentIndexer
import org.springframework.stereotype.Component

/**
 * One reconciliation job per [indexer][SearchDocumentIndexer], rebuilding its documents: manual
 * only by default, scheduled for the indexers which declare a schedule.
 */
@Component
class SearchDocumentIndexationJobs(
    private val searchDocumentIndexers: List<SearchDocumentIndexer>,
    private val searchDocumentService: SearchDocumentServiceImpl,
) : JobOrchestratorSupplier {

    companion object {
        val jobCategory = JobCategory("search", "Search")
        val rebuildJobType: JobType = jobCategory.getType("rebuild").withName("Search documents rebuild")
    }

    override val jobRegistrations: Collection<JobRegistration>
        get() = searchDocumentIndexers.map { indexer ->
            JobRegistration(
                job = RebuildJob(indexer),
                schedule = indexer.indexerSchedule,
            )
        }

    private inner class RebuildJob(
        private val indexer: SearchDocumentIndexer,
    ) : Job {

        override val isDisabled: Boolean get() = false

        override val key: JobKey get() = rebuildJobType.getKey(indexer.searchResultType.id)

        override val description: String get() = "Rebuild of the search documents: ${indexer.indexerName}"

        override val task get() = JobRun { listener ->
            listener.message("Rebuilding the search documents of ${indexer.indexerName}")
            searchDocumentService.rebuild(indexer)
        }
    }

}
