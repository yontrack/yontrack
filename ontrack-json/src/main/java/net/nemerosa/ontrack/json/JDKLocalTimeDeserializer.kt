package net.nemerosa.ontrack.json

import org.apache.commons.lang3.StringUtils
import tools.jackson.core.JsonParser
import tools.jackson.databind.DeserializationContext
import tools.jackson.databind.ValueDeserializer
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class JDKLocalTimeDeserializer : ValueDeserializer<LocalTime>() {

    override fun deserialize(jp: JsonParser, ctxt: DeserializationContext): LocalTime? {
        val s: String? = jp.readValueAs(String::class.java)
        return if (StringUtils.isNotBlank(s)) {
            LocalTime.parse(s, DateTimeFormatter.ofPattern("HH:mm"))
        } else {
            null
        }
    }
}
