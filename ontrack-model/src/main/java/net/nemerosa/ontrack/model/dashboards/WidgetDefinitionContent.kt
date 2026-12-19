package net.nemerosa.ontrack.model.dashboards

import tools.jackson.databind.JsonNode

/**
 * What the author of a [widget definition][WidgetDefinition] writes, and what saving a draft
 * overwrites.
 *
 * @property name Display name of the definition
 * @property description Description of the definition
 * @property query GraphQL query
 * @property variables Variables declared by the definition
 * @property view How the result of the query is displayed (opaque here)
 */
data class WidgetDefinitionContent(
    val name: String,
    val description: String,
    val query: String,
    val variables: List<WidgetDefinitionVariable>,
    val view: JsonNode,
)
