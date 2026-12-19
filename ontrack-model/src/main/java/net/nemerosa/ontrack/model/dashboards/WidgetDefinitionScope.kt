package net.nemerosa.ontrack.model.dashboards

/**
 * Who sees a [widget definition][WidgetDefinition].
 */
enum class WidgetDefinitionScope {
    /**
     * Seen by its owner only
     */
    PRIVATE,

    /**
     * Seen by every user
     */
    SHARED,
}
