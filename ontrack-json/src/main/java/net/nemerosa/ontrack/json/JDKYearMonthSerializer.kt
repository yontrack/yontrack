package net.nemerosa.ontrack.json

import tools.jackson.core.JsonGenerator
import tools.jackson.databind.SerializationContext
import tools.jackson.databind.ValueSerializer
import java.time.YearMonth

class JDKYearMonthSerializer : ValueSerializer<YearMonth>() {

    override fun serialize(value: YearMonth, jgen: JsonGenerator, provider: SerializationContext) {
        val map = linkedMapOf(
            "year" to value.year,
            "month" to value.monthValue,
        )
        provider.writeValue(jgen, map)
    }

}
