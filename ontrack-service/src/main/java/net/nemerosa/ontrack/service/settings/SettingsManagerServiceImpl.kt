package net.nemerosa.ontrack.service.settings

import net.nemerosa.ontrack.model.settings.SettingsManager
import net.nemerosa.ontrack.model.settings.SettingsManagerService
import org.springframework.stereotype.Service

@Service
class SettingsManagerServiceImpl(
    private val settingsManagers: Collection<SettingsManager<*>>,
) : SettingsManagerService {

    override fun <T> saveSettings(settings: T) {
        val settingsClass: Class<*> = settings!!.javaClass
        for (settingsManager in settingsManagers) {
            val managerClass: Class<*> = settingsManager.settingsClass
            if (managerClass.isAssignableFrom(settingsClass)) {
                @Suppress("UNCHECKED_CAST")
                saveSettings(settingsManager as SettingsManager<Any>, settings as Any)
            }
        }
    }

    private fun <T : Any> saveSettings(settingsManager: SettingsManager<T>, settings: T) {
        settingsManager.saveSettings(settings)
    }

}
