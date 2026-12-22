package net.nemerosa.ontrack.repository.support.store

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.model.structure.NameDescription
import net.nemerosa.ontrack.model.structure.Project
import net.nemerosa.ontrack.model.structure.Signature
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tools.jackson.databind.node.IntNode

class EntityDataStoreRecordTest {

    @Test
    fun compare_on_date_only() {
        val project = Project.of(NameDescription.nd("P", ""))
        val now = Time.now()
        val t1 = now.minusDays(1)
        val t2 = now.minusDays(2)
        val records = listOf(
            EntityDataStoreRecord(
                1, project, "TEST", "N1", null,
                Signature.of(t1, "test"), IntNode(10)
            ),
            EntityDataStoreRecord(
                2, project, "TEST", "N1", null,
                Signature.of(t2, "test"), IntNode(10)
            )
        ).sorted()
        assertTrue(
            records[0].id == 1,
            "Newest record is first"
        )
    }

    @Test
    fun compare_on_id_needed() {
        val project = Project.of(NameDescription.nd("P", ""))
        val now = Time.now()
        val records = listOf(
            EntityDataStoreRecord(
                1, project, "TEST", "N1", null,
                Signature.of(now, "test"), IntNode(10)
            ),
            EntityDataStoreRecord(
                2, project, "TEST", "N1", null,
                Signature.of(now, "test"), IntNode(10)
            )
        ).sorted()
        assertTrue(
            records[0].id == 2,
            "Newest record is first by ID if dates are equal"
        )
    }

}
