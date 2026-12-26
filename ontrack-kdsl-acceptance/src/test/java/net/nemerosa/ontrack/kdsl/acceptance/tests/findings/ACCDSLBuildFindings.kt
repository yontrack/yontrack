package net.nemerosa.ontrack.kdsl.acceptance.tests.findings

import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.kdsl.acceptance.tests.AbstractACCDSLTestSupport
import net.nemerosa.ontrack.kdsl.acceptance.tests.support.uid
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.FindingSeverity
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.FindingState
import net.nemerosa.ontrack.kdsl.spec.Build
import net.nemerosa.ontrack.kdsl.spec.extension.findings.FindingsReportFormat
import net.nemerosa.ontrack.kdsl.spec.extension.findings.createFindingsValidationStamp
import net.nemerosa.ontrack.kdsl.spec.extension.findings.findings
import net.nemerosa.ontrack.kdsl.spec.extension.findings.findingsSummary
import net.nemerosa.ontrack.kdsl.spec.extension.findings.validateWithFindings
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Consolidated findings of a build, read through the KDSL: two scans sharing a finding on two
 * builds, the summary, the consolidated rows and the new findings.
 */
class ACCDSLBuildFindings : AbstractACCDSLTestSupport() {

    @Test
    fun `Two scans with an overlapping finding on two builds are consolidated per build`() {
        project {
            branch {
                val image = createFindingsValidationStamp(name = "image-scan")
                val deps = createFindingsValidationStamp(name = "deps-scan")
                val first = build {
                    scan(image.name, entry("CVE-SHARED", "HIGH", location = "pkg:maven/org.x/y"))
                    scan(deps.name, entry("CVE-SHARED", "HIGH", location = "pkg:maven/org.x/y"))
                    this
                }
                val second = build {
                    scan(
                        image.name,
                        entry("CVE-SHARED", "MEDIUM", location = "pkg:maven/org.x/y"),
                        entry("CVE-NEW-IMAGE", "LOW"),
                    )
                    scan(
                        deps.name,
                        entry("CVE-SHARED", "CRITICAL", location = "pkg:maven/org.x/y"),
                        entry("CVE-NEW-DEPS", "HIGH"),
                    )
                    this
                }

                // First build: all new, no previous build
                val firstSummary = assertNotNull(first.findingsSummary)
                assertEquals(1, firstSummary.count)
                assertEquals(1, firstSummary.newCount)
                assertNull(firstSummary.previousBuild)
                assertEquals(false, firstSummary.hasPreviousScans)
                assertEquals(listOf("deps-scan", "image-scan"), firstSummary.scans)

                // Second build
                val summary = assertNotNull(second.findingsSummary)
                assertEquals(3, summary.count)
                assertEquals(2, summary.newCount)
                assertEquals(first.name, summary.previousBuild)
                assertEquals(true, summary.hasPreviousScans)
                assertEquals(1, summary.bySeverity[FindingSeverity.CRITICAL])
                assertEquals(1, summary.bySeverity[FindingSeverity.HIGH])
                assertEquals(1, summary.bySeverity[FindingSeverity.LOW])

                val page = second.findings()
                assertEquals(3, page.totalSize)
                assertEquals(
                    listOf("CVE-SHARED", "CVE-NEW-DEPS", "CVE-NEW-IMAGE"),
                    page.items.map { it.finding.externalId }
                )
                val shared = page.items.first()
                assertEquals(FindingSeverity.CRITICAL, shared.severity)
                assertEquals(listOf("deps-scan", "image-scan"), shared.validationStamps)
                assertEquals(false, shared.new)
                assertEquals(FindingState.OPEN, shared.stateOnBranch)

                assertEquals(
                    listOf("CVE-NEW-DEPS", "CVE-NEW-IMAGE"),
                    second.findings(newOnly = true).items.map { it.finding.externalId }
                )
                assertEquals(
                    listOf("CVE-SHARED", "CVE-NEW-IMAGE"),
                    second.findings(validationStamp = "image-scan").items.map { it.finding.externalId }
                )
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
        location: String = uid("pkg:"),
    ): Map<String, Any?> = mapOf(
        "externalId" to externalId,
        "location" to location,
        "severity" to severity,
        "title" to externalId,
    )
}
