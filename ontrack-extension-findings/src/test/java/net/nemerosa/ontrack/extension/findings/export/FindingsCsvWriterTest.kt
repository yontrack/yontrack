package net.nemerosa.ontrack.extension.findings.export

import com.opencsv.CSVReader
import net.nemerosa.ontrack.extension.findings.export.FindingsExportFixtures.buildExport
import net.nemerosa.ontrack.extension.findings.export.FindingsExportFixtures.finding
import net.nemerosa.ontrack.extension.findings.export.FindingsExportFixtures.projectExport
import net.nemerosa.ontrack.extension.findings.export.FindingsExportFixtures.row
import net.nemerosa.ontrack.extension.findings.export.FindingsExportFixtures.writeToString
import net.nemerosa.ontrack.extension.findings.model.FindingAcceptance
import net.nemerosa.ontrack.extension.findings.model.FindingState
import org.junit.jupiter.api.Test
import java.io.StringReader
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FindingsCsvWriterTest {

    private val writer = FindingsCsvWriter()

    private fun lines(export: FindingsExport): List<Map<String, String>> {
        val rows = CSVReader(StringReader(writer.writeToString(export))).readAll()
        val header = rows.first().toList()
        return rows.drop(1).map { header.zip(it.toList()).toMap() }
    }

    @Test
    fun `Project export columns`() {
        val text = writer.writeToString(projectExport(row()))
        assertEquals(
            "project,scanner,externalId,title,url,severity,kind,location,components,state,exposedOn,firstSeen,lastSeen," +
                    "acceptanceStatement,acceptanceExpiresAt,acceptanceSource,findingUri",
            text.lineSequence().first().replace("\"", ""),
        )
        assertTrue(text.contains("\r\n"), "RFC 4180 line ends")
    }

    @Test
    fun `Project export row`() {
        val line = lines(
            projectExport(
                row(
                    exposedOn = listOf("main", "release/1.0"),
                    acceptance = FindingAcceptance("Not reachable, \"really\"", LocalDate.of(2027, 3, 31), "suppressions.yaml"),
                    components = listOf("backend", "frontend"),
                )
            )
        ).single()
        assertEquals(
            mapOf(
                "project" to "payments",
                "scanner" to "trivy",
                "externalId" to "CVE-2026-0001",
                "title" to "Remote code execution in lib",
                "url" to "https://avd.aquasec.com/nvd/cve-2026-0001",
                "severity" to "HIGH",
                "kind" to "DEPENDENCIES",
                "location" to "pkg:maven/org.example/lib",
                "components" to "backend; frontend",
                "state" to "ACCEPTED",
                "exposedOn" to "main;release/1.0",
                "firstSeen" to "2026-12-16T10:30:00Z",
                "lastSeen" to "2026-12-25T10:30:00Z",
                "acceptanceStatement" to "Not reachable, \"really\"",
                "acceptanceExpiresAt" to "2027-03-31",
                "acceptanceSource" to "suppressions.yaml",
                "findingUri" to "https://yontrack.example.com/extension/findings/finding/1",
            ),
            line,
        )
    }

    @Test
    fun `Build export columns and row`() {
        val line = lines(
            buildExport(
                row(
                    finding(url = null),
                    new = true,
                    stamps = listOf("image-scan", "dependencies-scan"),
                    stateOnBranch = FindingState.OPEN,
                )
            )
        ).single()
        assertEquals(
            listOf(
                "project", "branch", "build", "scanner", "externalId", "title", "url", "severity", "kind", "location", "components",
                "installedVersion", "fixedVersion", "new", "stamps", "stateOnBranch", "state", "exposedOn",
                "firstSeen", "lastSeen", "acceptanceStatement", "acceptanceExpiresAt", "acceptanceSource", "findingUri",
            ),
            line.keys.toList(),
        )
        assertEquals("main", line["branch"])
        assertEquals("1.2.0", line["build"])
        assertEquals("", line["url"])
        assertEquals("1.0.0", line["installedVersion"])
        assertEquals("1.0.1", line["fixedVersion"])
        assertEquals("true", line["new"])
        assertEquals("image-scan;dependencies-scan", line["stamps"])
        assertEquals("OPEN", line["stateOnBranch"])
        assertEquals("", line["components"])
    }

    @Test
    fun `Build export components`() {
        val line = lines(buildExport(row(components = listOf("frontend")))).single()
        assertEquals("frontend", line["components"])
    }

    @Test
    fun `A cell starting like a formula is neutralised`() {
        val line = lines(projectExport(row(finding(title = "=HYPERLINK(\"http://evil\")")))).single()
        assertEquals("'=HYPERLINK(\"http://evil\")", line["title"])
    }

    @Test
    fun `No finding, the header only`() {
        assertEquals(emptyList(), lines(projectExport()))
    }
}
