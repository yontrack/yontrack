package net.nemerosa.ontrack.repository.support

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.repository.support.AbstractJdbcRepository.Companion.dateTimeForDB
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class AbstractJdbcRepositoryTest {

    @Test
    fun dateTimeForDB_null() {
        assertNull(dateTimeForDB(null))
    }

    @Test
    fun dateTimeForDB_ok() {
        assertEquals("2014-05-22T22:07:10", dateTimeForDB(LocalDateTime.of(2014, 5, 22, 22, 7, 10)))
    }

    @Test
    fun dateTime_to_and_from_db() {
        val time = LocalDateTime.of(2014, 5, 22, 22, 7, 10)
        // In the database:
        val db = dateTimeForDB(time)
        assertEquals("2014-05-22T22:07:10", db)
        // Back from the database:
        val back = Time.fromStorage(db)
        assertEquals(time, back)
    }

}
