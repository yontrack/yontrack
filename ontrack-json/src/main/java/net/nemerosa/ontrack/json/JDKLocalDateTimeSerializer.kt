package net.nemerosa.ontrack.json

import tools.jackson.core.JsonGenerator
import tools.jackson.databind.SerializationContext
import tools.jackson.databind.ValueSerializer
import java.time.LocalDateTime
import java.time.ZoneOffset

class JDKLocalDateTimeSerializer : ValueSerializer<LocalDateTime>() {
    override fun serialize(value: LocalDateTime?, jgen: JsonGenerator, provider: SerializationContext) {
        if (value != null) {
            jgen.writeString(value.toInstant(ZoneOffset.UTC).toString())
        } else {
            jgen.writeNull()
        }
    }
}
