package net.nemerosa.ontrack.service.dashboards

import net.nemerosa.ontrack.model.dashboards.WidgetDefinition
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionDraftListener
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * Records the drafts which ended, by ID, for [WidgetDefinitionServiceIT].
 */
@Component
class TestWidgetDefinitionDraftListener : WidgetDefinitionDraftListener {

    /** Drafts which ended, by ID, as they were */
    val ended = ConcurrentHashMap<String, WidgetDefinition>()

    override fun onDraftEnd(draft: WidgetDefinition) {
        ended[draft.id] = draft
    }
}
