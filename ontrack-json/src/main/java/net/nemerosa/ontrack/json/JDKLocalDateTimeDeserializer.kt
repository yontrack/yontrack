package net.nemerosa.ontrack.json

import org.apache.commons.lang3.StringUtils
import tools.jackson.core.JsonParser
import tools.jackson.databind.DeserializationContext
import tools.jackson.databind.ValueDeserializer
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

class JDKLocalDateTimeDeserializer : ValueDeserializer<LocalDateTime>() {

    override fun deserialize(jp: JsonParser, ctxt: DeserializationContext): LocalDateTime? {
        val s: String? = jp.readValueAs(String::class.java)
        return if (StringUtils.isNotBlank(s)) {
            // Tries first with local date time
            try {
                LocalDateTime.parse(s, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
            } catch (_: DateTimeParseException) {
                // ... with a time zone
                LocalDateTime.ofInstant(Instant.parse(s), ZoneOffset.UTC)
            }
        } else {
            null
        }
    }
}
