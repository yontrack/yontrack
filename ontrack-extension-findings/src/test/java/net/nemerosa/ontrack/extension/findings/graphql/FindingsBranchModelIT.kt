package net.nemerosa.ontrack.extension.findings.graphql

import net.nemerosa.ontrack.extension.api.support.TestBranchModelMatcherProvider
import net.nemerosa.ontrack.extension.findings.ingestion.FindingsIngestionRequest
import net.nemerosa.ontrack.extension.findings.ingestion.FindingsIngestionService
import net.nemerosa.ontrack.extension.findings.repository.FindingRepository
import net.nemerosa.ontrack.extension.findings.validation.FindingsValidationDataType
import net.nemerosa.ontrack.extension.general.validation.CHML
import net.nemerosa.ontrack.extension.general.validation.CHMLLevel
import net.nemerosa.ontrack.extension.general.validation.CHMLValidationDataTypeConfig
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Project
import net.nemerosa.ontrack.model.structure.ValidationStamp
import net.nemerosa.ontrack.model.structure.config
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.JsonNode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Only the branches matched by the branch model of a project count for the state of its findings.
 * A finding exposed only outside of it has no state in the project, as a finding exposed only on
 * disabled branches: nothing was fixed, so it does not read as resolved. The views asking about
 * one of its branches by its name still read it.
 */
class FindingsBranchModelIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var findingsIngestionService: FindingsIngestionService

    @Autowired
    private lateinit var findingsValidationDataType: FindingsValidationDataType

    @Autowired
    private lateinit var findingRepository: FindingRepository

    @Autowired
    private lateinit var testBranchModelMatcherProvider: TestBranchModelMatcherProvider

    @Test
    fun `A finding exposed only outside the branch model is not listed, whatever the state asked for`() {
        asAdmin {
            project {
                withBranchModel()
                val main = branch("main")
                val feature = branch("feature-x")
                main.scan(main.findingsStamp(), entry("CVE-1"))
                feature.scan(feature.findingsStamp(), entry("CVE-1"), entry("CVE-2"))

                assertEquals(listOf("CVE-1"), findingIds(this))
                assertEquals(listOf("CVE-1"), findingIds(this, "{state: OPEN}"))
                assertEquals(emptyList(), findingIds(this, "{state: ACCEPTED}"))
                assertEquals(emptyList(), findingIds(this, "{state: RESOLVED}"))
            }
        }
    }

    @Test
    fun `A finding exposed only outside the branch model is listed on its branch`() {
        asAdmin {
            project {
                withBranchModel()
                val feature = branch("feature-x")
                feature.scan(feature.findingsStamp(), entry("CVE-1"))

                assertEquals(listOf("CVE-1"), findingIds(this, """{branch: "feature-x"}"""))
                assertEquals(listOf("CVE-1"), findingIds(this, """{branch: "feature-x", state: OPEN}"""))
                val summary = run(
                    """{ branches(id: ${feature.id}) { findingsSummary { openCount } } }"""
                ).path("branches").single().path("findingsSummary")
                assertEquals(1, summary.path("openCount").asInt())
            }
        }
    }

    @Test
    fun `The summary of a project counts only the findings exposed on its branch model, and marks the branches outside of it`() {
        asAdmin {
            project {
                withBranchModel()
                val main = branch("main")
                val feature = branch("feature-x")
                main.scan(main.findingsStamp(), entry("CVE-1"))
                feature.scan(
                    feature.findingsStamp(),
                    entry("CVE-1"),
                    entry("CVE-2", severity = "CRITICAL"),
                    entry("CVE-3", severity = "CRITICAL"),
                )

                val summary = summary(this)
                assertEquals(1, summary.path("openCount").asInt())
                assertEquals(0, summary.severityCount("CRITICAL"))
                assertEquals(0, summary.path("acceptedCount").asInt())
                assertEquals(0, summary.path("resolvedCount").asInt())
                assertEquals(
                    listOf(Triple("feature-x", 3, false), Triple("main", 1, true)),
                    summary.path("branches").toList().map {
                        Triple(
                            it.path("branch").path("name").asText(),
                            it.path("openCount").asInt(),
                            it.path("counting").asBoolean(),
                        )
                    }
                )
            }
        }
    }

    @Test
    fun `The summary of a project whose findings are all outside the branch model lists them on their branches only`() {
        asAdmin {
            project {
                withBranchModel()
                val feature = branch("feature-x")
                feature.scan(feature.findingsStamp(), entry("CVE-1", severity = "CRITICAL"))

                val summary = summary(this)
                assertEquals(0, summary.path("openCount").asInt())
                assertEquals(0, summary.path("resolvedCount").asInt())
                assertEquals(listOf("trivy"), summary.path("scanners").toList().map { it.asText() })
                val branch = summary.path("branches").single()
                assertEquals("feature-x", branch.path("branch").path("name").asText())
                assertEquals(false, branch.path("counting").asBoolean())
                assertEquals(1, branch.severityCount("CRITICAL"))
            }
        }
    }

    @Test
    fun `A finding fixed outside the branch model does not read as resolved`() {
        asAdmin {
            project {
                withBranchModel()
                val feature = branch("feature-x")
                val vs = feature.findingsStamp()
                feature.scan(vs, entry("CVE-1"))
                feature.scan(vs)

                assertEquals(emptyList(), findingIds(this, "{state: RESOLVED}"))
                assertEquals(0, summary(this).path("resolvedCount").asInt())
                val finding = finding(this, "CVE-1")
                assertTrue(finding.path("state").isNull, "No state")
                assertTrue(finding.path("resolvedAt").isNull, "Not resolved")
            }
        }
    }

    @Test
    fun `A finding also exposed on the branch model takes its state from there`() {
        asAdmin {
            project {
                withBranchModel()
                val main = branch("main")
                val feature = branch("feature-x")
                val vsMain = main.findingsStamp()
                main.scan(vsMain, entry("CVE-1"))
                main.scan(vsMain)
                feature.scan(feature.findingsStamp(), entry("CVE-1"))

                assertEquals(listOf("CVE-1"), findingIds(this, "{state: RESOLVED}"))
                val summary = summary(this)
                assertEquals(0, summary.path("openCount").asInt())
                assertEquals(1, summary.path("resolvedCount").asInt())
                assertEquals("RESOLVED", finding(this, "CVE-1").path("state").asText())
            }
        }
    }

    @Test
    fun `The page of a finding exposed only outside the branch model opens, with no state and its branches`() {
        asAdmin {
            project {
                withBranchModel()
                val feature = branch("feature-x")
                feature.scan(feature.findingsStamp(), entry("CVE-1"))

                val finding = finding(this, "CVE-1")
                assertEquals("CVE-1", finding.path("externalId").asText())
                assertTrue(finding.path("state").isNull, "No state")
                assertEquals(
                    listOf("feature-x" to false),
                    finding.path("exposures").toList()
                        .map { it.path("branch").path("name").asText() to it.path("counts").asBoolean() }
                )
            }
        }
    }

    @Test
    fun `The findings of an external ID leave out the ones exposed only outside the branch model`() {
        val externalId = uid("CVE-")
        asAdmin {
            val outside = project {
                withBranchModel()
                val feature = branch("feature-x")
                feature.scan(feature.findingsStamp(), entry(externalId))
            }
            val exposed = project {
                withBranchModel()
                val main = branch("main")
                main.scan(main.findingsStamp(), entry(externalId))
            }
            val projects = run("""{ findings(externalId: "$externalId") { project { name } } }""")
                .path("findings").toList().map { it.path("project").path("name").asText() }
            assertEquals(listOf(exposed.name), projects)
            assertTrue(outside.name !in projects)
        }
    }

    @Test
    fun `Without a branch model, every branch counts`() {
        asAdmin {
            project {
                val feature = branch("feature-x")
                feature.scan(feature.findingsStamp(), entry("CVE-1"))

                assertEquals(listOf("CVE-1"), findingIds(this, "{state: OPEN}"))
                val summary = summary(this)
                assertEquals(1, summary.path("openCount").asInt())
                assertEquals(true, summary.path("branches").single().path("counting").asBoolean())
            }
        }
    }

    private fun Project.withBranchModel() {
        testBranchModelMatcherProvider.branchPattern = "main|release-.*"
        testBranchModelMatcherProvider.projects += name
    }

    private fun JsonNode.severityCount(severity: String): Int =
        path("open").toList().firstOrNull { it.path("severity").asText() == severity }
            ?.path("count")?.asInt()
            ?: 0

    private fun findingIds(project: Project, filter: String? = null): List<String> {
        val filterArg = filter?.let { "filter: $it," } ?: ""
        return run(
            """{ project(id: ${project.id}) { findings($filterArg size: 20) { pageItems { externalId } } } }"""
        ).path("project").path("findings").path("pageItems").toList().map { it.path("externalId").asText() }
    }

    /**
     * What the page of a finding reads, from its ID: it may not be in any list.
     */
    private fun finding(project: Project, externalId: String): JsonNode {
        val id = findingRepository.findFindingsByProject(project.id()).single { it.externalId == externalId }.id
        return run(
            """
                {
                    finding(id: $id) {
                        externalId
                        state
                        resolvedAt
                        exposures { branch { name } counts }
                    }
                }
            """
        ).path("finding")
    }

    private fun summary(project: Project): JsonNode =
        run(
            """
                {
                    project(id: ${project.id}) {
                        findingsSummary {
                            open { severity count }
                            openCount
                            acceptedCount
                            resolvedCount
                            scanners
                            branches { branch { name } open { severity count } openCount counting }
                        }
                    }
                }
            """
        ).path("project").path("findingsSummary")

    private fun Branch.findingsStamp(): ValidationStamp =
        validationStamp(
            validationDataTypeConfig = findingsValidationDataType.config(
                CHMLValidationDataTypeConfig(
                    warningLevel = CHMLLevel(CHML.HIGH, 1),
                    failedLevel = CHMLLevel(CHML.CRITICAL, 1),
                )
            )
        )

    private fun Branch.scan(vs: ValidationStamp, vararg entries: String) {
        findingsIngestionService.ingest(
            build = build(),
            request = FindingsIngestionRequest(
                validation = vs.name,
                format = "findings",
                report = """{"scanner": "trivy", "kind": "IMAGE", "findings": [${entries.joinToString(",")}]}"""
                    .parseAsJson(),
            )
        )
    }

    private fun entry(externalId: String, severity: String = "HIGH"): String =
        """{"externalId": "$externalId", "location": "pkg:maven/org.x/y", "severity": "$severity", "title": "Title of $externalId"}"""
}
