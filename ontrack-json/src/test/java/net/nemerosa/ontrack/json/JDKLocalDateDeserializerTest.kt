package net.nemerosa.ontrack.json

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDate

class JDKLocalDateDeserializerTest {

    @Test
    fun null_string() {
        assertNull(JDKLocalDateDeserializer.parse(null))
    }

    @Test
    fun blank_string() {
        assertNull(JDKLocalDateDeserializer.parse(""))
    }

    @Test
    fun date_only() {
        assertEquals(
            LocalDate.of(2014, 7, 14),
            JDKLocalDateDeserializer.parse("2014-07-14")
        )
    }

    @Test
    fun date_time_zone() {
        assertEquals(
            LocalDate.of(2014, 7, 14),
            JDKLocalDateDeserializer.parse("2014-07-14T22:00:00.000Z")
        )
    }

    @Test
    fun date_time() {
        assertEquals(
            LocalDate.of(2014, 7, 14),
            JDKLocalDateDeserializer.parse("2014-07-14T22:00:00.000")
        )
    }

}
