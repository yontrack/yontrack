package net.nemerosa.ontrack.json

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalTime

class JDKLocalTimeSerializerTest {

    @Test
    fun toJson() {
        assertEquals(
            "\"20:44\"",
            ObjectMapperFactory.create().writeValueAsString(LocalTime.of(20, 44))
        )
    }

    @Test
    fun toJson_null() {
        assertEquals(
            "{\"time\":null}",
            ObjectMapperFactory.create().writeValueAsString(LTContainer(null))
        )
    }

    @Test
    fun fromJson() {
        assertEquals(
            LocalTime.of(7, 30),
            ObjectMapperFactory.create().readValue("\"07:30\"", LocalTime::class.java)
        )
    }

    @Test
    fun fromJson_null() {
        assertNull(
            ObjectMapperFactory.create().readValue("{\"time\":null}", LTContainer::class.java).time
        )
    }

    @Test
    fun fromJson_blank() {
        assertNull(
            ObjectMapperFactory.create().readValue("{\"time\":\"\"}", LTContainer::class.java).time
        )
    }

    @Test
    fun fromJson_none() {
        assertNull(
            ObjectMapperFactory.create().readValue("{}", LTContainer::class.java).time
        )
    }

}
