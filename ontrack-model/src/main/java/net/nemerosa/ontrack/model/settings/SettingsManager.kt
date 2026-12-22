package net.nemerosa.ontrack.model.settings

interface SettingsManager<T : Any> {

    val id: String

    val title: String

    val settings: T

    fun saveSettings(settings: T)

    val settingsClass: Class<T>

}
