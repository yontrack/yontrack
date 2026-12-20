package net.nemerosa.ontrack.extension.ai.widgets

import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionContext
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionService
import net.nemerosa.ontrack.model.dashboards.WidgetDefinition
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionDraftListener
import org.springframework.stereotype.Component

/**
 * Publishing a draft, or deleting it, deletes the conversation of the widget designer about it - in
 * the same transaction, the end of the session being recorded as `CLOSED`.
 *
 * Whatever the state of the assistant: its sessions are deleted even once it is disabled.
 */
@Component
class WidgetDesignerDraftListener(
    private val aiAssistantSessionService: AIAssistantSessionService,
) : WidgetDefinitionDraftListener {

    override fun onDraftEnd(draft: WidgetDefinition) {
        aiAssistantSessionService.closeSessions(
            AIAssistantSessionContext(
                type = WidgetDesignerAIAssistantDefinition.CONTEXT_TYPE,
                id = draft.id,
            )
        )
    }
}
