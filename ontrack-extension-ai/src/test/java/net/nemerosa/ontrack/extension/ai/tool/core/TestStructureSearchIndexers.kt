package net.nemerosa.ontrack.extension.ai.tool.core

import net.nemerosa.ontrack.extension.support.CoreExtensionFeature
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.events.Event
import net.nemerosa.ontrack.model.events.EventFactory
import net.nemerosa.ontrack.model.events.EventListener
import net.nemerosa.ontrack.model.structure.*
import org.springframework.stereotype.Component

/*
 * The search documents of the projects, branches and builds are written by `ontrack-ui`, which is not
 * on the classpath of the tests of this module. These indexers stand in for them, for the lookup of
 * the entities: same types, same data (`searchDocumentData()`), name as the only identifier.
 */

private fun type(id: String) = SearchResultType(
    feature = CoreExtensionFeature.INSTANCE.featureDescription,
    id = id,
    name = id,
    description = "Test type $id",
    order = SearchResultType.ORDER_PROJECT,
)

@Component
class TestStructureSearchIndexer(
    private val searchDocumentService: SearchDocumentService,
) : EventListener {

    override fun onEvent(event: Event) {
        when (event.eventType) {
            EventFactory.NEW_PROJECT -> {
                val project = event.getEntity<Project>(ProjectEntityType.PROJECT)
                searchDocumentService.index(
                    document(
                        EntityLookupAITool.PROJECT_SEARCH_TYPE, project, project.name,
                        SearchResult.SEARCH_RESULT_PROJECT to project.searchDocumentData(),
                    )
                )
            }

            EventFactory.NEW_BRANCH -> {
                val branch = event.getEntity<Branch>(ProjectEntityType.BRANCH)
                searchDocumentService.index(
                    document(
                        EntityLookupAITool.BRANCH_SEARCH_TYPE, branch, branch.name,
                        SearchResult.SEARCH_RESULT_BRANCH to branch.searchDocumentData(),
                    )
                )
            }

            EventFactory.NEW_BUILD -> {
                val build = event.getEntity<Build>(ProjectEntityType.BUILD)
                searchDocumentService.index(
                    document(
                        EntityLookupAITool.BUILD_SEARCH_TYPE, build, build.name,
                        SearchResult.SEARCH_RESULT_BUILD to build.searchDocumentData(),
                    )
                )
            }
        }
    }

    private fun document(type: String, entity: ProjectEntity, name: String, data: Pair<String, Any?>) =
        SearchDocument(
            type = type,
            key = entity.id().toString(),
            projectId = entity.project.id(),
            entity = ProjectEntityID(entity),
            title = name,
            identifiers = listOf(name),
            text = null,
            data = mapOf(data).asJson(),
        )
}

abstract class AbstractTestStructureSearchDocumentIndexer(id: String) : SearchDocumentIndexer {
    override val searchResultType = type(id)
    override fun indexAll(processor: (SearchDocument) -> Unit) {}
}

@Component
class TestProjectSearchDocumentIndexer : AbstractTestStructureSearchDocumentIndexer(EntityLookupAITool.PROJECT_SEARCH_TYPE)

@Component
class TestBranchSearchDocumentIndexer : AbstractTestStructureSearchDocumentIndexer(EntityLookupAITool.BRANCH_SEARCH_TYPE)

@Component
class TestBuildSearchDocumentIndexer : AbstractTestStructureSearchDocumentIndexer(EntityLookupAITool.BUILD_SEARCH_TYPE)
