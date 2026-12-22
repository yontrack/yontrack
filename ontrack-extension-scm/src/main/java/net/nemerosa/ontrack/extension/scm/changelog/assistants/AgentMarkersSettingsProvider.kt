package net.nemerosa.ontrack.extension.scm.changelog.assistants

import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.settings.SettingsProvider
import net.nemerosa.ontrack.model.support.SettingsRepository
import net.nemerosa.ontrack.model.support.values
import net.nemerosa.ontrack.model.support.getBoolean
import org.springframework.stereotype.Component

@Component
class AgentMarkersSettingsProvider(
    private val settingsRepository: SettingsRepository,
) : SettingsProvider<AgentMarkersSettings> {

    override val settings: AgentMarkersSettings get() {
        val values = settingsRepository.values(AgentMarkersSettings::class.java)
        return AgentMarkersSettings(
            builtInConventions = values.getBoolean(
                AgentMarkersSettings::builtInConventions,
                true
            ),
            patterns = parsePatterns(
                values.getString(
                    AgentMarkersSettings::class.java,
                    AgentMarkersSettings::patterns.name,
                    ""
                ) ?: ""
            ),
        )
    }

    private fun parsePatterns(json: String): List<AgentMarkerPattern> =
        if (json.isBlank()) {
            emptyList()
        } else {
            json.parseAsJson().values().map { node -> node.parse<AgentMarkerPattern>() }
        }

    override val settingsClass: Class<AgentMarkersSettings> get() = AgentMarkersSettings::class.java
}
