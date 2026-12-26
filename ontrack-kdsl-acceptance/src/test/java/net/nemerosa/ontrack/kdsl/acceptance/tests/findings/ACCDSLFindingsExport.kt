package net.nemerosa.ontrack.kdsl.acceptance.tests.findings

import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.kdsl.acceptance.tests.AbstractACCDSLTestSupport
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.FindingSeverity
import net.nemerosa.ontrack.kdsl.spec.Build
import net.nemerosa.ontrack.kdsl.spec.extension.findings.FindingsExportFormat
import net.nemerosa.ontrack.kdsl.spec.extension.findings.FindingsReportFormat
import net.nemerosa.ontrack.kdsl.spec.extension.findings.createFindingsValidationStamp
import net.nemerosa.ontrack.kdsl.spec.extension.findings.findingsExport
import net.nemerosa.ontrack.kdsl.spec.extension.findings.validateWithFindings
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Export of the findings of a project and of a build (#2300), downloaded through the KDSL in the
 * three formats.
 */
class ACCDSLFindingsExport : AbstractACCDSLTestSupport() {

    @Test
    fun `Exports of the findings of a project and of a build, filtered, in the three formats`() {
        project {
            branch {
                val image = createFindingsValidationStamp(name = "image-scan")
                val deps = createFindingsValidationStamp(name = "deps-scan")
                build {
                    scan(image.name, entry("CVE-OLD", "LOW"))
                }
                val second = build {
                    scan(image.name, entry("CVE-OLD", "LOW"), entry("CVE-NEW", "CRITICAL"))
                    scan(deps.name, entry("CVE-DEPS", "HIGH"))
                    this
                }

                // Project, SARIF, filtered on the severity
                val projectSarif = project.findingsExport(FindingsExportFormat.SARIF, severity = FindingSeverity.CRITICAL)
                    .toString(Charsets.UTF_8).parseAsJson()
                assertEquals("2.1.0", projectSarif.path("version").stringValue())
                val run = projectSarif.path("runs").values().single()
                assertEquals("trivy", run.path("tool").path("driver").path("name").stringValue())
                assertEquals(listOf("CVE-NEW"), run.path("results").values().map { it.path("ruleId").stringValue() })

                // Project, CSV, every finding
                val csv = project.findingsExport(FindingsExportFormat.CSV).toString(Charsets.UTF_8).lines()
                assertTrue(csv.first().startsWith("project,scanner,externalId"), csv.first())
                assertEquals(3, csv.drop(1).count { it.isNotBlank() })

                // Build, SARIF, new findings only
                val buildSarif = second.findingsExport(FindingsExportFormat.SARIF, newOnly = true)
                    .toString(Charsets.UTF_8).parseAsJson()
                val results = buildSarif.path("runs").values().flatMap { it.path("results").values() }
                assertEquals(setOf("CVE-NEW", "CVE-DEPS"), results.map { it.path("ruleId").stringValue() }.toSet())
                assertTrue(results.all { it.path("baselineState").stringValue() == "new" })

                // Build, HTML, every finding
                val html = second.findingsExport(FindingsExportFormat.HTML).toString(Charsets.UTF_8)
                assertTrue(html.startsWith("<!DOCTYPE html>"))
                assertTrue(html.contains("Security findings — build ${second.name} of branch ${second.branch.name}"))
                listOf("CVE-OLD", "CVE-NEW", "CVE-DEPS").forEach { assertTrue(html.contains(it), it) }
                assertFalse(html.contains("<script"))
            }
        }
    }

    private fun Build.scan(validation: String, vararg entries: Map<String, Any?>) {
        validateWithFindings(
            validation = validation,
            format = FindingsReportFormat.FINDINGS,
            report = neutralReport(*entries),
        )
    }

    private fun neutralReport(vararg entries: Map<String, Any?>): JsonNode =
        mapOf(
            "scanner" to "trivy",
            "kind" to "DEPENDENCIES",
            "findings" to entries.toList(),
        ).asJson()

    private fun entry(
        externalId: String,
        severity: String,
        location: String = "pkg:maven/org.example/${externalId.lowercase()}",
    ): Map<String, Any?> = mapOf(
        "externalId" to externalId,
        "location" to location,
        "severity" to severity,
        "title" to externalId,
    )
}
