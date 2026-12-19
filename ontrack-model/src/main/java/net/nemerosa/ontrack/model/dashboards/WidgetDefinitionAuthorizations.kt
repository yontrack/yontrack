package net.nemerosa.ontrack.model.dashboards

/**
 * What the current user can do with a [widget definition][WidgetDefinition].
 *
 * @property edit Saving a draft, or opening a draft on a published definition and publishing it
 * @property share Sharing the definition
 * @property delete Deleting the definition
 */
data class WidgetDefinitionAuthorizations(
    val edit: Boolean,
    val share: Boolean,
    val delete: Boolean,
) {
    companion object {
        val NONE = WidgetDefinitionAuthorizations(
            edit = false,
            share = false,
            delete = false,
        )
    }
}
