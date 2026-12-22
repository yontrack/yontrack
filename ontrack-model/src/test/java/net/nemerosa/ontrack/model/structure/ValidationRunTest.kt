package net.nemerosa.ontrack.model.structure

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class ValidationRunTest {

    @Test
    fun of() {
        val project = Project.of(NameDescription("P", "Project")).withId(ID.of(1))
        val branch = Branch.of(project, NameDescription("B", "Branch")).withId(ID.of(1))
        val build = Build.of(branch, NameDescription("1", "Build 1"), Signature.of("user")).withId(ID.of(1))
        val stamp = ValidationStamp.of(branch, NameDescription("S", "Stamp")).withId(ID.of(1))
        val statusId = ValidationRunStatusID.of(ValidationRunStatusID.PASSED, "Passed", true, true)
        val run = ValidationRun.of(
            build,
            stamp,
            1,
            Signature.of("validator"),
            statusId,
            "Some validation"
        )
        // Checks
        Entity.isEntityNew(run, "Validation run must be new")
        assertSame(build, run.build)
        assertSame(stamp, run.validationStamp)
        assertEquals(1, run.runOrder)
        val statuses = run.validationRunStatuses
        assertNotNull(statuses)
        assertEquals(1, statuses.size)
        val status = statuses[0]
        assertSame(statusId, status.statusID)
        assertEquals("Some validation", status.description)
        assertEquals("validator", status.signature.user.name)
    }

}
