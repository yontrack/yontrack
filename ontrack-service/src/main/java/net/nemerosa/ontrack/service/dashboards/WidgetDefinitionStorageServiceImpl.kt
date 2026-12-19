package net.nemerosa.ontrack.service.dashboards

import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.model.dashboards.WidgetDefinition
import net.nemerosa.ontrack.model.support.StorageService
import org.springframework.stereotype.Service

@Service
class WidgetDefinitionStorageServiceImpl(
    private val storageService: StorageService,
) : WidgetDefinitionStorageService {

    override fun findDefinition(id: String): WidgetDefinition? =
        storageService.find(STORE, id, WidgetDefinition::class)

    override fun findDefinitionForUpdate(id: String): WidgetDefinition? =
        storageService.findJsonForUpdate(STORE, id)?.parse<WidgetDefinition>()

    override fun findVisibleDefinitions(accountId: Int?): List<WidgetDefinition> =
        if (accountId != null) {
            storageService.filter(
                store = STORE,
                type = WidgetDefinition::class,
                size = MAX_DEFINITIONS,
                query = "($SHARED_PUBLISHED) OR CAST(data->>'owner' as int) = :owner",
                queryVariables = mapOf("owner" to accountId),
            )
        } else {
            storageService.filter(
                store = STORE,
                type = WidgetDefinition::class,
                size = MAX_DEFINITIONS,
                query = SHARED_PUBLISHED,
            )
        }

    override fun findDraftOf(id: String): WidgetDefinition? =
        storageService.filter(
            store = STORE,
            type = WidgetDefinition::class,
            size = 1,
            query = "data->>'state' = 'DRAFT' AND data->>'draftOf' = :draftOf",
            queryVariables = mapOf("draftOf" to id),
        ).firstOrNull()

    override fun saveDefinition(definition: WidgetDefinition): WidgetDefinition {
        storageService.store(STORE, definition.id, definition)
        return definition
    }

    override fun deleteDefinition(id: String) {
        storageService.delete(STORE, id)
    }

    companion object {
        private const val STORE = "WidgetDefinition"
        private const val MAX_DEFINITIONS = 1000
        private const val SHARED_PUBLISHED = "data->>'state' = 'PUBLISHED' AND data->>'scope' = 'SHARED'"
    }

}
