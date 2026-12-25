package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.model.settings.SettingsProvider
import net.nemerosa.ontrack.model.support.SettingsRepository
import net.nemerosa.ontrack.model.support.getBoolean
import net.nemerosa.ontrack.model.support.getInt
import net.nemerosa.ontrack.model.support.values
import org.springframework.stereotype.Component

@Component
class ValidationStuckAlertSettingsProvider(
    private val settingsRepository: SettingsRepository,
) : SettingsProvider<ValidationStuckAlertSettings> {

    override val settings: ValidationStuckAlertSettings get() {
        val values = settingsRepository.values(ValidationStuckAlertSettings::class.java)
        return ValidationStuckAlertSettings(
            enabled = values.getBoolean(
                ValidationStuckAlertSettings::enabled,
                ValidationStuckAlertSettings.DEFAULT_ENABLED,
            ),
            activityDays = values.getInt(
                ValidationStuckAlertSettings::activityDays,
                ValidationStuckAlertSettings.DEFAULT_ACTIVITY_DAYS,
            ).coerceAtLeast(1),
        )
    }

    override val settingsClass: Class<ValidationStuckAlertSettings> get() =
        ValidationStuckAlertSettings::class.java
}
