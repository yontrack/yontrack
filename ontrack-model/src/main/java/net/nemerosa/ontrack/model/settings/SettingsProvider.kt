package net.nemerosa.ontrack.model.settings

/**
 * Loads a type of settings from the database.
 *
 * The settings are loaded in one query, from `settingsRepository.values(settingsClass)`:
 * they are read once per unit of work, through the [CachedSettingsService], and fresh in a
 * job.
 *
 * @param T Type of the settings
 */
interface SettingsProvider<T> {

    val settings: T

    val settingsClass: Class<T>

}
