package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.extension.casc.context.settings.AbstractSubSettingsContext
import net.nemerosa.ontrack.model.settings.CachedSettingsService
import net.nemerosa.ontrack.model.settings.SettingsManagerService
import org.springframework.stereotype.Component

@Component
class ValidationStuckAlertSettingsContext(
    settingsManagerService: SettingsManagerService,
    cachedSettingsService: CachedSettingsService,
) : AbstractSubSettingsContext<ValidationStuckAlertSettings>(
    "validation-stuck-alerts",
    ValidationStuckAlertSettings::class,
    settingsManagerService,
    cachedSettingsService,
)
