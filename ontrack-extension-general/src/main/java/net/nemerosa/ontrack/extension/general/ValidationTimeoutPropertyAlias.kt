package net.nemerosa.ontrack.extension.general

import tools.jackson.databind.JsonNode
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.model.json.schema.JsonAnyOfType
import net.nemerosa.ontrack.model.json.schema.JsonIntType
import net.nemerosa.ontrack.model.json.schema.JsonStringType
import net.nemerosa.ontrack.model.json.schema.JsonType
import net.nemerosa.ontrack.model.json.schema.JsonTypeBuilder
import net.nemerosa.ontrack.model.json.schema.toType
import net.nemerosa.ontrack.model.structure.PropertyAlias
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * `timeout: 90m`, `timeout: 2h`, `timeout: PT1H30M` or a number of seconds, rounded up to the minute (#2292) -
 * or `timeout: { minutes: 90 }`.
 */
@Component
class ValidationTimeoutPropertyAlias : PropertyAlias {
    override val alias: String = "timeout"

    override val type: String = ValidationTimeoutPropertyType::class.java.name

    override fun parseConfig(data: JsonNode): JsonNode =
        when {
            data.isString -> ValidationTimeoutProperty.parse(data.asString())
            data.isIntegralNumber -> ValidationTimeoutProperty.of(Duration.ofSeconds(data.asLong()))
            else -> data.parse<ValidationTimeoutProperty>()
        }.validate().asJson()

    override fun createJsonType(jsonTypeBuilder: JsonTypeBuilder): JsonType =
        JsonAnyOfType(
            listOf(
                JsonStringType("Duration such as 45m, 2h or PT1H30M, rounded up to the minute"),
                JsonIntType(description = "Number of seconds, rounded up to the minute"),
                jsonTypeBuilder.toType(ValidationTimeoutProperty::class),
            )
        )
}
