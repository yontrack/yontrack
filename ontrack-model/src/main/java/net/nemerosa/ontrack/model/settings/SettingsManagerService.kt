package net.nemerosa.ontrack.model.settings

interface SettingsManagerService {

    fun <T> saveSettings(settings: T)

}
