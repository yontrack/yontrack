package net.nemerosa.ontrack.extension.general

import tools.jackson.databind.JsonNode
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.model.json.schema.JsonAnyOfType
import net.nemerosa.ontrack.model.json.schema.JsonStringType
import net.nemerosa.ontrack.model.json.schema.JsonType
import net.nemerosa.ontrack.model.json.schema.JsonTypeBuilder
import net.nemerosa.ontrack.model.json.schema.toType
import net.nemerosa.ontrack.model.structure.PropertyAlias
import org.springframework.stereotype.Component

/**
 * `schedule: "*&#47;15 * * * *"` (UTC), or `schedule: { cron: "0 2 * * *", timeZone: Europe/Brussels }`.
 */
@Component
class ValidationSchedulePropertyAlias : PropertyAlias {
    override val alias: String = "schedule"

    override val type: String = ValidationSchedulePropertyType::class.java.name

    override fun parseConfig(data: JsonNode): JsonNode =
        if (data.isString) {
            ValidationScheduleProperty(cron = data.asString())
        } else {
            data.parse<ValidationScheduleProperty>()
        }.validate().asJson()

    override fun createJsonType(jsonTypeBuilder: JsonTypeBuilder): JsonType =
        JsonAnyOfType(
            listOf(
                JsonStringType("Cron expression of the expected runs, evaluated in UTC"),
                jsonTypeBuilder.toType(ValidationScheduleProperty::class),
            )
        )
}
