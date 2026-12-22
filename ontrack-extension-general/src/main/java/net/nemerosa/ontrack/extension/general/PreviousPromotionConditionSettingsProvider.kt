package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.model.settings.SettingsProvider
import net.nemerosa.ontrack.model.support.SettingsRepository
import net.nemerosa.ontrack.model.support.values
import org.springframework.stereotype.Component

@Component
class PreviousPromotionConditionSettingsProvider(
        private val settingsRepository: SettingsRepository
) : SettingsProvider<PreviousPromotionConditionSettings> {

    override val settings: PreviousPromotionConditionSettings get() {
        val values = settingsRepository.values(PreviousPromotionConditionSettings::class.java)
        return PreviousPromotionConditionSettings(
                previousPromotionRequired = values.getBoolean(PreviousPromotionConditionSettings::class.java, "previousPromotionRequired", false)
        )
    }

    override val settingsClass: Class<PreviousPromotionConditionSettings> get() =
            PreviousPromotionConditionSettings::class.java
}