package net.nemerosa.ontrack.model.support

import java.util.function.Function

/**
 * Storage of the settings.
 *
 * A [net.nemerosa.ontrack.model.settings.SettingsProvider] reads the fields of its settings
 * from `settingsRepository.values(category)`, a [SettingsValues] read in one query,
 * rather than one field at a time.
 */
interface SettingsRepository : SettingsReader {

    fun delete(category: Class<*>, name: String)

    /**
     * Deletes all fields in a given settings category.
     *
     * @param category Category to delete.
     */
    fun deleteAll(category: Class<*>)

    /**
     * All the stored values of a category, indexed by name, in one query.
     */
    fun getAllValues(category: Class<*>): Map<String, String>

    fun setBoolean(category: Class<*>, name: String, value: Boolean)

    fun setInt(category: Class<*>, name: String, value: Int)

    fun setLong(category: Class<*>, name: String, value: Long)

    fun setString(category: Class<*>, name: String, value: String?)

    fun setPassword(
        category: Class<*>,
        name: String,
        plain: String?,
        dontSaveIfBlank: Boolean,
        encryptService: Function<String, String?>,
    )

}
