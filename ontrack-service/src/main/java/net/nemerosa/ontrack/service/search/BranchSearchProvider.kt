package net.nemerosa.ontrack.service.search

import net.nemerosa.ontrack.extension.support.CoreExtensionFeature
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.events.Event
import net.nemerosa.ontrack.model.events.EventFactory
import net.nemerosa.ontrack.model.events.EventListener
import net.nemerosa.ontrack.model.structure.*
import org.springframework.stereotype.Component

/**
 * Search result type
 */
const val BRANCH_SEARCH_RESULT_TYPE = "branch"

/**
 * Search documents for the branches: the name is the identifier, the description the free text,
 * and the title is `project/branch`, so that a branch is also found on the name of its project.
 *
 * The documents are written in the transaction of the branch events. Since their titles carry the
 * name of their project, those of the branches of a renamed project are rewritten after the rename
 * is committed (see [renameScopes]). The documents of a deleted branch are deleted by the search
 * service.
 */
@Component
class BranchSearchProvider(
    private val structureService: StructureService,
    private val searchDocumentService: SearchDocumentService,
) : SearchDocumentIndexer, EventListener {

    override val searchResultType = SearchResultType(
        feature = CoreExtensionFeature.INSTANCE.featureDescription,
        id = BRANCH_SEARCH_RESULT_TYPE,
        name = "Branch",
        description = "Branch name in Ontrack",
        order = SearchResultType.ORDER_PROJECT + 1,
    )

    override val indexerName: String = "Branches"

    override val nameReferences: List<SearchDocumentReference> =
        branchSearchDocumentReferences(SearchResult.SEARCH_RESULT_BRANCH)

    /**
     * The title of a branch carries the name of its project
     */
    override val renameScopes: List<SearchDocumentReference> = listOf(
        SearchDocumentReference.project("${SearchResult.SEARCH_RESULT_BRANCH}.project"),
    )

    override fun indexRenamed(scope: SearchDocumentReference, entity: ProjectEntity, processor: (SearchDocument) -> Unit) {
        if (entity is Project) {
            structureService.getBranchesForProject(entity.id).forEach { branch ->
                processor(branch.asSearchDocument())
            }
        }
    }

    override fun indexAll(processor: (SearchDocument) -> Unit) {
        structureService.projectList.forEach { project ->
            structureService.getBranchesForProject(project.id).forEach { branch ->
                processor(branch.asSearchDocument())
            }
        }
    }

    override fun onEvent(event: Event) {
        when (event.eventType) {
            EventFactory.NEW_BRANCH,
            EventFactory.UPDATE_BRANCH -> {
                val branch = event.getEntity<Branch>(ProjectEntityType.BRANCH)
                searchDocumentService.index(branch.asSearchDocument())
            }

            // These events carry the branch as it was before the change
            EventFactory.ENABLE_BRANCH,
            EventFactory.DISABLE_BRANCH -> {
                val branch = event.getEntity<Branch>(ProjectEntityType.BRANCH)
                structureService.findBranchByID(branch.id)?.let { searchDocumentService.index(it.asSearchDocument()) }
            }
        }
    }

    private fun Branch.asSearchDocument() = SearchDocument(
        type = BRANCH_SEARCH_RESULT_TYPE,
        key = id.toString(),
        projectId = project.id(),
        entity = ProjectEntityID(this),
        title = "${project.name}/$name",
        identifiers = listOf(name),
        text = description?.takeIf { it.isNotBlank() },
        data = mapOf(
            SearchResult.SEARCH_RESULT_BRANCH to searchDocumentData()
        ).asJson(),
        updatedAt = signature.time,
    )

}
