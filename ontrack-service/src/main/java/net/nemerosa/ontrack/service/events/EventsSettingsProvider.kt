package net.nemerosa.ontrack.service.events

import net.nemerosa.ontrack.model.settings.EventsSettings
import net.nemerosa.ontrack.model.settings.SettingsProvider
import net.nemerosa.ontrack.model.support.SettingsRepository
import net.nemerosa.ontrack.model.support.values
import net.nemerosa.ontrack.model.support.getInt
import org.springframework.stereotype.Component

@Component
class EventsSettingsProvider(
    private val settingsRepository: SettingsRepository,
) : SettingsProvider<EventsSettings> {

    override val settings: EventsSettings get() {
        val values = settingsRepository.values(EventsSettings::class.java)
        return EventsSettings(
            retentionDays = values.getInt(
                EventsSettings::retentionDays,
                EventsSettings.DEFAULT_RETENTION_DAYS
            ),
        )
    }

    override val settingsClass: Class<EventsSettings> get() = EventsSettings::class.java
}
