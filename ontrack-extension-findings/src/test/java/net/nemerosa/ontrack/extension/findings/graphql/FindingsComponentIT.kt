package net.nemerosa.ontrack.extension.findings.graphql

import com.opencsv.CSVReader
import net.nemerosa.ontrack.extension.findings.ingestion.FindingExposureTransitionType
import net.nemerosa.ontrack.extension.findings.ingestion.FindingsIngestionRequest
import net.nemerosa.ontrack.extension.findings.ingestion.FindingsIngestionResult
import net.nemerosa.ontrack.extension.findings.ingestion.FindingsIngestionService
import net.nemerosa.ontrack.extension.findings.query.BuildFindingFilter
import net.nemerosa.ontrack.extension.findings.query.FindingFilter
import net.nemerosa.ontrack.extension.findings.query.FindingFilterComponentException
import net.nemerosa.ontrack.extension.findings.query.FindingQueryService
import net.nemerosa.ontrack.extension.findings.repository.FindingRepository
import net.nemerosa.ontrack.extension.findings.ui.FindingsExportController
import net.nemerosa.ontrack.extension.findings.validation.FindingsValidationDataType
import net.nemerosa.ontrack.extension.general.validation.CHML
import net.nemerosa.ontrack.extension.general.validation.CHMLLevel
import net.nemerosa.ontrack.extension.general.validation.CHMLValidationDataTypeConfig
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.Project
import net.nemerosa.ontrack.model.structure.ValidationStamp
import net.nemerosa.ontrack.model.structure.config
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import java.io.StringReader
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The component of a scan (#2302): stored on its observations, read and filtered on, exported.
 */
class FindingsComponentIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var findingsIngestionService: FindingsIngestionService

    @Autowired
    private lateinit var findingsValidationDataType: FindingsValidationDataType

    @Autowired
    private lateinit var findingRepository: FindingRepository

    @Autowired
    private lateinit var findingQueryService: FindingQueryService

    @Autowired
    private lateinit var findingsExportController: FindingsExportController

    // ---------------------------------------------------------------------------------------------
    // Ingestion
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `The component argument of the mutation takes precedence over the report's, and is trimmed`() {
        asAdmin {
            project {
                branch {
                    val vs = findingsStamp()
                    build {
                        val node = validate(vs, report(entry("CVE-1"), component = "backend"), component = "  frontend ")
                        val run = assertNoUserError(node, "validateBuildWithFindings").path("validationRun")
                        assertEquals("frontend", run.path("data").path("data").path("component").asText())
                        val runId = run.path("id").asInt()
                        assertEquals(
                            listOf("frontend"),
                            findingRepository.findObservationsByValidationRun(runId).map { it.component },
                        )
                    }
                    build {
                        // From the report only
                        val run = assertNoUserError(
                            validate(vs, report(entry("CVE-1"), component = "backend")),
                            "validateBuildWithFindings"
                        ).path("validationRun")
                        assertEquals("backend", run.path("data").path("data").path("component").asText())
                    }
                    build {
                        // Untagged: no component in the data
                        val run = assertNoUserError(
                            validate(vs, report(entry("CVE-1")), component = " "),
                            "validateBuildWithFindings"
                        ).path("validationRun")
                        assertTrue(run.path("data").path("data").path("component").isMissingNode)
                        assertEquals(
                            listOf(null),
                            findingRepository.findObservationsByValidationRun(run.path("id").asInt()).map { it.component },
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `A component longer than 100 characters is rejected, creating nothing`() {
        asAdmin {
            project {
                branch {
                    val vs = findingsStamp()
                    build {
                        val node = validate(vs, report(entry("CVE-1")), component = "x".repeat(101))
                        assertUserError(
                            node,
                            "validateBuildWithFindings",
                            message = "Invalid findings report (format `findings`): `component`: must not be longer than 100 characters"
                        )
                        assertTrue(findingRepository.findFindingsByProject(project.id()).isEmpty())
                    }
                }
            }
        }
    }

    @Test
    fun `A job switching from untagged to tagged keeps the same findings`() {
        asAdmin {
            project {
                branch {
                    val vs = findingsStamp()
                    val first = scan(vs, entry("CVE-1"), entry("CVE-2"))
                    val ids = findingRepository.findFindingsByProject(project.id()).map { it.id }.sorted()
                    assertEquals(
                        setOf(FindingExposureTransitionType.NEW),
                        first.transitions.map { it.type }.toSet(),
                    )
                    val second = scan(vs, entry("CVE-1"), entry("CVE-2"), component = "frontend")
                    // No resolution, no new finding
                    assertTrue(second.transitions.isEmpty())
                    assertEquals(ids, findingRepository.findFindingsByProject(project.id()).map { it.id }.sorted())
                    assertTrue(findingRepository.findFindingsByProject(project.id()).all { it.resolvedAt == null })
                    // Both observations kept, with their component
                    val finding = findingRepository.findFindingsByProject(project.id()).first()
                    assertEquals(
                        listOf("frontend", null),
                        findingRepository.findObservationsByFinding(finding.id).map { it.component },
                    )
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Project and branch
    // ---------------------------------------------------------------------------------------------

    /**
     * CVE-1 seen by the three stamps, CVE-2 by the frontend only, CVE-3 by the backend only, CVE-4
     * by the untagged stamp only.
     */
    private fun Project.mixedScans(): Branch =
        branch("main") {
            val frontend = findingsStamp()
            val backend = findingsStamp()
            val untagged = findingsStamp()
            build {
                scan(frontend, entry("CVE-1"), entry("CVE-2"), component = "frontend")
                scan(backend, entry("CVE-1"), entry("CVE-3"), component = "backend")
                scan(untagged, entry("CVE-1"), entry("CVE-4"))
            }
        }

    @Test
    fun `Filtering the findings of a project and of a branch on a component and on no component`() {
        asAdmin {
            project {
                mixedScans()
                assertEquals(setOf("CVE-1", "CVE-2"), projectFindingIds(this, """{component: "frontend"}""").toSet())
                assertEquals(setOf("CVE-1", "CVE-3"), projectFindingIds(this, """{component: "backend"}""").toSet())
                assertEquals(emptyList<String>(), projectFindingIds(this, """{component: "Frontend"}"""))
                assertEquals(listOf("CVE-4"), projectFindingIds(this, """{noComponent: true}"""))
                assertEquals(
                    setOf("CVE-1", "CVE-2", "CVE-3", "CVE-4"),
                    projectFindingIds(this, """{noComponent: false}""").toSet()
                )
                // On a branch
                assertEquals(
                    setOf("CVE-1", "CVE-3"),
                    projectFindingIds(this, """{branch: "main", component: "backend"}""").toSet()
                )
                assertEquals(listOf("CVE-4"), projectFindingIds(this, """{branch: "main", noComponent: true}"""))
                // Both
                assertThrows<FindingFilterComponentException> {
                    findingQueryService.getProjectFindings(this, FindingFilter(component = "frontend", noComponent = true), 0, 20)
                }
            }
        }
    }

    @Test
    fun `Components of a project, of its findings, of their observations, history and exposures`() {
        asAdmin {
            project {
                mixedScans()
                val data = run(
                    """
                        {
                            project(id: $id) {
                                findingComponents
                                findings(size: 20) {
                                    pageItems {
                                        externalId
                                        components
                                        exposures {
                                            validationStamp { id }
                                            latestComponent
                                        }
                                        observations(offset: 0, size: 20) {
                                            pageItems { component }
                                        }
                                        history(offset: 0, size: 20) {
                                            pageItems { type component }
                                        }
                                    }
                                }
                            }
                        }
                    """
                ).path("project")
                assertEquals(listOf("backend", "frontend"), data.path("findingComponents").toList().map { it.asText() })
                val findings = data.path("findings").path("pageItems").toList().associateBy { it.path("externalId").asText() }
                assertEquals(listOf("backend", "frontend"), findings.getValue("CVE-1").path("components").toList().map { it.asText() })
                assertEquals(listOf("frontend"), findings.getValue("CVE-2").path("components").toList().map { it.asText() })
                assertEquals(emptyList<String>(), findings.getValue("CVE-4").path("components").toList().map { it.asText() })
                // Observations
                assertEquals(
                    setOf("frontend", "backend", null),
                    findings.getValue("CVE-1").path("observations").path("pageItems")
                        .toList().map { it.path("component").takeIf { c -> !c.isNull }?.asText() }.toSet(),
                )
                // Exposures, one lane per stamp
                assertEquals(
                    setOf("frontend", "backend", null),
                    findings.getValue("CVE-1").path("exposures")
                        .toList().map { it.path("latestComponent").takeIf { c -> !c.isNull }?.asText() }.toSet(),
                )
                // History, one exposure per stamp
                assertEquals(
                    setOf("frontend", "backend", null),
                    findings.getValue("CVE-1").path("history").path("pageItems")
                        .toList().map { it.path("component").takeIf { c -> !c.isNull }?.asText() }.toSet(),
                )
            }
        }
    }

    @Test
    fun `The scans of a disabled branch give no component`() {
        asAdmin {
            project {
                branch("main") {
                    scan(findingsStamp(), entry("CVE-1"))
                }
                val old = branch("old") {
                    scan(findingsStamp(), entry("CVE-1"), component = "legacy")
                }
                assertEquals(listOf("CVE-1"), projectFindingIds(this, """{component: "legacy"}"""))
                structureService.disableBranch(old)
                // Not in the select, not matched, and the finding reads as untagged
                val data = run(
                    """{ project(id: $id) { findingComponents findings(size: 20) { pageItems { externalId components } } } }"""
                ).path("project")
                assertEquals(emptyList<String>(), data.path("findingComponents").toList().map { it.asText() })
                val finding = data.path("findings").path("pageItems").toList().single()
                assertEquals(emptyList<String>(), finding.path("components").toList().map { it.asText() })
                assertEquals(emptyList<String>(), projectFindingIds(this, """{component: "legacy"}"""))
                assertEquals(listOf("CVE-1"), projectFindingIds(this, """{noComponent: true}"""))
            }
        }
    }

    @Test
    fun `A project without any tagged scan has no components`() {
        asAdmin {
            project {
                branch {
                    scan(findingsStamp(), entry("CVE-1"))
                }
                val data = run("""{ project(id: $id) { findingComponents } }""").path("project")
                assertEquals(emptyList<String>(), data.path("findingComponents").toList().map { it.asText() })
            }
        }
    }

    @Test
    fun `The component of a resolution in the history is the one of its scan`() {
        asAdmin {
            project {
                branch {
                    val vs = findingsStamp()
                    scan(vs, entry("CVE-1"), entry("CVE-2"), component = "frontend")
                    scan(vs, entry("CVE-2"), component = "frontend")
                }
                val id = findingRepository.findFindingsByProject(this.id()).single { it.externalId == "CVE-1" }.id
                val entries = run(
                    """{ finding(id: $id) { history(offset: 0, size: 20) { pageItems { type component } } } }"""
                ).path("finding").path("history").path("pageItems")
                assertEquals(
                    listOf("RESOLVED" to "frontend", "DISCOVERED" to "frontend"),
                    entries.toList().map { it.path("type").asText() to it.path("component").asText() },
                )
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Build
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `Filtering the findings of a build on the components of its own scans`() {
        asAdmin {
            project {
                branch {
                    val frontend = findingsStamp()
                    val backend = findingsStamp()
                    val untagged = findingsStamp()
                    // An earlier build, the backend seeing CVE-4
                    build {
                        scan(backend, entry("CVE-4"), component = "backend")
                    }
                    build {
                        scan(frontend, entry("CVE-1"), entry("CVE-2"), component = "frontend")
                        scan(untagged, entry("CVE-1"), entry("CVE-4"))

                        assertEquals(setOf("CVE-1", "CVE-2"), buildFindingIds(this, """{component: "frontend"}""").toSet())
                        assertEquals(emptyList<String>(), buildFindingIds(this, """{component: "backend"}"""))
                        // CVE-4 was tagged in another build only
                        assertEquals(listOf("CVE-4"), buildFindingIds(this, """{noComponent: true}"""))
                        assertThrows<FindingFilterComponentException> {
                            findingQueryService.getBuildFindings(this, BuildFindingFilter(component = "x", noComponent = true), 0, 20)
                        }
                        val components = run(
                            """{ build(id: $id) { findings(size: 20) { pageItems { finding { externalId } components } } } }"""
                        ).path("build").path("findings").path("pageItems").toList().associate {
                            it.path("finding").path("externalId").asText() to it.path("components").toList().map { c -> c.asText() }
                        }
                        assertEquals(
                            mapOf("CVE-1" to listOf("frontend"), "CVE-2" to listOf("frontend"), "CVE-4" to emptyList<String>()),
                            components,
                        )
                    }
                }
                // In the project, every finding was tagged once at least - CVE-4 by the earlier build
                assertEquals(emptyList<String>(), projectFindingIds(this, """{noComponent: true}"""))
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Export
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `The export carries the filter on the components and the components of the findings`() {
        asAdmin {
            project {
                val main = mixedScans()
                val csv = findingsExportController.exportProject(
                    projectId = id(), format = "csv",
                    severity = null, state = null, branch = null, scanner = null, kind = null,
                    component = "frontend", sort = null,
                ).body!!.toString(Charsets.UTF_8)
                val lines = CSVReader(StringReader(csv)).readAll()
                val header = lines.first().toList()
                val rows = lines.drop(1).map { header.zip(it.toList()).toMap() }.associateBy { it.getValue("externalId") }
                assertEquals(setOf("CVE-1", "CVE-2"), rows.keys)
                assertEquals("backend; frontend", rows.getValue("CVE-1")["components"])
                assertEquals("frontend", rows.getValue("CVE-2")["components"])

                val noComponent = findingsExportController.exportProject(
                    projectId = id(), format = "sarif",
                    severity = null, state = null, branch = null, scanner = null, kind = null,
                    noComponent = true, sort = null,
                ).body!!.toString(Charsets.UTF_8).parseAsJson()
                val results = noComponent.path("runs").path(0).path("results")
                assertEquals(listOf("CVE-4"), results.toList().map { it.path("ruleId").asText() })
                assertTrue(results.path(0).path("properties").path("yontrack").path("components").isMissingNode)

                // A build export, the components of the scans of the build
                val build = structureService.getLastBuild(main.id).orElseThrow()
                val buildCsv = findingsExportController.exportBuild(
                    buildId = build.id(), format = "csv",
                    severity = null, kind = null, scanner = null, validationStamp = null, newOnly = null,
                    component = "backend",
                ).body!!.toString(Charsets.UTF_8)
                val buildLines = CSVReader(StringReader(buildCsv)).readAll()
                val buildHeader = buildLines.first().toList()
                val buildRows = buildLines.drop(1).map { buildHeader.zip(it.toList()).toMap() }
                    .associateBy { it.getValue("externalId") }
                assertEquals(setOf("CVE-1", "CVE-3"), buildRows.keys)
                assertEquals("backend; frontend", buildRows.getValue("CVE-1")["components"])

                assertThrows<FindingFilterComponentException> {
                    findingsExportController.exportBuild(
                        buildId = build.id(), format = "csv",
                        severity = null, kind = null, scanner = null, validationStamp = null, newOnly = null,
                        component = "backend", noComponent = true,
                    )
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private fun projectFindingIds(project: Project, filter: String): List<String> =
        run("""{ project(id: ${project.id}) { findings(filter: $filter, size: 20) { pageItems { externalId } } } }""")
            .path("project").path("findings").path("pageItems").toList().map { it.path("externalId").asText() }

    private fun buildFindingIds(build: Build, filter: String): List<String> =
        run("""{ build(id: ${build.id}) { findings(filter: $filter, size: 20) { pageItems { finding { externalId } } } } }""")
            .path("build").path("findings").path("pageItems").toList().map { it.path("finding").path("externalId").asText() }

    private fun Branch.findingsStamp(): ValidationStamp =
        validationStamp(
            name = uid("vs-"),
            validationDataTypeConfig = findingsValidationDataType.config(
                CHMLValidationDataTypeConfig(
                    warningLevel = CHMLLevel(CHML.HIGH, 1),
                    failedLevel = CHMLLevel(CHML.CRITICAL, 1),
                )
            )
        )

    private fun Branch.scan(vs: ValidationStamp, vararg entries: String, component: String? = null): FindingsIngestionResult =
        build().scan(vs, *entries, component = component)

    private fun Build.scan(vs: ValidationStamp, vararg entries: String, component: String? = null): FindingsIngestionResult =
        findingsIngestionService.ingest(
            build = this,
            request = FindingsIngestionRequest(
                validation = vs.name,
                format = "findings",
                component = component,
                report = report(*entries).parseAsJson(),
            )
        )

    private fun Build.validate(vs: ValidationStamp, report: String, component: String? = null) =
        run(
            """
                mutation Validate(
                    ${'$'}project: String!,
                    ${'$'}branch: String!,
                    ${'$'}build: String!,
                    ${'$'}validation: String!,
                    ${'$'}component: String,
                    ${'$'}report: JSON!,
                ) {
                    validateBuildWithFindings(input: {
                        project: ${'$'}project,
                        branch: ${'$'}branch,
                        build: ${'$'}build,
                        validation: ${'$'}validation,
                        format: "findings",
                        component: ${'$'}component,
                        report: ${'$'}report,
                    }) {
                        validationRun {
                            id
                            data { data }
                        }
                        errors {
                            message
                            exception
                        }
                    }
                }
            """,
            mapOf(
                "project" to vs.project.name,
                "branch" to vs.branch.name,
                "build" to name,
                "validation" to vs.name,
                "component" to component,
                "report" to report.parseAsJson(),
            )
        )

    private fun report(vararg entries: String, component: String? = null): String {
        val componentField = component?.let { """"component": "$it", """ } ?: ""
        return """{"scanner": "trivy", "kind": "IMAGE", $componentField"findings": [${entries.joinToString(",")}]}"""
    }

    private fun entry(externalId: String) =
        """{"externalId": "$externalId", "location": "pkg:maven/org.x/y", "severity": "HIGH", "title": "Title of $externalId"}"""
}
