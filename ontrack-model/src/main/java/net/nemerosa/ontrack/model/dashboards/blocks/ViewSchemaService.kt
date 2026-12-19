package net.nemerosa.ontrack.model.dashboards.blocks

import tools.jackson.databind.JsonNode

/**
 * Gives the one JSON schema which describes every valid view on this instance.
 */
interface ViewSchemaService {

    /**
     * The [view schema][ViewSchema] aggregated from every registered [Block].
     *
     * It is the schema exposed by GraphQL and on the Resources page, and the one a view is to be
     * validated against.
     */
    fun getViewSchema(): JsonNode

}
