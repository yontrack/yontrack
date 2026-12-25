package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.settings.AbstractSettingsManager
import net.nemerosa.ontrack.model.settings.CachedSettingsService
import net.nemerosa.ontrack.model.support.SettingsRepository
import org.springframework.stereotype.Component

@Component
class ValidationStuckAlertSettingsManager(
    cachedSettingsService: CachedSettingsService,
    securityService: SecurityService,
    private val settingsRepository: SettingsRepository,
) : AbstractSettingsManager<ValidationStuckAlertSettings>(
    ValidationStuckAlertSettings::class.java,
    cachedSettingsService,
    securityService,
) {

    override val id: String get() = "validation-stuck-alerts"

    override val title: String get() = "Stuck validations alerting"

    override fun doSaveSettings(settings: ValidationStuckAlertSettings) {
        settingsRepository.setBoolean(
            ValidationStuckAlertSettings::class.java,
            ValidationStuckAlertSettings::enabled.name,
            settings.enabled,
        )
        settingsRepository.setInt(
            ValidationStuckAlertSettings::class.java,
            ValidationStuckAlertSettings::activityDays.name,
            settings.activityDays.coerceAtLeast(1),
        )
    }
}
