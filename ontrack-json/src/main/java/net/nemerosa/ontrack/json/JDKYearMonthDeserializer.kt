package net.nemerosa.ontrack.json

import tools.jackson.core.JsonParser
import tools.jackson.databind.DeserializationContext
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ValueDeserializer
import java.time.YearMonth

class JDKYearMonthDeserializer : ValueDeserializer<YearMonth>() {
    override fun deserialize(jp: JsonParser, ctxt: DeserializationContext): YearMonth {
        val node: JsonNode = jp.readValueAsTree()
        val year = node.path("year").asInt()
        val month = node.path("month").asInt()
        return YearMonth.of(year, month)
    }
}
