package net.nemerosa.ontrack.kdsl.acceptance.tests.findings

import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.kdsl.acceptance.tests.AbstractACCDSLTestSupport
import net.nemerosa.ontrack.kdsl.acceptance.tests.support.uid
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.FindingExposureState
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.FindingState
import net.nemerosa.ontrack.kdsl.spec.Build
import net.nemerosa.ontrack.kdsl.spec.ValidationRun
import net.nemerosa.ontrack.kdsl.spec.extension.findings.FindingsReportFormat
import net.nemerosa.ontrack.kdsl.spec.extension.findings.createFindingsValidationStamp
import net.nemerosa.ontrack.kdsl.spec.extension.findings.findingComponents
import net.nemerosa.ontrack.kdsl.spec.extension.findings.findings
import net.nemerosa.ontrack.kdsl.spec.extension.findings.findingsSummary
import net.nemerosa.ontrack.kdsl.spec.extension.findings.validateWithFindings
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Component of a scan (#2302), read through the KDSL: scans tagged `frontend` and `backend` on
 * separate stamps, sharing a CVE, beside an untagged scan; the filters of a project and of a build
 * by component and by "no component"; and a stamp starting to tag its scans keeping its findings.
 */
class ACCDSLFindingsComponents : AbstractACCDSLTestSupport() {

    @Test
    fun `Findings are filtered by the component of their scans`() {
        project {
            branch {
                val frontend = createFindingsValidationStamp(name = "frontend-scan")
                val backend = createFindingsValidationStamp(name = "backend-scan")
                val plain = createFindingsValidationStamp(name = "plain-scan")
                val sharedLocation = uid("pkg:npm/shared@")
                // The same location in both scans of the untagged stamp, so that they observe one finding
                val plainLocation = uid("pkg:npm/plain@")

                lateinit var frontendRun: ValidationRun
                lateinit var plainRun: ValidationRun
                val first = build {
                    // The component given as an argument
                    frontendRun = scan(
                        frontend.name,
                        component = "frontend",
                        entries = arrayOf(
                            entry("CVE-SHARED", "HIGH", location = sharedLocation),
                            entry("CVE-FRONT", "MEDIUM"),
                        ),
                    )
                    // The component given by the neutral report
                    scan(
                        backend.name,
                        reportComponent = "backend",
                        entries = arrayOf(
                            entry("CVE-SHARED", "HIGH", location = sharedLocation),
                            entry("CVE-BACK", "LOW"),
                        ),
                    )
                    // Untagged
                    plainRun = scan(plain.name, entries = arrayOf(entry("CVE-PLAIN", "HIGH", location = plainLocation)))
                    this
                }

                // The components of the project
                assertEquals(listOf("backend", "frontend"), project.findingComponents)

                // One finding for the CVE shared by the two components
                val all = project.findings(size = 10)
                assertEquals(4, all.totalSize)
                val shared = all.items.single { it.externalId == "CVE-SHARED" }
                assertEquals(listOf("backend", "frontend"), shared.components)
                assertEquals(listOf("frontend"), all.items.single { it.externalId == "CVE-FRONT" }.components)
                assertEquals(emptyList<String>(), all.items.single { it.externalId == "CVE-PLAIN" }.components)

                // The observations carry the component of their scan
                assertEquals(listOf("frontend"), frontendRun.findings.map { it.component }.distinct())
                assertEquals(listOf<String?>(null), plainRun.findings.map { it.component })

                // Filtering the project
                assertEquals(
                    setOf("CVE-SHARED", "CVE-FRONT"),
                    project.findings(component = "frontend").items.map { it.externalId }.toSet()
                )
                assertEquals(
                    setOf("CVE-SHARED", "CVE-BACK"),
                    project.findings(component = "backend").items.map { it.externalId }.toSet()
                )
                assertEquals(
                    listOf("CVE-PLAIN"),
                    project.findings(noComponent = true).items.map { it.externalId }
                )
                assertEquals(0, project.findings(component = "unknown").totalSize)

                // Filtering the build
                val buildAll = first.findings(size = 10)
                assertEquals(4, buildAll.totalSize)
                assertEquals(
                    listOf("backend", "frontend"),
                    buildAll.items.single { it.finding.externalId == "CVE-SHARED" }.components
                )
                assertEquals(
                    setOf("CVE-SHARED", "CVE-BACK"),
                    first.findings(component = "backend").items.map { it.finding.externalId }.toSet()
                )
                assertEquals(
                    listOf("CVE-PLAIN"),
                    first.findings(noComponent = true).items.map { it.finding.externalId }
                )

                // The untagged stamp starts tagging its scans
                val second = build {
                    scan(plain.name, component = "api", entries = arrayOf(entry("CVE-PLAIN", "HIGH", location = plainLocation)))
                    this
                }
                // Same finding, still open, not new
                val after = project.findings(size = 10)
                assertEquals(4, after.totalSize)
                val plainAfter = after.items.single { it.externalId == "CVE-PLAIN" }
                assertEquals(all.items.single { it.externalId == "CVE-PLAIN" }.id, plainAfter.id)
                assertEquals(FindingState.OPEN, plainAfter.state)
                assertEquals(FindingExposureState.EXPOSED, plainAfter.exposureOn(name)?.state)
                assertEquals(listOf("api"), plainAfter.components)
                assertEquals(0, assertNotNull(second.findingsSummary).newCount)
                assertEquals(listOf("api", "backend", "frontend"), project.findingComponents)

                // Observed once by a tagged scan, the finding is not "without component" any more
                // in the project...
                assertEquals(0, project.findings(noComponent = true).totalSize)
                assertEquals(
                    listOf("CVE-PLAIN"),
                    project.findings(component = "api").items.map { it.externalId }
                )
                // ... but a build reads its own scans only
                assertEquals(
                    listOf("CVE-PLAIN"),
                    first.findings(noComponent = true).items.map { it.finding.externalId }
                )
                assertEquals(
                    listOf("CVE-PLAIN"),
                    second.findings(component = "api").items.map { it.finding.externalId }
                )
            }
        }
    }

    @Test
    fun `A project without any tagged scan has no finding component`() {
        project {
            branch {
                val vs = createFindingsValidationStamp(name = uid("vs-"))
                build {
                    scan(vs.name, entries = arrayOf(entry("CVE-ONE", "HIGH")))
                }
                assertTrue(project.findingComponents.isEmpty())
                assertEquals(1, project.findings(noComponent = true).totalSize)
            }
        }
    }

    private fun Build.scan(
        validation: String,
        component: String? = null,
        reportComponent: String? = null,
        entries: Array<Map<String, Any?>>,
    ): ValidationRun =
        validateWithFindings(
            validation = validation,
            format = FindingsReportFormat.FINDINGS,
            report = neutralReport(reportComponent, *entries),
            component = component,
        )

    private fun neutralReport(component: String?, vararg entries: Map<String, Any?>): JsonNode =
        listOfNotNull(
            "scanner" to "trivy",
            "kind" to "DEPENDENCIES",
            component?.let { "component" to it },
            "findings" to entries.toList(),
        ).toMap().asJson()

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
