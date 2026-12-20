package net.nemerosa.ontrack.model.dashboards

/**
 * Told when a [draft][WidgetDefinitionState.DRAFT] of a widget definition ends: when it is published,
 * and when it is deleted - on its own, or with the published definition it was opened on.
 *
 * This is how a feature attached to a draft lets go of it without the widget definitions knowing
 * about that feature: the widget-designer assistant closes the conversations about the draft.
 *
 * Called in the transaction of the publication or of the deletion, after its checks: what a listener
 * writes is committed or rolled back with it, and a listener which fails fails it. Being a Spring
 * component is the whole registration.
 */
interface WidgetDefinitionDraftListener {

    /**
     * A draft ends.
     *
     * @param draft The draft, as it was before its publication or deletion
     */
    fun onDraftEnd(draft: WidgetDefinition)

}
