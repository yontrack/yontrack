package net.nemerosa.ontrack.json

import org.apache.commons.lang3.StringUtils
import tools.jackson.core.JsonParser
import tools.jackson.databind.DeserializationContext
import tools.jackson.databind.ValueDeserializer
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

class JDKLocalDateDeserializer : ValueDeserializer<LocalDate>() {

    override fun deserialize(jp: JsonParser, ctxt: DeserializationContext): LocalDate? {
        val s: String? = jp.readValueAs(String::class.java)
        return parse(s)
    }

    companion object {
        fun parse(s: String?): LocalDate? =
            if (StringUtils.isNotBlank(s)) {
                // Tries first with date only
                try {
                    LocalDate.parse(s, DateTimeFormatter.ofPattern("yyyy-MM-dd"))
                } catch (_: DateTimeParseException) {
                    try {
                        // ... with a time zone
                        LocalDateTime.ofInstant(Instant.parse(s), ZoneOffset.UTC).toLocalDate()
                    } catch (_: DateTimeParseException) {
                        // ... with a date and time
                        LocalDateTime.parse(s, DateTimeFormatter.ISO_LOCAL_DATE_TIME).toLocalDate()
                    }
                }
            } else {
                null
            }
    }
}
