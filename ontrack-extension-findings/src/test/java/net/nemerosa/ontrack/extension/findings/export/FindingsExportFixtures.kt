package net.nemerosa.ontrack.extension.findings.export

import net.nemerosa.ontrack.extension.findings.model.Finding
import net.nemerosa.ontrack.extension.findings.model.FindingAcceptance
import net.nemerosa.ontrack.extension.findings.model.FindingKind
import net.nemerosa.ontrack.extension.findings.model.FindingSeverity
import net.nemerosa.ontrack.extension.findings.model.FindingState
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime

/**
 * Exports of findings, built by hand, for the tests of the writers.
 */
object FindingsExportFixtures {

    val time: LocalDateTime = LocalDateTime.of(2026, 12, 26, 10, 30, 0)

    fun finding(
        id: Int = 1,
        scanner: String = "trivy",
        externalId: String = "CVE-2026-0001",
        location: String = "pkg:maven/org.example/lib",
        kind: FindingKind = FindingKind.DEPENDENCIES,
        title: String = "Remote code execution in lib",
        url: String? = "https://avd.aquasec.com/nvd/cve-2026-0001",
        severity: FindingSeverity = FindingSeverity.HIGH,
    ) = Finding(
        id = id,
        projectId = 10,
        scanner = scanner,
        externalId = externalId,
        location = location,
        kind = kind,
        title = title,
        url = url,
        firstSeen = time.minusDays(10),
        lastSeen = time.minusDays(1),
        resolvedAt = null,
        maxSeverity = severity,
    )

    fun row(
        finding: Finding = finding(),
        severity: FindingSeverity = finding.maxSeverity,
        rawSeverity: String? = null,
        installedVersion: String? = "1.0.0",
        fixedVersion: String? = "1.0.1",
        acceptance: FindingAcceptance? = null,
        acceptanceEffective: Boolean = acceptance != null,
        state: FindingState? = if (acceptance != null) FindingState.ACCEPTED else FindingState.OPEN,
        exposedOn: List<String> = listOf("main"),
        exposedForSeconds: Long? = 3 * 86_400L,
        stateOnBranch: FindingState? = null,
        new: Boolean? = null,
        stamps: List<String> = emptyList(),
        components: List<String> = emptyList(),
    ) = FindingsExportRow(
        finding = finding,
        severity = severity,
        rawSeverity = rawSeverity,
        installedVersion = installedVersion,
        fixedVersion = fixedVersion,
        acceptance = acceptance,
        acceptanceEffective = acceptanceEffective,
        state = state,
        exposedOn = exposedOn,
        exposedForSeconds = exposedForSeconds,
        findingUri = "https://yontrack.example.com/extension/findings/finding/${finding.id}",
        stateOnBranch = stateOnBranch,
        new = new,
        stamps = stamps,
        components = components,
    )

    fun projectExport(
        vararg rows: FindingsExportRow,
        total: Int = rows.size,
        filters: List<FindingsExportCriterion> = emptyList(),
    ) = FindingsExport(
        scope = FindingsExportScope.OfProject("payments"),
        filters = filters,
        generatedAt = time,
        generatedBy = "Alice Admin",
        yontrackVersion = "6.1.0",
        pageUri = "https://yontrack.example.com/extension/findings/project/10",
        total = total,
        maxRows = 5000,
        counts = counts(rows.toList()) { it.state },
        newCount = null,
        scannedStamps = emptyList(),
        rows = rows.toList(),
    )

    fun buildExport(
        vararg rows: FindingsExportRow,
        total: Int = rows.size,
    ) = FindingsExport(
        scope = FindingsExportScope.OfBuild(project = "payments", branch = "main", build = "1.2.0"),
        filters = listOf(FindingsExportCriterion("New only", "Yes")),
        generatedAt = time,
        generatedBy = "Alice Admin",
        yontrackVersion = "6.1.0",
        pageUri = "https://yontrack.example.com/extension/findings/build/100?newOnly=true",
        total = total,
        maxRows = 5000,
        counts = counts(rows.toList()) { it.stateOnBranch },
        statesOnBranch = "main",
        newCount = rows.count { it.new == true },
        scannedStamps = listOf("image-scan", "dependencies-scan"),
        rows = rows.toList(),
    )

    private fun counts(rows: List<FindingsExportRow>, state: (FindingsExportRow) -> FindingState?) =
        rows.groupBy { it.severity }.mapValues { (_, list) -> list.groupingBy(state).eachCount() }

    fun FindingsExportWriter.writeToString(export: FindingsExport): String =
        ByteArrayOutputStream().also { write(export, it) }.toString(Charsets.UTF_8)
}
