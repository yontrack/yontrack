package net.nemerosa.ontrack.model.dashboards.widgets

import net.nemerosa.ontrack.model.dashboards.WidgetDefinition
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode

/**
 * The one widget which displays a published [widget definition][WidgetDefinition]: it runs the
 * query of the definition with the values of its variables, and displays the result with its view.
 *
 * It is not offered as such when adding a widget to a dashboard: each published definition the
 * user can see is.
 */
@Component
class ConfigurableWidget : AbstractWidget<ConfigurableWidgetConfig>(
    key = KEY,
    name = "Configurable widget",
    description = "Displays a widget definition: the result of its GraphQL query, the way its view says.",
    defaultConfig = ConfigurableWidgetConfig(),
    preferredHeight = 20,
) {
    companion object {
        /**
         * Never change this key: dashboards are stored with it.
         */
        const val KEY = "home/Configurable"
    }
}

/**
 * Configuration of a [ConfigurableWidget] on a dashboard.
 *
 * @property definition ID of a published widget definition
 * @property variables Value of each variable of the definition, by the name of the variable. A
 * variable without a value has a `null` one. The value of an entity is an object with the
 * `project`, `branch` and `name` fields its type needs.
 */
data class ConfigurableWidgetConfig(
    val definition: String = "",
    val variables: Map<String, JsonNode?> = emptyMap(),
) : WidgetConfig {

    companion object {

        /**
         * Name of the field holding the ID of the definition
         */
        const val DEFINITION = "definition"

        /**
         * Reads the ID of the widget definition in the stored configuration of a configurable
         * widget, whatever was stored.
         *
         * @return The ID, `null` when the configuration holds none
         */
        fun definitionIdOf(config: JsonNode): String? =
            config.get(DEFINITION)
                ?.takeIf { it.isString }
                ?.stringValue()
                ?.takeIf { it.isNotBlank() }
    }
}
