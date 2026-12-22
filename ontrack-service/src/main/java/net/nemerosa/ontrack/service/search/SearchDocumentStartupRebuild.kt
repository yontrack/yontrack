package net.nemerosa.ontrack.service.search

import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.model.structure.SearchDocumentIndexer
import net.nemerosa.ontrack.model.structure.SearchIndexStartupReset
import net.nemerosa.ontrack.model.support.JobProvider
import net.nemerosa.ontrack.model.support.OntrackConfigProperties
import net.nemerosa.ontrack.model.support.StorageService
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException

/**
 * Rebuilds, at startup, the search documents of every indexer which has not been rebuilt yet at its
 * current [document version][SearchDocumentIndexer.documentVersion].
 *
 * The rebuild of each indexer is a job of its own, with no schedule, tracked by its own storage key,
 * so that a new indexer, or a new version of the documents of an indexer, triggers only its own
 * rebuild. The `ontrack.config.search.index.reset` setting forces the rebuild of all of them.
 *
 * Several replicas may start side by side, and during a rolling upgrade the previous version still
 * writes documents in their previous format. So, once a replica has started, the job of each type to
 * rebuild is fired once in the cluster (#2077):
 *
 * - after `ontrack.config.search.index.startup-delay`, past the overlap of the replicas;
 * - unless a delayed fire of the job is already pending, requested by another replica;
 * - its run is skipped when the documents have been rebuilt meanwhile, unless forced by `reset`.
 *
 * The promise is one *rebuild* per type in the cluster, not one *run*: the delayed fire of a job is
 * a one-shot trigger, gone once fired, so a replica which read that a type is out of date before
 * another one stored its rebuild fires the job again. That run skips, and says so in the history of
 * the job (#2094).
 *
 * `reset` is a recovery switch, never to be left on: while set, it rebuilds every type at every
 * start of every replica, and a run never skips, so a replica starting while the rebuild of the
 * others is fired or running may rebuild a type again. Turn it off once the rebuild is done.
 *
 * While a type is rebuilt, search answers with what exists so far, and every replica says that the
 * search index is being built: the job is running (#2088).
 */
@Component
class SearchDocumentStartupRebuild(
    private val searchDocumentIndexers: List<SearchDocumentIndexer>,
    private val searchDocumentService: SearchDocumentServiceImpl,
    private val storageService: StorageService,
    private val ontrackConfigProperties: OntrackConfigProperties,
    private val jobScheduler: JobScheduler,
) : JobProvider, SearchIndexStartupReset {

    private val logger: Logger = LoggerFactory.getLogger(SearchDocumentStartupRebuild::class.java)

    @Volatile
    private var rebuilds: List<CompletableFuture<*>> = emptyList()

    override val startingJobs: Collection<JobRegistration> get() =
        searchDocumentIndexers.map { indexer ->
            JobRegistration(StartupRebuildJob(indexer), Schedule.NONE)
        }

    @EventListener(ApplicationReadyEvent::class)
    fun start() {
        launch(ontrackConfigProperties.search.index.startupDelay)
    }

    /**
     * Fires the rebuild of every type out of date, after a delay.
     *
     * @return Number of rebuilds fired by this call
     */
    internal fun launch(startupDelay: Duration): Int {
        val reset = ontrackConfigProperties.search.index.reset
        val due = searchDocumentIndexers.filter { indexer -> reset || !isUpToDate(indexer) }
        if (due.isEmpty()) {
            logger.info("[search] All search documents are up to date")
            return 0
        }
        return fire(due, startupDelay)
    }

    /**
     * Fires the rebuild of some types, after a delay, unless a delayed fire of their job is pending.
     * Called directly by the tests, as a replica which read that these types are out of date.
     *
     * @return Number of rebuilds fired by this call
     */
    internal fun fire(due: List<SearchDocumentIndexer>, startupDelay: Duration): Int {
        val fired = due.mapNotNull { indexer ->
            val type = indexer.searchResultType.id
            // Never stops the startup of the replica, nor the rebuild of the other types (#2097)
            val fire = try {
                jobScheduler.fireLater(startupRebuildKey(indexer), startupDelay).orElse(null)
            } catch (any: Exception) {
                logger.error("[search][$type] Cannot launch the rebuild of the search documents", any)
                return@mapNotNull null
            }
            if (fire != null) {
                logger.info("[search][$type] Launching the rebuild of the search documents in $startupDelay")
            } else {
                logger.info("[search][$type] The rebuild of the search documents is already launched")
            }
            fire
        }
        rebuilds = rebuilds + fired
        return fired.size
    }

    private fun isUpToDate(indexer: SearchDocumentIndexer): Boolean =
        storageService.find(
            STORE,
            indexer.searchResultType.id,
            SearchDocumentRebuildStatus::class
        )?.version == indexer.documentVersion

    private fun rebuild(indexer: SearchDocumentIndexer, listener: JobRunListener) {
        val type = indexer.searchResultType.id
        if (!ontrackConfigProperties.search.index.reset && isUpToDate(indexer)) {
            listener.message("[search][$type] Skipping the rebuild of the search documents: they have been rebuilt meanwhile")
        } else {
            listener.message("[search][$type] Rebuilding the search documents")
            searchDocumentService.rebuild(indexer)
            storageService.store(STORE, type, SearchDocumentRebuildStatus(indexer.documentVersion))
        }
    }

    /**
     * Waits for the rebuilds fired by this replica.
     */
    override fun awaitCompletion() {
        rebuilds.forEach { rebuild ->
            try {
                rebuild.get()
            } catch (any: ExecutionException) {
                logger.error("[search] Cannot rebuild the search documents", any.cause)
            }
        }
    }

    private inner class StartupRebuildJob(
        private val indexer: SearchDocumentIndexer,
    ) : Job {
        override val key: JobKey get() = startupRebuildKey(indexer)
        override val task get() = JobRun { listener -> rebuild(indexer, listener) }
        override val description: String get() = "Rebuild of the search documents at startup: ${indexer.indexerName}"
        override val isDisabled: Boolean get() = false
    }

    companion object {
        /**
         * Storage of the version of the documents of each type, when last rebuilt
         */
        internal val STORE: String = SearchDocumentStartupRebuild::class.java.name

        /**
         * Type of the startup rebuild jobs, apart from the
         * [reconciliation jobs][SearchDocumentIndexationJobs.rebuildJobType]
         */
        val startupRebuildJobType: JobType = SearchDocumentIndexationJobs.jobCategory
            .getType("startup-rebuild")
            .withName("Search documents rebuild at startup")

        /**
         * Key of the startup rebuild job of an indexer, fixed by the ID of its type of search result
         */
        fun startupRebuildKey(indexer: SearchDocumentIndexer): JobKey =
            startupRebuildJobType.getKey(indexer.searchResultType.id)
    }

    data class SearchDocumentRebuildStatus(val version: Int)
}
