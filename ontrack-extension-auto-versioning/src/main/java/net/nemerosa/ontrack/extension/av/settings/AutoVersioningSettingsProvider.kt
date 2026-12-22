package net.nemerosa.ontrack.extension.av.settings

import net.nemerosa.ontrack.model.settings.SettingsProvider
import net.nemerosa.ontrack.model.support.SettingsRepository
import net.nemerosa.ontrack.model.support.values
import net.nemerosa.ontrack.model.support.getBoolean
import org.springframework.stereotype.Component
import java.time.Duration

@Component
class AutoVersioningSettingsProvider(
    private val settingsRepository: SettingsRepository,
) : SettingsProvider<AutoVersioningSettings> {

    override val settings: AutoVersioningSettings get() {
        val values = settingsRepository.values(AutoVersioningSettings::class.java)
        return AutoVersioningSettings(
            enabled = values.getBoolean(
                AutoVersioningSettings::enabled,
                AutoVersioningSettings.DEFAULT_ENABLED
            ),
            auditRetentionDuration = values.getString(
                AutoVersioningSettings::class.java,
                AutoVersioningSettings::auditRetentionDuration.name,
                ""
            )
                ?.takeIf { it.isNotBlank() }
                ?.let { Duration.parse(it) }
                ?: AutoVersioningSettings.DEFAULT_AUDIT_RETENTION_DURATION,
            auditCleanupDuration = values.getString(
                AutoVersioningSettings::class.java,
                AutoVersioningSettings::auditCleanupDuration.name,
                ""
            )
                ?.takeIf { it.isNotBlank() }
                ?.let { Duration.parse(it) }
                ?: AutoVersioningSettings.DEFAULT_AUDIT_CLEANUP_DURATION,
            buildLinks = values.getBoolean(
                AutoVersioningSettings::class.java,
                AutoVersioningSettings::buildLinks.name,
                AutoVersioningSettings.DEFAULT_BUILD_LINKS
            ),
            retryMaxCount = values.getInt(
                AutoVersioningSettings::class.java,
                AutoVersioningSettings::retryMaxCount.name,
                AutoVersioningSettings.DEFAULT_RETRY_MAX_COUNT
            ),
            retryDelayMinutes = values.getInt(
                AutoVersioningSettings::class.java,
                AutoVersioningSettings::retryDelayMinutes.name,
                AutoVersioningSettings.DEFAULT_RETRY_DELAY_MINUTES
            ),
        )
    }

    override val settingsClass: Class<AutoVersioningSettings> get() = AutoVersioningSettings::class.java
}