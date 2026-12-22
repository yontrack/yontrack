package net.nemerosa.ontrack.json

import tools.jackson.core.JsonGenerator
import tools.jackson.databind.SerializationContext
import tools.jackson.databind.ValueSerializer
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class JDKLocalDateSerializer : ValueSerializer<LocalDate>() {
    override fun serialize(value: LocalDate?, jgen: JsonGenerator, provider: SerializationContext) {
        if (value != null) {
            jgen.writeString(value.format(DateTimeFormatter.ofPattern("yyyy-MM-dd")))
        } else {
            jgen.writeNull()
        }
    }
}
