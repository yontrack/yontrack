package net.nemerosa.ontrack.extension.findings.export

import com.opencsv.CSVReader
import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.findings.ingestion.FindingsIngestionRequest
import net.nemerosa.ontrack.extension.findings.ingestion.FindingsIngestionService
import net.nemerosa.ontrack.extension.findings.model.FindingKind
import net.nemerosa.ontrack.extension.findings.model.FindingSeverity
import net.nemerosa.ontrack.extension.findings.model.FindingState
import net.nemerosa.ontrack.extension.findings.query.BuildFindingFilter
import net.nemerosa.ontrack.extension.findings.query.FindingFilter
import net.nemerosa.ontrack.extension.findings.query.FindingQueryService
import net.nemerosa.ontrack.extension.findings.query.FindingSort
import net.nemerosa.ontrack.extension.findings.report.SarifFindingsReportParser
import net.nemerosa.ontrack.extension.findings.ui.FindingsExportController
import net.nemerosa.ontrack.extension.findings.validation.FindingsValidationDataType
import net.nemerosa.ontrack.extension.general.validation.CHML
import net.nemerosa.ontrack.extension.general.validation.CHMLLevel
import net.nemerosa.ontrack.extension.general.validation.CHMLValidationDataTypeConfig
import net.nemerosa.ontrack.it.AbstractDSLTestSupport
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.ValidationStamp
import net.nemerosa.ontrack.model.structure.config
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders
import org.springframework.security.access.AccessDeniedException
import java.io.StringReader
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Export of the findings of a project and of a build: the same findings, in the same order, as the
 * pages list them, capped, for the users who can see them.
 */
class FindingsExportIT : AbstractDSLTestSupport() {

    @Autowired
    private lateinit var findingsExportService: FindingsExportService

    @Autowired
    private lateinit var findingsExportController: FindingsExportController

    @Autowired
    private lateinit var findingQueryService: FindingQueryService

    @Autowired
    private lateinit var findingsIngestionService: FindingsIngestionService

    @Autowired
    private lateinit var findingsValidationDataType: FindingsValidationDataType

    @Autowired
    private lateinit var findingsConfigProperties: FindingsConfigProperties

    private val today: LocalDate get() = Time.now.toLocalDate()

    @Test
    fun `Project export - the findings of the page, in its order, with their state and exposure`() {
        asAdmin {
            project {
                val main = branch("main")
                val release = branch("release-1.0")
                val vsMain = main.findingsStamp()
                val vsRelease = release.findingsStamp()
                main.scan(
                    vsMain,
                    entry("CVE-LOW", severity = "LOW"),
                    entry("CVE-CRIT", severity = "CRITICAL", installedVersion = "1.0", fixedVersion = "1.1"),
                    entry("CVE-ACC", severity = "HIGH", acceptedUntil = today.plusDays(10)),
                )
                release.scan(vsRelease, entry("CVE-CRIT", severity = "CRITICAL", installedVersion = "1.0", fixedVersion = "1.1"))

                val filter = FindingFilter()
                val export = findingsExportService.exportProject(this, filter, FindingSort.DEFAULT)
                assertEquals(
                    findingQueryService.getProjectFindings(this, filter, 0, 100).pageItems.map { it.externalId },
                    export.rows.map { it.finding.externalId },
                )
                assertEquals(listOf("CVE-CRIT", "CVE-ACC", "CVE-LOW"), export.rows.map { it.finding.externalId })
                assertEquals(FindingsExportScope.OfProject(name), export.scope)
                assertEquals(3, export.total)
                assertFalse(export.truncated)

                val crit = export.rows[0]
                assertEquals(FindingState.OPEN, crit.state)
                assertEquals(listOf("main", "release-1.0"), crit.exposedOn.sorted())
                assertEquals("1.0", crit.installedVersion)
                assertEquals("1.1", crit.fixedVersion)
                assertTrue(crit.findingUri.endsWith("/extension/findings/finding/${crit.finding.id}"), crit.findingUri)

                val accepted = export.rows[1]
                assertEquals(FindingState.ACCEPTED, accepted.state)
                assertEquals("Not reachable", accepted.acceptance?.statement)
                assertEquals(today.plusDays(10), accepted.acceptance?.expiresAt)
                assertTrue(accepted.acceptanceEffective)

                assertEquals(
                    mapOf(
                        FindingSeverity.CRITICAL to mapOf<FindingState?, Int>(FindingState.OPEN to 1),
                        FindingSeverity.HIGH to mapOf<FindingState?, Int>(FindingState.ACCEPTED to 1),
                        FindingSeverity.LOW to mapOf<FindingState?, Int>(FindingState.OPEN to 1),
                    ),
                    export.counts,
                )
            }
        }
    }

    @Test
    fun `Project export - the filter and the sort of the page`() {
        asAdmin {
            project {
                val main = branch("main")
                val vs = main.findingsStamp()
                main.scan(vs, entry("CVE-1", severity = "HIGH"), entry("CVE-2", severity = "LOW"), entry("CVE-3", severity = "HIGH"))

                val filter = FindingFilter(severity = FindingSeverity.HIGH, branch = "main")
                val export = findingsExportService.exportProject(this, filter, FindingSort.EXPOSED_FOR)
                assertEquals(
                    findingQueryService.getProjectFindings(this, filter, 0, 100, FindingSort.EXPOSED_FOR).pageItems.map { it.externalId },
                    export.rows.map { it.finding.externalId },
                )
                assertEquals(setOf("CVE-1", "CVE-3"), export.rows.map { it.finding.externalId }.toSet())
                assertEquals(
                    listOf(
                        FindingsExportCriterion("Severity", "High"),
                        FindingsExportCriterion("Branch", "main"),
                        FindingsExportCriterion("Sorted by", "Exposed for"),
                    ),
                    export.filters,
                )
                assertTrue(
                    export.pageUri.endsWith("/extension/findings/project/${id()}?severity=HIGH&branch=main&sort=EXPOSED_FOR"),
                    export.pageUri,
                )
                assertTrue(export.rows.all { it.exposedForSeconds != null })
            }
        }
    }

    @Test
    fun `Project export on a branch - the states of the branch, and no suppression of a finding open elsewhere`() {
        asAdmin {
            project {
                val main = branch("main")
                val release = branch("release-1.0")
                val vsMain = main.findingsStamp()
                val vsRelease = release.findingsStamp()
                main.scan(vsMain, entry("CVE-1", severity = "HIGH"))
                // Most recent observation: accepted, on the release branch only
                release.scan(vsRelease, entry("CVE-1", severity = "HIGH", acceptedUntil = today.plusDays(10)))

                // In the project, the finding is open: no suppression
                val all = findingsExportService.exportProject(this, FindingFilter(), FindingSort.DEFAULT)
                val row = all.rows.single()
                assertEquals(FindingState.OPEN, row.state)
                assertNull(row.stateOnBranch)
                assertNull(all.statesOnBranch)
                assertTrue(row.acceptanceEffective)
                val text = findingsExportController.exportProject(
                    projectId = id(), format = "sarif",
                    severity = null, state = null, branch = null, scanner = null, kind = null, sort = null,
                ).body!!.toString(Charsets.UTF_8)
                assertTrue(text.parseAsJson().path("runs").path(0).path("results").path(0).path("suppressions").isMissingNode)

                // On the release branch, it is accepted: counted so, and suppressed
                val onRelease = findingsExportService.exportProject(
                    this, FindingFilter(branch = "release-1.0", state = FindingState.ACCEPTED), FindingSort.DEFAULT
                )
                assertEquals("release-1.0", onRelease.statesOnBranch)
                assertEquals(FindingState.ACCEPTED, onRelease.rows.single().stateOnBranch)
                assertEquals(
                    mapOf(FindingSeverity.HIGH to mapOf<FindingState?, Int>(FindingState.ACCEPTED to 1)),
                    onRelease.counts,
                )
                val releaseText = findingsExportController.exportProject(
                    projectId = id(), format = "sarif",
                    severity = null, state = FindingState.ACCEPTED, branch = "release-1.0", scanner = null, kind = null, sort = null,
                ).body!!.toString(Charsets.UTF_8)
                assertEquals(
                    "accepted",
                    releaseText.parseAsJson().path("runs").path(0).path("results").path(0).path("suppressions").path(0).path("status").stringValue(),
                )
            }
        }
    }

    @Test
    fun `The cap of an export - the rows are cut, the counts are not`() {
        withMaxRows(2) {
            asAdmin {
                project {
                    val main = branch("main")
                    val vs = main.findingsStamp()
                    main.scan(vs, entry("CVE-1", severity = "CRITICAL"), entry("CVE-2", severity = "HIGH"), entry("CVE-3", severity = "LOW"))

                    val export = findingsExportService.exportProject(this, FindingFilter(), FindingSort.DEFAULT)
                    assertEquals(listOf("CVE-1", "CVE-2"), export.rows.map { it.finding.externalId })
                    assertEquals(3, export.total)
                    assertEquals(2, export.maxRows)
                    assertTrue(export.truncated)
                    assertEquals(3, export.counts.values.sumOf { it.values.sum() })

                    val response = findingsExportController.exportProject(
                        projectId = id(), format = "sarif",
                        severity = null, state = null, branch = null, scanner = null, kind = null, sort = null,
                    )
                    assertEquals("true", response.headers.getFirst(FindingsExportController.HEADER_TRUNCATED))
                    val sarif = response.body!!.toString(Charsets.UTF_8).parseAsJson()
                    assertTrue(sarif.path("runs").path(0).path("properties").path("yontrack").path("truncated").booleanValue())
                    assertEquals(2, sarif.path("runs").path(0).path("results").size())
                }
            }
        }
    }

    @Test
    fun `Build export - the consolidated findings of the build, in the order of its page`() {
        asAdmin {
            project {
                branch("main") {
                    val image = findingsStamp("image-scan")
                    val deps = findingsStamp("deps-scan")
                    build("1.0") {
                        scan(image, entry("CVE-OLD"))
                    }
                    build("1.1") {
                        scan(image, entry("CVE-OLD"), entry("CVE-SHARED", severity = "MEDIUM"))
                        scan(deps, entry("CVE-SHARED", severity = "CRITICAL", installedVersion = "2.0"), entry("CVE-DEPS", severity = "LOW"))

                        val export = findingsExportService.exportBuild(this, BuildFindingFilter())
                        assertEquals(
                            findingQueryService.getBuildFindings(this, BuildFindingFilter(), 0, 100).pageItems.map { it.finding.externalId },
                            export.rows.map { it.finding.externalId },
                        )
                        assertEquals(FindingsExportScope.OfBuild(project.name, "main", "1.1"), export.scope)
                        assertEquals(listOf("deps-scan", "image-scan"), export.scannedStamps)
                        assertEquals(2, export.newCount)
                        val shared = export.rows.first { it.finding.externalId == "CVE-SHARED" }
                        assertEquals(FindingSeverity.CRITICAL, shared.severity)
                        assertEquals("2.0", shared.installedVersion)
                        assertEquals(true, shared.new)
                        assertEquals(listOf("deps-scan", "image-scan"), shared.stamps)
                        assertEquals(FindingState.OPEN, shared.stateOnBranch)
                        assertEquals(false, export.rows.first { it.finding.externalId == "CVE-OLD" }.new)

                        val newOnly = findingsExportService.exportBuild(this, BuildFindingFilter(newOnly = true))
                        assertEquals(setOf("CVE-SHARED", "CVE-DEPS"), newOnly.rows.map { it.finding.externalId }.toSet())
                        assertEquals(listOf(FindingsExportCriterion("New only", "Yes")), newOnly.filters)
                        assertTrue(newOnly.pageUri.endsWith("/extension/findings/build/${id()}?newOnly=true"), newOnly.pageUri)
                    }
                }
            }
        }
    }

    @Test
    fun `Build export - a build without any scan has an empty export`() {
        asAdmin {
            project {
                branch {
                    findingsStamp()
                    build {
                        val export = findingsExportService.exportBuild(this, BuildFindingFilter())
                        assertEquals(0, export.total)
                        assertTrue(export.rows.isEmpty())
                        assertTrue(export.scannedStamps.isEmpty())
                    }
                }
            }
        }
    }

    @Test
    fun `An export is denied without the view of the findings of the project`() {
        val build = asAdmin {
            project<Build> {
                branch<Build> {
                    val vs = findingsStamp()
                    build {
                        scan(vs, entry("CVE-HIDDEN"))
                    }
                }
            }
        }
        asUserWithView(build) {
            assertThrows<AccessDeniedException> {
                findingsExportService.exportProject(build.project, FindingFilter(), FindingSort.DEFAULT)
            }
            assertThrows<AccessDeniedException> {
                findingsExportService.exportBuild(build, BuildFindingFilter())
            }
        }
        val account = asAdmin { doCreateAccountWithProjectRole(build.project, Roles.PROJECT_READ_ONLY) }
        asFixedAccount(account) {
            assertEquals(1, findingsExportService.exportProject(build.project, FindingFilter(), FindingSort.DEFAULT).rows.size)
            assertEquals(1, findingsExportService.exportBuild(build, BuildFindingFilter()).rows.size)
        }
    }

    @Test
    fun `Download - headers, file names and the three formats`() {
        asAdmin {
            project {
                branch("release/1.0") {
                    val vs = findingsStamp()
                    build("1.0.0") {
                        scan(vs, entry("CVE-1", severity = "HIGH"), entry("CVE-2", severity = "LOW"))

                        val sarif = findingsExportController.exportBuild(
                            buildId = id(), format = "SARIF",
                            severity = null, kind = null, scanner = null, validationStamp = null, newOnly = null,
                        )
                        assertEquals("application/sarif+json", sarif.headers.contentType.toString())
                        assertEquals("nosniff", sarif.headers.getFirst("X-Content-Type-Options"))
                        assertEquals("false", sarif.headers.getFirst(FindingsExportController.HEADER_TRUNCATED))
                        val disposition = sarif.headers.getFirst(HttpHeaders.CONTENT_DISPOSITION)!!
                        assertTrue(disposition.startsWith("attachment;"), disposition)
                        assertTrue(
                            Regex("""filename="findings-${project.name}-release-1\.0-1\.0\.0-\d{8}-\d{6}\.sarif"""").containsMatchIn(disposition),
                            disposition,
                        )
                        val parsed = SarifFindingsReportParser().parse(
                            sarif.body!!.toString(Charsets.UTF_8).parseAsJson(), scanner = null, kind = FindingKind.IMAGE
                        )
                        assertEquals(listOf("CVE-1", "CVE-2"), parsed.findings.map { it.externalId })

                        val html = findingsExportController.exportBuild(
                            buildId = id(), format = "html",
                            severity = FindingSeverity.HIGH, kind = null, scanner = null, validationStamp = null, newOnly = null,
                        )
                        assertEquals("text/html;charset=utf-8", html.headers.contentType.toString().lowercase())
                        assertTrue(html.headers.getFirst(HttpHeaders.CONTENT_DISPOSITION)!!.startsWith("attachment;"))
                        val text = html.body!!.toString(Charsets.UTF_8)
                        assertTrue(text.contains("CVE-1"))
                        assertFalse(text.contains("CVE-2"))
                        assertTrue(text.contains("Severity: High"))

                        val csv = findingsExportController.exportProject(
                            projectId = project.id(), format = "csv",
                            severity = null, state = null, branch = "release/1.0", scanner = null, kind = null, sort = null,
                        )
                        assertEquals("text/csv;charset=utf-8", csv.headers.contentType.toString().lowercase())
                        assertTrue(
                            Regex("""filename="findings-${project.name}-\d{8}-\d{6}\.csv"""")
                                .containsMatchIn(csv.headers.getFirst(HttpHeaders.CONTENT_DISPOSITION)!!)
                        )
                        val lines = CSVReader(StringReader(csv.body!!.toString(Charsets.UTF_8))).readAll()
                        assertEquals("project", lines.first().first())
                        assertEquals(listOf("CVE-1", "CVE-2"), lines.drop(1).map { it[2] })
                    }
                }
            }
        }
    }

    @Test
    fun `Download - an unknown format is rejected`() {
        asAdmin {
            project {
                assertThrows<FindingsExportFormatException> {
                    findingsExportController.exportProject(
                        projectId = id(), format = "pdf",
                        severity = null, state = null, branch = null, scanner = null, kind = null, sort = null,
                    )
                }
            }
        }
    }

    @Test
    fun `The generated by is the name of the user`() {
        asAdmin {
            project {
                val export = findingsExportService.exportProject(this, FindingFilter(), FindingSort.DEFAULT)
                assertNull(export.rows.firstOrNull())
                assertTrue(!export.generatedBy.isNullOrBlank())
            }
        }
    }

    private fun withMaxRows(maxRows: Int, code: () -> Unit) {
        val old = findingsConfigProperties.export.maxRows
        findingsConfigProperties.export.maxRows = maxRows
        try {
            code()
        } finally {
            findingsConfigProperties.export.maxRows = old
        }
    }

    private fun Branch.findingsStamp(name: String = uid("vs-")): ValidationStamp =
        validationStamp(
            name = name,
            validationDataTypeConfig = findingsValidationDataType.config(
                CHMLValidationDataTypeConfig(
                    warningLevel = CHMLLevel(CHML.HIGH, 1),
                    failedLevel = CHMLLevel(CHML.CRITICAL, 1),
                )
            )
        )

    private fun Branch.scan(vs: ValidationStamp, vararg entries: String) {
        build { scan(vs, *entries) }
    }

    private fun Build.scan(vs: ValidationStamp, vararg entries: String) {
        findingsIngestionService.ingest(
            build = this,
            request = FindingsIngestionRequest(
                validation = vs.name,
                format = "findings",
                report = """{"scanner": "trivy", "kind": "IMAGE", "findings": [${entries.joinToString(",")}]}""".parseAsJson(),
            )
        )
    }

    private fun entry(
        externalId: String,
        severity: String = "HIGH",
        location: String = "pkg:maven/org.x/y",
        installedVersion: String? = null,
        fixedVersion: String? = null,
        acceptedUntil: LocalDate? = null,
    ): String {
        val fields = listOfNotNull(
            installedVersion?.let { """"installedVersion": "$it"""" },
            fixedVersion?.let { """"fixedVersion": "$it"""" },
            acceptedUntil?.let { """"acceptance": {"statement": "Not reachable", "expiresAt": "$it", "source": ".trivyignore.yaml"}""" },
        ).joinToString("") { ", $it" }
        return """{"externalId": "$externalId", "location": "$location", "severity": "$severity", "title": "Title of $externalId"$fields}"""
    }
}
