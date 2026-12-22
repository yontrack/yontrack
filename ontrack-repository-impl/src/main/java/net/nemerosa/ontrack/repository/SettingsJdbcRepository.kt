package net.nemerosa.ontrack.repository

import net.nemerosa.ontrack.model.support.SettingsRepository
import net.nemerosa.ontrack.repository.support.AbstractJdbcRepository
import org.apache.commons.lang3.StringUtils
import org.springframework.jdbc.core.RowCallbackHandler
import org.springframework.stereotype.Repository
import java.util.function.Function
import javax.sql.DataSource

@Repository
class SettingsJdbcRepository(dataSource: DataSource) : AbstractJdbcRepository(dataSource), SettingsRepository {

    override fun delete(category: Class<*>, name: String) {
        val params = params("category", category.name).addValue("name", name)
        namedParameterJdbcTemplate.update(
            "DELETE FROM SETTINGS WHERE CATEGORY = :category AND NAME = :name",
            params
        )
    }

    override fun deleteAll(category: Class<*>) {
        val params = params("category", category.name)
        namedParameterJdbcTemplate.update(
            "DELETE FROM SETTINGS WHERE CATEGORY = :category",
            params
        )
    }

    override fun getAllValues(category: Class<*>): Map<String, String> {
        val params = params("category", category.name)
        val result = HashMap<String, String>()
        namedParameterJdbcTemplate.query(
            "SELECT NAME, VALUE FROM SETTINGS WHERE CATEGORY = :category",
            params,
            RowCallbackHandler { rs ->
                val name = rs.getString("name")
                val value = rs.getString("value")
                result[name] = value
            }
        )
        return result
    }

    override fun getBoolean(category: Class<*>, name: String, defaultValue: Boolean): Boolean =
        getValue(category, name, { s -> s.toBoolean() }, defaultValue)

    override fun setBoolean(category: Class<*>, name: String, value: Boolean) {
        setValue(category, name, value.toString())
    }

    override fun getInt(category: Class<*>, name: String, defaultValue: Int): Int =
        getValue(category, name, { s -> Integer.parseInt(s, 10) }, defaultValue)

    override fun getLong(category: Class<*>, name: String, defaultValue: Long): Long =
        getValue(category, name, { s -> java.lang.Long.parseLong(s, 10) }, defaultValue)

    override fun setInt(category: Class<*>, name: String, value: Int) {
        setValue(category, name, value.toString())
    }

    override fun setLong(category: Class<*>, name: String, value: Long) {
        setValue(category, name, value.toString())
    }

    override fun getString(category: Class<*>, name: String, defaultValue: String?): String? =
        getValue(category, name, { it }, defaultValue)

    override fun setString(category: Class<*>, name: String, value: String?) {
        setValue(category, name, value)
    }

    override fun getPassword(
        category: Class<*>,
        name: String,
        defaultValue: String?,
        decryptService: Function<String, String?>,
    ): String? =
        getValue(category, name, { decryptService.apply(it) }, defaultValue)

    override fun setPassword(
        category: Class<*>,
        name: String,
        plain: String?,
        dontSaveIfBlank: Boolean,
        encryptService: Function<String, String?>,
    ) {
        if (!StringUtils.isBlank(plain) || !dontSaveIfBlank) {
            // A null password is passed as is to the encryption, as it has always been
            @Suppress("UNCHECKED_CAST")
            setValue(category, name, (encryptService as Function<String?, String?>).apply(plain))
        }
    }

    protected fun setValue(category: Class<*>, name: String, value: String?) {
        val params = params("category", category.name).addValue("name", name)
        namedParameterJdbcTemplate.update(
            "DELETE FROM SETTINGS WHERE CATEGORY = :category AND NAME = :name",
            params
        )
        val actualValue = value ?: ""
        namedParameterJdbcTemplate.update(
            "INSERT INTO SETTINGS (CATEGORY, NAME, VALUE) VALUES (:category, :name, :value)",
            params.addValue("value", actualValue)
        )
    }

    protected fun <T> getValue(
        category: Class<*>,
        name: String,
        converter: (String) -> T,
        defaultValue: T,
    ): T {
        val value: String? = getFirstItem(
            "SELECT VALUE FROM SETTINGS WHERE CATEGORY = :category AND NAME = :name",
            params("category", category.name).addValue("name", name),
            String::class.java
        )
        return if (value == null || StringUtils.isBlank(value)) {
            defaultValue
        } else {
            converter(value)
        }
    }
}
