package net.nemerosa.ontrack.model.dashboards

/**
 * State of a [widget definition][WidgetDefinition].
 */
enum class WidgetDefinitionState {
    /**
     * Being written: private to its author, and never placed on a dashboard
     */
    DRAFT,

    /**
     * Can be placed on a dashboard
     */
    PUBLISHED,
}
