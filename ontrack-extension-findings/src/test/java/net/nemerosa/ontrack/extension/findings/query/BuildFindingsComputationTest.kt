package net.nemerosa.ontrack.extension.findings.query

import net.nemerosa.ontrack.extension.findings.model.Finding
import net.nemerosa.ontrack.extension.findings.model.FindingKind
import net.nemerosa.ontrack.extension.findings.model.FindingObservation
import net.nemerosa.ontrack.extension.findings.model.FindingSeverity
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BuildFindingsComputationTest {

    private val time = LocalDateTime.of(2026, 12, 1, 10, 0)

    private fun finding(id: Int, externalId: String = "CVE-$id") = Finding(
        id = id,
        projectId = 1,
        scanner = "trivy",
        externalId = externalId,
        location = "",
        kind = FindingKind.IMAGE,
        title = externalId,
        url = null,
        firstSeen = time,
        lastSeen = time,
        resolvedAt = null,
        maxSeverity = FindingSeverity.CRITICAL,
    )

    private fun observation(
        findingId: Int,
        runId: Int,
        severity: FindingSeverity = FindingSeverity.HIGH,
        installedVersion: String? = null,
    ) = FindingObservation(
        findingId = findingId,
        validationRunId = runId,
        time = time,
        severity = severity,
        rawSeverity = severity.name.lowercase(),
        installedVersion = installedVersion,
        fixedVersion = null,
        acceptance = null,
    )

    private fun scan(
        stampId: Int,
        stampName: String,
        vararg observations: FindingObservation,
        previouslyReported: Set<Int>? = null,
        kind: FindingKind? = FindingKind.IMAGE,
        previousBuildId: Int? = previouslyReported?.let { 1 },
    ) = BuildFindingsComputation.Scan(
        validationStampId = stampId,
        validationStampName = stampName,
        kind = kind,
        observations = observations.toList(),
        previouslyReported = previouslyReported,
        previousBuildId = previousBuildId,
    )

    private val findings = (1..5).associateWith { finding(it) }

    @Test
    fun `A finding reported by two stamps is one row, with the highest severity and its observation`() {
        val rows = BuildFindingsComputation.consolidate(
            scans = listOf(
                scan(10, "image", observation(1, 100, FindingSeverity.MEDIUM, installedVersion = "1.0")),
                scan(20, "deps", observation(1, 200, FindingSeverity.CRITICAL, installedVersion = "2.0")),
            ),
            findings = findings,
        )
        val row = rows.single()
        assertEquals(1, row.finding.id)
        assertEquals(FindingSeverity.CRITICAL, row.highest.severity)
        assertEquals("2.0", row.highest.installedVersion)
        // Observations ordered by stamp name
        assertEquals(listOf(200, 100), row.observations.map { it.validationRunId })
    }

    @Test
    fun `A stamp without any earlier run makes its findings new`() {
        val rows = BuildFindingsComputation.consolidate(
            scans = listOf(scan(10, "image", observation(1, 100))),
            findings = findings,
        )
        assertTrue(rows.single().new)
    }

    @Test
    fun `A finding reported earlier by one of its stamps is not new`() {
        val rows = BuildFindingsComputation.consolidate(
            scans = listOf(
                scan(10, "image", observation(1, 100), previouslyReported = emptySet()),
                scan(20, "deps", observation(1, 200), previouslyReported = setOf(1)),
            ),
            findings = findings,
        )
        assertFalse(rows.single().new)
    }

    @Test
    fun `A finding absent from the previous runs of all its stamps is new`() {
        val rows = BuildFindingsComputation.consolidate(
            scans = listOf(
                scan(10, "image", observation(1, 100), observation(2, 100), previouslyReported = setOf(2)),
            ),
            findings = findings,
        ).associateBy { it.finding.id }
        assertTrue(rows.getValue(1).new)
        assertFalse(rows.getValue(2).new)
    }

    @Test
    fun `Order - highest severity first, then new first, then external ID`() {
        val rows = BuildFindingsComputation.consolidate(
            scans = listOf(
                scan(
                    10, "image",
                    observation(1, 100, FindingSeverity.LOW),
                    observation(2, 100, FindingSeverity.HIGH),
                    observation(3, 100, FindingSeverity.HIGH),
                    observation(4, 100, FindingSeverity.HIGH),
                    observation(5, 100, FindingSeverity.CRITICAL),
                    previouslyReported = setOf(2),
                ),
            ),
            findings = findings,
        )
        assertEquals(listOf(5, 3, 4, 2, 1), rows.map { it.finding.id })
    }

    @Test
    fun `Observations of unknown findings are ignored`() {
        val rows = BuildFindingsComputation.consolidate(
            scans = listOf(scan(10, "image", observation(99, 100))),
            findings = findings,
        )
        assertTrue(rows.isEmpty())
    }

    @Test
    fun `The kinds of a row are the kinds of the scans reporting it, the kind of the finding without any`() {
        val rows = BuildFindingsComputation.consolidate(
            scans = listOf(
                scan(10, "image", observation(1, 100), kind = FindingKind.IMAGE),
                scan(20, "deps", observation(1, 200), observation(2, 200), kind = FindingKind.DEPENDENCIES),
                scan(30, "legacy", observation(3, 300), kind = null),
            ),
            findings = findings,
        ).associateBy { it.finding.id }
        assertEquals(setOf(FindingKind.IMAGE, FindingKind.DEPENDENCIES), rows.getValue(1).kinds)
        assertEquals(setOf(FindingKind.DEPENDENCIES), rows.getValue(2).kinds)
        // The kind of the finding itself
        assertEquals(setOf(FindingKind.IMAGE), rows.getValue(3).kinds)
    }

    @Test
    fun `The previous build is the one all the scans compared with`() {
        assertEquals(
            7,
            BuildFindingsComputation.previousBuildId(
                listOf(scan(10, "a", previousBuildId = 7), scan(20, "b", previousBuildId = 7))
            )
        )
        assertEquals(
            null,
            BuildFindingsComputation.previousBuildId(
                listOf(scan(10, "a", previousBuildId = 7), scan(20, "b", previousBuildId = 6))
            )
        )
        assertEquals(
            null,
            BuildFindingsComputation.previousBuildId(
                listOf(scan(10, "a", previousBuildId = 7), scan(20, "b", previousBuildId = null))
            )
        )
        assertEquals(null, BuildFindingsComputation.previousBuildId(listOf(scan(10, "a"))))
    }
}
