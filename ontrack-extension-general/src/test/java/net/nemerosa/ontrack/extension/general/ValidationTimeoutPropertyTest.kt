package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import tools.jackson.databind.node.JsonNodeFactory
import kotlin.test.assertEquals

/**
 * Parsing of the explicit timeout of a validation stamp (#2292).
 */
class ValidationTimeoutPropertyTest {

    private val alias = ValidationTimeoutPropertyAlias()

    private fun minutes(value: String) = ValidationTimeoutProperty.parse(value).minutes

    @Test
    fun `Shorthand durations`() {
        assertEquals(45, minutes("45m"))
        assertEquals(120, minutes("2h"))
        assertEquals(2 * 24 * 60, minutes("2d"))
    }

    @Test
    fun `ISO durations`() {
        assertEquals(90, minutes("PT1H30M"))
    }

    @Test
    fun `A number is a number of seconds`() {
        assertEquals(90, minutes("5400"))
    }

    @Test
    fun `Rounded up to the minute, at least 1 minute`() {
        assertEquals(2, minutes("61s"))
        assertEquals(1, minutes("10s"))
        assertEquals(1, minutes("0"))
    }

    @Test
    fun `An invalid duration is rejected`() {
        assertThrows<ValidationTimeoutDurationException> { ValidationTimeoutProperty.parse("1h30m") }
        assertThrows<ValidationTimeoutDurationException> { ValidationTimeoutProperty.parse("soon") }
    }

    @Test
    fun `Less than 1 minute is rejected`() {
        assertThrows<ValidationTimeoutMinutesException> { ValidationTimeoutProperty(minutes = 0).validate() }
    }

    @Test
    fun `Alias as a string, a number of seconds or an object`() {
        assertEquals(ValidationTimeoutProperty(90), alias.parseConfig(JsonNodeFactory.instance.stringNode("90m")).parse())
        assertEquals(ValidationTimeoutProperty(2), alias.parseConfig(JsonNodeFactory.instance.numberNode(90)).parse())
        assertEquals(ValidationTimeoutProperty(30), alias.parseConfig(mapOf("minutes" to 30).asJson()).parse())
    }
}
