package net.nemerosa.ontrack.repository.support

import net.nemerosa.ontrack.common.Document
import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.json.ObjectMapperFactory
import net.nemerosa.ontrack.model.exceptions.JsonParsingException
import net.nemerosa.ontrack.model.exceptions.JsonWritingException
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.Signature
import net.nemerosa.ontrack.model.structure.SignatureActor
import org.apache.commons.lang3.StringUtils
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.jdbc.support.GeneratedKeyHolder
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.sql.ResultSet
import java.sql.SQLException
import java.time.LocalDateTime
import java.util.*
import javax.sql.DataSource

abstract class AbstractJdbcRepository protected constructor(dataSource: DataSource) {

    private val objectMapper: ObjectMapper = ObjectMapperFactory.create()

    @Suppress("LeakingThis")
    val jdbcTemplate: JdbcTemplate = createJdbcTemplate(dataSource)

    val namedParameterJdbcTemplate: NamedParameterJdbcTemplate = NamedParameterJdbcTemplate(jdbcTemplate)

    protected open fun createJdbcTemplate(dataSource: DataSource): JdbcTemplate = JdbcTemplate(dataSource)

    protected fun params(name: String, value: Any?): MapSqlParameterSource = MapSqlParameterSource(name, value)

    protected fun noParams(): MapSqlParameterSource = MapSqlParameterSource()

    protected fun dbCreate(sql: String, params: MapSqlParameterSource): Int {
        val keyHolder = GeneratedKeyHolder()
        namedParameterJdbcTemplate.update(sql, params, keyHolder, KEYS)
        return keyHolder.key!!.toInt()
    }

    protected fun <T : Any> getFirstItem(sql: String, criteria: MapSqlParameterSource, type: Class<T>): T? =
        namedParameterJdbcTemplate.queryForList(sql, criteria, type).firstOrNull()

    protected fun <T : Any> getFirstItem(sql: String, criteria: Map<String, *>, type: Class<T>): T? =
        namedParameterJdbcTemplate.queryForList(sql, criteria, type).firstOrNull()

    protected fun <T> getFirstItem(sql: String, criteria: MapSqlParameterSource, rowMapper: RowMapper<T>): T? =
        namedParameterJdbcTemplate.query(sql, criteria, rowMapper).firstOrNull()

    protected fun <T> getFirstItem(sql: String, criteria: Map<String, *>, rowMapper: RowMapper<T>): T? =
        namedParameterJdbcTemplate.query(sql, criteria, rowMapper).firstOrNull()

    protected fun <T> getOptional(sql: String, criteria: MapSqlParameterSource, rowMapper: RowMapper<T>): Optional<T & Any> =
        Optional.ofNullable(getFirstItem(sql, criteria, rowMapper))

    protected fun <T : Any> getOptional(sql: String, criteria: MapSqlParameterSource, type: Class<T>): Optional<T> =
        Optional.ofNullable(getFirstItem(sql, criteria, type))

    @Throws(SQLException::class)
    protected fun id(rs: ResultSet): ID = id(rs, "id")

    @Throws(SQLException::class)
    protected fun id(rs: ResultSet, idColumn: String): ID = id(rs.getInt(idColumn))

    protected fun id(id: Int): ID = ID.of(id)

    @Throws(SQLException::class)
    fun readSignature(rs: ResultSet): Signature = readSignature(rs, "creation", "creator")

    @Throws(SQLException::class)
    protected fun readSignature(rs: ResultSet, creationColumn: String, creatorColumn: String): Signature =
        Signature.of(
            Time.fromStorage(rs.getString(creationColumn))!!,
            rs.getString(creatorColumn)
        )

    /**
     * Signature of a signed table, with its actor read from the `ACTOR` column.
     *
     * @see readSignature
     */
    @Throws(SQLException::class)
    fun readSignatureWithActor(rs: ResultSet): Signature = readSignature(rs, "creation", "creator", "actor")

    /**
     * Signature with its actor, read from a JSONB column. A query which does not select this column
     * gives no actor, that is, a person's signature.
     *
     * @param rs             Row to read
     * @param creationColumn Column of the time
     * @param creatorColumn  Column of the user name
     * @param actorColumn    JSONB column of the actor, null for a person
     */
    @Throws(SQLException::class)
    protected fun readSignature(
        rs: ResultSet,
        creationColumn: String,
        creatorColumn: String,
        actorColumn: String,
    ): Signature =
        readSignature(rs, creationColumn, creatorColumn).withActor(readSignatureActor(rs, actorColumn))

    /**
     * Actor of a signature, read from a JSONB column, null for a person or when the query does not
     * select the column.
     */
    @Throws(SQLException::class)
    protected fun readSignatureActor(rs: ResultSet, actorColumn: String): SignatureActor? {
        try {
            rs.findColumn(actorColumn)
        } catch (_: SQLException) {
            return null
        }
        return readJson(SignatureActor::class.java, rs, actorColumn)
    }

    /**
     * JSON of the actor of a signature, to store with `CAST(:actor AS JSONB)`, null for a person.
     */
    protected fun writeSignatureActor(signature: Signature?): String? =
        if (signature != null) writeJson(signature.actor) else null

    @Throws(SQLException::class)
    protected fun <E : Enum<E>> getEnum(enumClass: Class<E>, rs: ResultSet, columnName: String): E? {
        val value = rs.getString(columnName)
        return if (value == null) {
            null
        } else {
            java.lang.Enum.valueOf(enumClass, value)
        }
    }

    protected fun writeJson(any: Any?): String? =
        if (any == null) {
            null
        } else {
            try {
                objectMapper.writeValueAsString(any)
            } catch (e: JacksonException) {
                throw JsonWritingException(e)
            }
        }

    @Throws(SQLException::class)
    protected fun readJson(rs: ResultSet, column: String): JsonNode? = readJson(rs.getString(column))

    protected fun readJson(json: String?): JsonNode? =
        try {
            if (StringUtils.isBlank(json)) {
                null
            } else {
                objectMapper.readTree(json)
            }
        } catch (ex: JacksonException) {
            throw JsonParsingException(ex)
        }

    @Throws(SQLException::class)
    protected fun <T> readJson(type: Class<T>, rs: ResultSet, column: String): T? {
        val json = rs.getString(column)
        return try {
            if (StringUtils.isBlank(json)) {
                null
            } else {
                objectMapper.readValue(json, type)
            }
        } catch (ex: JacksonException) {
            throw JsonParsingException(ex)
        }
    }

    @Throws(SQLException::class)
    protected fun toDocument(rs: ResultSet): Document? = toDocument(rs, "imagetype", "imagebytes")

    @Throws(SQLException::class)
    protected fun toDocument(rs: ResultSet, typeColumn: String, bytesColumn: String): Document? {
        val type = rs.getString(typeColumn)
        val bytes = rs.getBytes(bytesColumn)
        return if (StringUtils.isNotBlank(type) && bytes != null && bytes.isNotEmpty()) {
            Document(type!!, bytes)
        } else {
            null
        }
    }

    companion object {

        /**
         * List of keys generated by the database
         */
        @JvmField
        protected val KEYS = arrayOf("id")

        @JvmStatic
        fun dateTimeForDB(time: LocalDateTime?): String? = time?.let { Time.store(it) }

    }

}
