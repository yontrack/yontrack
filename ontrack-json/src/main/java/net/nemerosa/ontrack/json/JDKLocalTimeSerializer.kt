package net.nemerosa.ontrack.json

import tools.jackson.core.JsonGenerator
import tools.jackson.databind.SerializationContext
import tools.jackson.databind.ValueSerializer
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class JDKLocalTimeSerializer : ValueSerializer<LocalTime>() {
    override fun serialize(value: LocalTime?, jgen: JsonGenerator, provider: SerializationContext) {
        if (value != null) {
            jgen.writeString(value.format(DateTimeFormatter.ofPattern("HH:mm")))
        } else {
            jgen.writeNull()
        }
    }
}
