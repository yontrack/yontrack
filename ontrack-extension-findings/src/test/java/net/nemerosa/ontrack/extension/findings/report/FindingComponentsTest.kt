package net.nemerosa.ontrack.extension.findings.report

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FindingComponentsTest {

    @Test
    fun `Absent is no component`() {
        assertNull(FindingComponents.normalise(null, "findings"))
    }

    @Test
    fun `Blank is no component`() {
        assertNull(FindingComponents.normalise("", "findings"))
        assertNull(FindingComponents.normalise("   ", "findings"))
    }

    @Test
    fun `Trimmed, case kept`() {
        assertEquals("Frontend", FindingComponents.normalise("  Frontend \t", "findings"))
    }

    @Test
    fun `At most 100 characters`() {
        val max = "x".repeat(100)
        assertEquals(max, FindingComponents.normalise(" $max ", "findings"))
        val ex = assertThrows<FindingsReportFormatException> {
            FindingComponents.normalise("x".repeat(101), "sarif")
        }
        assertEquals(
            "Invalid findings report (format `sarif`): `component`: must not be longer than 100 characters",
            ex.message
        )
    }
}
