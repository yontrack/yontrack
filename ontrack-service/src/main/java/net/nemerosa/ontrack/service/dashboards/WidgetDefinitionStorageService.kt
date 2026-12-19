package net.nemerosa.ontrack.service.dashboards

import net.nemerosa.ontrack.model.dashboards.WidgetDefinition

/**
 * Storage of the [widget definitions][WidgetDefinition]. Nothing is checked here: neither the
 * permissions nor the state of the definitions.
 */
interface WidgetDefinitionStorageService {

    fun findDefinition(id: String): WidgetDefinition?

    /**
     * Same as [findDefinition], locking the definition until the end of the current transaction.
     */
    fun findDefinitionForUpdate(id: String): WidgetDefinition?

    /**
     * Gets the definitions an account can see: the shared published ones, and the ones it owns,
     * its drafts included.
     *
     * @param accountId ID of the account, `null` for the shared published definitions only
     */
    fun findVisibleDefinitions(accountId: Int?): List<WidgetDefinition>

    /**
     * Gets the draft opened on a published definition, whoever its author is.
     *
     * @param id ID of the published definition
     */
    fun findDraftOf(id: String): WidgetDefinition?

    fun saveDefinition(definition: WidgetDefinition): WidgetDefinition

    fun deleteDefinition(id: String)

}
