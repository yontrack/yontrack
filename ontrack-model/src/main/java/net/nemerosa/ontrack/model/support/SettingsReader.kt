package net.nemerosa.ontrack.model.support

import java.util.function.Function

/**
 * Reading the fields of the settings, stored by category - the class of the settings - and name.
 *
 * A blank or missing value gives the default value.
 *
 * @see SettingsRepository for one query per field
 * @see SettingsValues for the fields of one category, read in one query
 */
interface SettingsReader {

    fun getBoolean(category: Class<*>, name: String, defaultValue: Boolean): Boolean

    fun getInt(category: Class<*>, name: String, defaultValue: Int): Int

    fun getLong(category: Class<*>, name: String, defaultValue: Long): Long

    fun getString(category: Class<*>, name: String, defaultValue: String?): String?

    fun getPassword(
        category: Class<*>,
        name: String,
        defaultValue: String?,
        decryptService: Function<String, String?>,
    ): String?

}
