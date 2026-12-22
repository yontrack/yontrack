package net.nemerosa.ontrack.json

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class JDKLocalDateTimeSerializerTest {

    @Test
    fun toJson() {
        assertEquals(
            "\"2014-03-20T20:44:00Z\"",
            ObjectMapperFactory.create().writeValueAsString(LocalDateTime.of(2014, 3, 20, 20, 44))
        )
    }

    @Test
    fun toJson_null() {
        assertEquals(
            "{\"time\":null}",
            ObjectMapperFactory.create().writeValueAsString(LDTContainer(null))
        )
    }

    @Test
    fun fromJson_null() {
        assertNull(
            ObjectMapperFactory.create().readValue("{}", LDTContainer::class.java).time
        )
    }

    @Test
    fun fromJson_blank() {
        assertNull(
            ObjectMapperFactory.create().readValue("\"\"", LocalDateTime::class.java)
        )
    }

    @Test
    fun fromJson_with_zone() {
        assertEquals(
            LocalDateTime.of(2014, 3, 20, 7, 30),
            ObjectMapperFactory.create().readValue("\"2014-03-20T07:30:00.000Z\"", LocalDateTime::class.java)
        )
    }

    @Test
    fun fromJson_without_zone() {
        assertEquals(
            LocalDateTime.of(2014, 3, 20, 7, 30),
            ObjectMapperFactory.create().readValue("\"2014-03-20T07:30:00.000\"", LocalDateTime::class.java)
        )
    }

    @Test
    fun fromJson_without_millis() {
        assertEquals(
            LocalDateTime.of(2014, 3, 20, 7, 30),
            ObjectMapperFactory.create().readValue("\"2014-03-20T07:30:00\"", LocalDateTime::class.java)
        )
    }

    @Test
    fun fromJson_without_seconds() {
        assertEquals(
            LocalDateTime.of(2014, 3, 20, 7, 30),
            ObjectMapperFactory.create().readValue("\"2014-03-20T07:30\"", LocalDateTime::class.java)
        )
    }

}
