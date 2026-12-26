package net.nemerosa.ontrack.extension.findings.export

import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import net.nemerosa.ontrack.extension.findings.export.FindingsExportFixtures.buildExport
import net.nemerosa.ontrack.extension.findings.export.FindingsExportFixtures.finding
import net.nemerosa.ontrack.extension.findings.export.FindingsExportFixtures.projectExport
import net.nemerosa.ontrack.extension.findings.export.FindingsExportFixtures.row
import net.nemerosa.ontrack.extension.findings.export.FindingsExportFixtures.writeToString
import net.nemerosa.ontrack.extension.findings.model.FindingAcceptance
import net.nemerosa.ontrack.extension.findings.model.FindingKind
import net.nemerosa.ontrack.extension.findings.model.FindingSeverity
import net.nemerosa.ontrack.extension.findings.model.FindingState
import net.nemerosa.ontrack.extension.findings.report.FindingsReportAcceptance
import net.nemerosa.ontrack.extension.findings.report.FindingsReportEntry
import net.nemerosa.ontrack.extension.findings.report.SarifFindingsReportParser
import net.nemerosa.ontrack.json.parseAsJson
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FindingsSarifWriterTest {

    private val writer = FindingsSarifWriter()

    private fun sarif(export: FindingsExport): JsonNode = writer.writeToString(export).parseAsJson()

    private fun FindingsExport.firstResult(): JsonNode = sarif(this).path("runs").path(0).path("results").path(0)

    @Test
    fun `SARIF 2_1_0 with one run per scanner, in the order of the rows`() {
        val json = sarif(
            projectExport(
                row(finding(id = 1, scanner = "trivy")),
                row(finding(id = 2, scanner = "semgrep", externalId = "java.lang.security.xss", location = "src/App.java", kind = FindingKind.CODE)),
                row(finding(id = 3, scanner = "trivy", externalId = "CVE-2026-0002")),
            )
        )
        assertEquals("2.1.0", json.path("version").stringValue())
        val runs = json.path("runs").values().toList()
        assertEquals(listOf("trivy", "semgrep"), runs.map { it.path("tool").path("driver").path("name").stringValue() })
        assertEquals(2, runs[0].path("results").size())
        assertEquals(
            listOf("yontrack/payments/trivy/", "yontrack/payments/semgrep/"),
            runs.map { it.path("automationDetails").path("id").stringValue() },
        )
    }

    @Test
    fun `One rule per external ID, with its title, link and highest security severity`() {
        val json = sarif(
            projectExport(
                row(finding(id = 1, location = "pkg:maven/a/b", severity = FindingSeverity.MEDIUM)),
                row(finding(id = 2, location = "pkg:maven/c/d", severity = FindingSeverity.CRITICAL)),
            )
        )
        val run = json.path("runs").path(0)
        val rules = run.path("tool").path("driver").path("rules")
        assertEquals(1, rules.size())
        val rule = rules.path(0)
        assertEquals("CVE-2026-0001", rule.path("id").stringValue())
        assertEquals("Remote code execution in lib", rule.path("shortDescription").path("text").stringValue())
        assertEquals("https://avd.aquasec.com/nvd/cve-2026-0001", rule.path("helpUri").stringValue())
        assertEquals("9.5", rule.path("properties").path("security-severity").stringValue())
        assertEquals(listOf("security"), rule.path("properties").path("tags").values().map { it.stringValue() })
        assertEquals(listOf(0, 0), run.path("results").values().map { it.path("ruleIndex").intValue() })
    }

    @Test
    fun `A link which is not an absolute http URI is not a help URI`() {
        val rule = sarif(projectExport(row(finding(url = "javascript:alert(1)"))))
            .path("runs").path(0).path("tool").path("driver").path("rules").path(0)
        assertTrue(rule.path("helpUri").isMissingNode)
    }

    @Test
    fun `The message is built from the stored fields`() {
        assertEquals(
            "Remote code execution in lib in pkg:maven/org.example/lib (installed 1.0.0, fixed 1.0.1)",
            projectExport(row()).firstResult().path("message").path("text").stringValue(),
        )
        assertEquals(
            "Hard-coded secret in 3",
            projectExport(
                row(
                    finding(title = "Hard-coded secret", location = "3", kind = FindingKind.SECRETS),
                    installedVersion = null,
                    fixedVersion = null,
                )
            ).firstResult().path("message").path("text").stringValue(),
        )
        assertEquals(
            "CSP header not set",
            projectExport(row(finding(title = "CSP header not set", location = ""), installedVersion = null, fixedVersion = null))
                .firstResult().path("message").path("text").stringValue(),
        )
    }

    @Test
    fun `Severity as a level and as a security severity`() {
        fun levelAndScore(severity: FindingSeverity, raw: String? = null): Pair<String, String?> {
            val result = projectExport(row(finding(severity = severity), rawSeverity = raw)).firstResult()
            return result.path("level").stringValue() to
                    result.path("properties").path("security-severity").takeIf { !it.isMissingNode }?.stringValue()
        }
        assertEquals("error" to "9.5", levelAndScore(FindingSeverity.CRITICAL))
        assertEquals("error" to "8.0", levelAndScore(FindingSeverity.HIGH))
        assertEquals("warning" to "5.5", levelAndScore(FindingSeverity.MEDIUM))
        assertEquals("note" to "2.0", levelAndScore(FindingSeverity.LOW))
        assertEquals("none" to null, levelAndScore(FindingSeverity.UNKNOWN))
        // The raw score when it matches the severity, the representative one otherwise
        assertEquals("error" to "7.5", levelAndScore(FindingSeverity.HIGH, "security-severity=7.5"))
        assertEquals("error" to "8.0", levelAndScore(FindingSeverity.HIGH, "security-severity=5.0"))
        assertEquals("error" to "8.0", levelAndScore(FindingSeverity.HIGH, "level=error"))
    }

    @Test
    fun `A purl is both the physical and the logical location, without any region`() {
        val location = projectExport(row()).firstResult().path("locations").path(0)
        assertEquals(
            "pkg:maven/org.example/lib",
            location.path("physicalLocation").path("artifactLocation").path("uri").stringValue(),
        )
        assertTrue(location.path("physicalLocation").path("region").isMissingNode)
        val logical = location.path("logicalLocations").path(0)
        assertEquals("pkg:maven/org.example/lib", logical.path("fullyQualifiedName").stringValue())
        assertEquals("package", logical.path("kind").stringValue())
    }

    @Test
    fun `A path is a physical location only, and an empty location is none`() {
        val path = projectExport(row(finding(location = "src/main/App.java"))).firstResult().path("locations").path(0)
        assertEquals("src/main/App.java", path.path("physicalLocation").path("artifactLocation").path("uri").stringValue())
        assertTrue(path.path("logicalLocations").isMissingNode)
        assertTrue(projectExport(row(finding(location = ""))).firstResult().path("locations").isMissingNode)
    }

    @Test
    fun `A stable fingerprint of the identity of the finding`() {
        val one = projectExport(row(finding(id = 1))).firstResult().path("partialFingerprints").path("yontrackFinding/v1").stringValue()
        val same = projectExport(row(finding(id = 2))).firstResult().path("partialFingerprints").path("yontrackFinding/v1").stringValue()
        val other = projectExport(row(finding(location = "pkg:maven/other"))).firstResult().path("partialFingerprints").path("yontrackFinding/v1").stringValue()
        assertEquals(64, one.length)
        assertEquals(one, same)
        assertTrue(one != other)
    }

    @Test
    fun `An acceptance which holds is an accepted external suppression`() {
        val result = projectExport(
            row(acceptance = FindingAcceptance("Not reachable", LocalDate.of(2027, 3, 31), "security/suppressions.yaml"))
        ).firstResult()
        val suppression = result.path("suppressions").path(0)
        assertEquals("external", suppression.path("kind").stringValue())
        assertEquals("accepted", suppression.path("status").stringValue())
        assertEquals("Not reachable", suppression.path("justification").stringValue())
        assertEquals("2027-03-31", suppression.path("properties").path("expiresAt").stringValue())
        assertEquals("security/suppressions.yaml", suppression.path("properties").path("source").stringValue())
    }

    @Test
    fun `An expired acceptance is no suppression`() {
        val result = projectExport(
            row(
                acceptance = FindingAcceptance("Not reachable", LocalDate.of(2026, 1, 31), "security/suppressions.yaml"),
                acceptanceEffective = false,
                state = FindingState.OPEN,
            )
        ).firstResult()
        assertTrue(result.path("suppressions").isMissingNode)
    }

    @Test
    fun `Project export, a resolved finding is absent and the others have no baseline state`() {
        val json = sarif(
            projectExport(
                row(finding(id = 1)),
                row(finding(id = 2, externalId = "CVE-2026-0002"), state = FindingState.RESOLVED),
            )
        )
        val results = json.path("runs").path(0).path("results")
        assertTrue(results.path(0).path("baselineState").isMissingNode)
        assertEquals("absent", results.path(1).path("baselineState").stringValue())
    }

    @Test
    fun `Build export, new or unchanged`() {
        val json = sarif(
            buildExport(
                row(finding(id = 1), new = true, stamps = listOf("image-scan"), stateOnBranch = FindingState.OPEN),
                row(finding(id = 2, externalId = "CVE-2026-0002"), new = false, stamps = listOf("image-scan", "dependencies-scan")),
            )
        )
        val run = json.path("runs").path(0)
        val results = run.path("results")
        assertEquals("new", results.path(0).path("baselineState").stringValue())
        assertEquals("unchanged", results.path(1).path("baselineState").stringValue())
        assertEquals(
            listOf("image-scan", "dependencies-scan"),
            results.path(1).path("properties").path("yontrack").path("stamps").values().map { it.stringValue() },
        )
        assertEquals("yontrack/payments/main/1.2.0/trivy/", run.path("automationDetails").path("id").stringValue())
        val scope = run.path("properties").path("yontrack")
        assertEquals("main", scope.path("branch").stringValue())
        assertEquals("1.2.0", scope.path("build").stringValue())
    }

    @Test
    fun `The Yontrack data of a result`() {
        val yontrack = projectExport(row(rawSeverity = "HIGH")).firstResult().path("properties").path("yontrack")
        assertEquals("https://yontrack.example.com/extension/findings/finding/1", yontrack.path("findingUri").stringValue())
        assertEquals("OPEN", yontrack.path("state").stringValue())
        assertEquals("1.0.0", yontrack.path("installedVersion").stringValue())
        assertEquals("1.0.1", yontrack.path("fixedVersion").stringValue())
        assertEquals("HIGH", yontrack.path("rawSeverity").stringValue())
        assertEquals("DEPENDENCIES", yontrack.path("kind").stringValue())
        // No component, no array
        assertTrue(yontrack.path("components").isMissingNode)
    }

    @Test
    fun `The components of a result, never of the run`() {
        val sarif = sarif(projectExport(row(components = listOf("backend", "frontend"))))
        val yontrack = sarif.path("runs").path(0).path("results").path(0).path("properties").path("yontrack")
        assertEquals(listOf("backend", "frontend"), yontrack.path("components").values().map { it.stringValue() })
        assertTrue(sarif.path("runs").path(0).path("properties").path("yontrack").path("component").isMissingNode)
    }

    @Test
    fun `The scope of the run says what was exported and whether it was truncated`() {
        val scope = sarif(
            projectExport(row(), total = 12, filters = listOf(FindingsExportCriterion("Severity", "High")))
        ).path("runs").path(0).path("properties").path("yontrack")
        assertEquals("payments", scope.path("project").stringValue())
        assertNull(scope.get("build"))
        assertEquals("High", scope.path("filters").path("Severity").stringValue())
        assertEquals("2026-12-26T10:30:00Z", scope.path("generatedAt").stringValue())
        assertEquals("Alice Admin", scope.path("generatedBy").stringValue())
        assertEquals("6.1.0", scope.path("yontrackVersion").stringValue())
        assertTrue(scope.path("truncated").booleanValue())
        assertEquals(12, scope.path("total").intValue())
        assertEquals(5000, scope.path("maxRows").intValue())
    }

    @Test
    fun `No finding, one run without results, which still says what was exported`() {
        val runs = sarif(projectExport(filters = listOf(FindingsExportCriterion("Severity", "Critical")))).path("runs")
        assertEquals(1, runs.size())
        val run = runs.path(0)
        assertEquals("yontrack", run.path("tool").path("driver").path("name").stringValue())
        assertEquals(0, run.path("results").size())
        assertEquals("Critical", run.path("properties").path("yontrack").path("filters").path("Severity").stringValue())
        assertEquals(0, run.path("properties").path("yontrack").path("total").intValue())
        assertFalse(run.path("automationDetails").path("id").isMissingNode)
    }

    @Test
    fun `An acceptance holding on another branch only is no suppression of an open finding`() {
        val result = projectExport(
            row(
                acceptance = FindingAcceptance("Not reachable", null, "security/suppressions.yaml"),
                acceptanceEffective = true,
                state = FindingState.OPEN,
            )
        ).firstResult()
        assertTrue(result.path("suppressions").isMissingNode)
    }

    @Test
    fun `With a branch, the state on the branch decides`() {
        val results = sarif(
            projectExport(
                row(finding(id = 1), state = FindingState.RESOLVED, stateOnBranch = FindingState.OPEN),
                row(finding(id = 2, externalId = "CVE-2026-0002"), state = FindingState.OPEN, stateOnBranch = FindingState.RESOLVED),
            )
        ).path("runs").path(0).path("results")
        assertTrue(results.path(0).path("baselineState").isMissingNode)
        assertEquals("absent", results.path(1).path("baselineState").stringValue())
    }

    @Test
    fun `A location which is not a URI reference is percent-encoded, and kept as it is in the Yontrack data`() {
        val result = projectExport(row(finding(location = "src/My File.js"))).firstResult()
        assertEquals(
            "src/My%20File.js",
            result.path("locations").path(0).path("physicalLocation").path("artifactLocation").path("uri").stringValue(),
        )
        assertEquals("src/My File.js", result.path("properties").path("yontrack").path("location").stringValue())
        // A URI reference stays as it is, without any copy
        assertTrue(projectExport(row()).firstResult().path("properties").path("yontrack").path("location").isMissingNode)
    }

    @Test
    fun `A link with an authority URI does not take as a host is still a help URI`() {
        val rule = sarif(projectExport(row(finding(url = "https://advisories.my_company.example/CVE-1"))))
            .path("runs").path(0).path("tool").path("driver").path("rules").path(0)
        assertEquals("https://advisories.my_company.example/CVE-1", rule.path("helpUri").stringValue())
    }

    @Test
    fun `The export validates against the SARIF 2_1_0 schema`() {
        val schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_4)
            .getSchema(javaClass.getResourceAsStream("/sarif-schema/sarif-schema-2.1.0.json")!!)
        val text = writer.writeToString(
            buildExport(
                row(
                    finding(id = 1),
                    new = true,
                    stamps = listOf("image-scan"),
                    stateOnBranch = FindingState.ACCEPTED,
                    acceptance = FindingAcceptance("Not reachable", LocalDate.of(2027, 3, 31), "security/suppressions.yaml"),
                    components = listOf("frontend"),
                ),
                row(finding(id = 2, externalId = "CVE-2026-0002", location = "", severity = FindingSeverity.UNKNOWN), new = false),
                row(finding(id = 3, scanner = "semgrep", externalId = "xss", location = "src/App.java", url = null), new = false),
                row(finding(id = 4, scanner = "semgrep", externalId = "xss", location = "src/My File.js", url = null), new = false),
            )
        )
        assertEquals(emptyList(), schema.validate(text, com.networknt.schema.InputFormat.JSON).map { it.toString() })
    }

    @Test
    fun `Round trip through the SARIF parser of Yontrack`() {
        val text = writer.writeToString(
            projectExport(
                row(finding(id = 1, severity = FindingSeverity.CRITICAL)),
                row(finding(id = 2, externalId = "CVE-2026-0002", location = "src/pom.xml", severity = FindingSeverity.MEDIUM, url = null)),
                row(
                    finding(id = 3, externalId = "CVE-2026-0003", severity = FindingSeverity.LOW),
                    acceptance = FindingAcceptance("Not reachable", null, "security/suppressions.yaml"),
                ),
                row(finding(id = 4, externalId = "CVE-2026-0004"), state = FindingState.RESOLVED),
                row(finding(id = 5, externalId = "CVE-2026-0005", location = "", severity = FindingSeverity.UNKNOWN)),
            )
        )
        val parsed = SarifFindingsReportParser().parse(text.parseAsJson(), scanner = null, kind = FindingKind.DEPENDENCIES)
        assertEquals("trivy", parsed.scanner)
        assertEquals(
            listOf(
                Triple("CVE-2026-0001", "pkg:maven/org.example/lib", FindingSeverity.CRITICAL),
                Triple("CVE-2026-0002", "src/pom.xml", FindingSeverity.MEDIUM),
                Triple("CVE-2026-0003", "pkg:maven/org.example/lib", FindingSeverity.LOW),
                Triple("CVE-2026-0005", "", FindingSeverity.UNKNOWN),
            ),
            parsed.findings.map { Triple(it.externalId, it.location, it.severity) },
        )
        val accepted: FindingsReportEntry = parsed.findings[2]
        assertEquals("Not reachable", accepted.acceptance?.statement)
        assertEquals(listOf<FindingsReportAcceptance?>(null, null, null), listOf(0, 1, 3).map { parsed.findings[it].acceptance })
        assertEquals("Remote code execution in lib", parsed.findings[0].title)
    }
}
