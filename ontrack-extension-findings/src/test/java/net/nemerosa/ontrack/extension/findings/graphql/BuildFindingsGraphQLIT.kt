package net.nemerosa.ontrack.extension.findings.graphql

import net.nemerosa.ontrack.extension.findings.ingestion.FindingsIngestionRequest
import net.nemerosa.ontrack.extension.findings.ingestion.FindingsIngestionResult
import net.nemerosa.ontrack.extension.findings.ingestion.FindingsIngestionService
import net.nemerosa.ontrack.extension.findings.validation.FindingsValidationDataType
import net.nemerosa.ontrack.extension.general.validation.CHML
import net.nemerosa.ontrack.extension.general.validation.CHMLLevel
import net.nemerosa.ontrack.extension.general.validation.CHMLValidationDataTypeConfig
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.ValidationRunStatusID
import net.nemerosa.ontrack.model.structure.ValidationStamp
import net.nemerosa.ontrack.model.structure.config
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.JsonNode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Consolidated findings of a build: `Build.findingsSummary` and `Build.findings`.
 */
class BuildFindingsGraphQLIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var findingsIngestionService: FindingsIngestionService

    @Autowired
    private lateinit var findingsValidationDataType: FindingsValidationDataType

    @Test
    fun `Two stamps reporting one shared finding give one row, with both stamps and the highest severity`() {
        asAdmin {
            project {
                branch {
                    val image = findingsStamp("image-scan")
                    val deps = findingsStamp("deps-scan")
                    build {
                        scan(image, entry("CVE-SHARED", severity = "MEDIUM", installedVersion = "1.0"))
                        scan(deps, entry("CVE-SHARED", severity = "CRITICAL", installedVersion = "2.0"), entry("CVE-DEPS", severity = "LOW"))

                        val summary = summary(this)
                        assertEquals(2, summary.path("count").asInt())
                        assertEquals(
                            mapOf("CRITICAL" to 1, "HIGH" to 0, "MEDIUM" to 0, "LOW" to 1, "UNKNOWN" to 0),
                            summary.path("bySeverity").toList().associate { it.path("severity").asText() to it.path("count").asInt() }
                        )
                        assertEquals(listOf("CRITICAL", "HIGH", "MEDIUM", "LOW", "UNKNOWN"), summary.path("bySeverity").toList().map { it.path("severity").asText() })
                        assertEquals(
                            listOf("deps-scan", "image-scan"),
                            summary.path("scans").toList().map { it.path("validationStamp").path("name").asText() }
                        )

                        val rows = findings(this).path("pageItems").toList()
                        assertEquals(listOf("CVE-SHARED", "CVE-DEPS"), rows.map { it.path("finding").path("externalId").asText() })
                        val shared = rows.first()
                        assertEquals("CRITICAL", shared.path("severity").asText())
                        assertEquals("2.0", shared.path("installedVersion").asText())
                        assertEquals("OPEN", shared.path("stateOnBranch").asText())
                        assertEquals(
                            listOf("deps-scan", "image-scan"),
                            shared.path("observations").toList().map { it.path("validationRun").path("validationStamp").path("name").asText() }
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `A re-scan of a stamp on the same build supersedes the earlier one`() {
        asAdmin {
            project {
                branch {
                    val vs = findingsStamp()
                    build {
                        scan(vs, entry("CVE-OLD"))
                        val latest = scan(vs, entry("CVE-NEW"))
                        assertEquals(listOf("CVE-NEW"), findingIds(this))
                        val summary = summary(this)
                        assertEquals(1, summary.path("count").asInt())
                        assertEquals(listOf(latest.run.id()), summary.path("scans").toList().map { it.path("id").asInt() })
                    }
                }
            }
        }
    }

    @Test
    fun `The latest run of a stamp counts whatever its status`() {
        asAdmin {
            project {
                branch {
                    val vs = findingsStamp()
                    build {
                        scan(vs, entry("CVE-1"))
                        // A later run without findings, entered by hand
                        validate(vs, ValidationRunStatusID.STATUS_FAILED)
                        assertEquals(emptyList(), findingIds(this))
                        assertEquals(0, summary(this).path("count").asInt())
                    }
                }
            }
        }
    }

    @Test
    fun `New findings - absent from the previous scanned build, a first scan making all of them new`() {
        asAdmin {
            project {
                branch {
                    val image = findingsStamp("image-scan")
                    val deps = findingsStamp("deps-scan")
                    val first = build {
                        scan(image, entry("CVE-1"), entry("CVE-2"))
                    }
                    // A build without any scan in between
                    build()
                    val second = build {
                        scan(image, entry("CVE-1"), entry("CVE-3"))
                        // deps-scan has no earlier run: its findings are new, but CVE-1 was reported earlier by image-scan
                        scan(deps, entry("CVE-1"), entry("CVE-4"))
                    }

                    // First scan on the branch: all new
                    assertEquals(2, summary(first).path("newCount").asInt())
                    assertTrue(summary(first).path("previousBuild").isNull)
                    assertFalse(summary(first).path("hasPreviousScans").asBoolean())
                    assertTrue(findings(first).path("pageItems").toList().all { it.path("new").asBoolean() })

                    val summary = summary(second)
                    assertEquals(3, summary.path("count").asInt())
                    assertEquals(2, summary.path("newCount").asInt())
                    // image-scan compared with the first build, deps-scan with none: no single previous build
                    assertTrue(summary.path("previousBuild").isNull)
                    assertTrue(summary.path("hasPreviousScans").asBoolean())
                    val rows = findings(second).path("pageItems").associateBy { it.path("finding").path("externalId").asText() }
                    assertFalse(rows.getValue("CVE-1").path("new").asBoolean())
                    assertTrue(rows.getValue("CVE-3").path("new").asBoolean())
                    assertTrue(rows.getValue("CVE-4").path("new").asBoolean())
                    // Not reported any more, not listed
                    assertFalse("CVE-2" in rows)
                }
            }
        }
    }

    @Test
    fun `The previous build is the one every scanned stamp compared with`() {
        asAdmin {
            project {
                branch {
                    val image = findingsStamp("image-scan")
                    val deps = findingsStamp("deps-scan")
                    val first = build {
                        scan(image, entry("CVE-1"))
                        scan(deps, entry("CVE-2"))
                    }
                    val second = build {
                        scan(image, entry("CVE-1"))
                        scan(deps, entry("CVE-2"), entry("CVE-3"))
                    }
                    val summary = summary(second)
                    assertEquals(first.name, summary.path("previousBuild").path("name").asText())
                    assertTrue(summary.path("hasPreviousScans").asBoolean())
                    assertEquals(1, summary.path("newCount").asInt())
                    // The stamps compared with different builds: none is named
                    val third = build {
                        scan(image, entry("CVE-1"))
                    }
                    val fourth = build {
                        scan(image, entry("CVE-1"))
                        scan(deps, entry("CVE-2"))
                    }
                    assertEquals(second.name, summary(third).path("previousBuild").path("name").asText())
                    val fourthSummary = summary(fourth)
                    assertTrue(fourthSummary.path("previousBuild").isNull)
                    assertTrue(fourthSummary.path("hasPreviousScans").asBoolean())
                    assertEquals(0, fourthSummary.path("newCount").asInt())
                }
            }
        }
    }

    @Test
    fun `A run of the stamp without findings data is not a previous scan`() {
        asAdmin {
            project {
                branch {
                    val vs = findingsStamp()
                    val first = build {
                        scan(vs, entry("CVE-1"))
                    }
                    // The scanner crashed: a plain FAILED validation, without any findings data
                    build {
                        validate(vs, ValidationRunStatusID.STATUS_FAILED)
                    }
                    val third = build {
                        scan(vs, entry("CVE-1"), entry("CVE-2"))
                    }
                    val summary = summary(third)
                    assertEquals(1, summary.path("newCount").asInt())
                    assertEquals(first.name, summary.path("previousBuild").path("name").asText())
                    assertEquals(listOf("CVE-2"), findingIds(third, "{newOnly: true}"))
                }
            }
        }
    }

    @Test
    fun `The kind filter reads the kinds of the scans reporting the finding in the build`() {
        asAdmin {
            project {
                branch {
                    val deps = findingsStamp("deps-scan")
                    val image = findingsStamp("image-scan")
                    build {
                        // The same finding, from two kinds of scan: the finding keeps the kind of the latest one
                        scan(deps, entry("CVE-SHARED"), entry("CVE-DEPS"), kind = "DEPENDENCIES")
                        scan(image, entry("CVE-SHARED"), kind = "IMAGE")
                        assertEquals(listOf("CVE-DEPS", "CVE-SHARED"), findingIds(this, "{kind: DEPENDENCIES}"))
                        assertEquals(listOf("CVE-SHARED"), findingIds(this, "{kind: IMAGE}"))
                        assertEquals(emptyList(), findingIds(this, "{kind: DAST}"))
                    }
                }
            }
        }
    }

    @Test
    fun `Filters on the severity, the kind, the scanner, the stamp and the new findings`() {
        asAdmin {
            project {
                branch {
                    val image = findingsStamp("image-scan")
                    val dast = findingsStamp("dast-scan")
                    build {
                        scan(image, entry("CVE-1", severity = "HIGH"))
                    }
                    build {
                        scan(image, entry("CVE-1", severity = "HIGH"), entry("CVE-2", severity = "LOW"))
                        scan(dast, entry("10038", severity = "HIGH", location = ""), scanner = "zap", kind = "DAST")

                        assertEquals(listOf("10038", "CVE-1"), findingIds(this, "{severity: HIGH}"))
                        assertEquals(listOf("10038"), findingIds(this, "{kind: DAST}"))
                        assertEquals(listOf("CVE-1", "CVE-2"), findingIds(this, """{scanner: "trivy"}"""))
                        assertEquals(listOf("CVE-1", "CVE-2"), findingIds(this, """{validationStamp: "image-scan"}"""))
                        assertEquals(emptyList(), findingIds(this, """{validationStamp: "unknown"}"""))
                        assertEquals(listOf("10038", "CVE-2"), findingIds(this, "{newOnly: true}"))
                        assertEquals(listOf("10038", "CVE-1", "CVE-2"), findingIds(this, "{newOnly: false}"))
                        assertEquals(listOf("CVE-2"), findingIds(this, """{newOnly: true, scanner: "trivy"}"""))
                    }
                }
            }
        }
    }

    @Test
    fun `Order - highest severity first, then new first, then external ID - and pagination`() {
        asAdmin {
            project {
                branch {
                    val vs = findingsStamp()
                    build {
                        scan(vs, entry("CVE-B"))
                    }
                    build {
                        scan(
                            vs,
                            entry("CVE-LOW", severity = "LOW"),
                            entry("CVE-B"),
                            entry("CVE-C"),
                            entry("CVE-A"),
                            entry("CVE-CRIT", severity = "CRITICAL"),
                        )
                        assertEquals(
                            listOf("CVE-CRIT", "CVE-A", "CVE-C", "CVE-B", "CVE-LOW"),
                            findingIds(this)
                        )
                        val page = findings(this, offset = 1, size = 2)
                        assertEquals(5, page.path("pageInfo").path("totalSize").asInt())
                        assertEquals(
                            listOf("CVE-A", "CVE-C"),
                            page.path("pageItems").toList().map { it.path("finding").path("externalId").asText() }
                        )
                        assertEquals(emptyList(), findings(this, offset = 10, size = 2).path("pageItems").toList())
                    }
                }
            }
        }
    }

    @Test
    fun `No summary and no findings without the view of the findings`() {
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
            assertTrue(summary(build).isNull)
            assertEquals(emptyList(), findingIds(build))
        }
        val account = asAdmin { doCreateAccountWithProjectRole(build.project, Roles.PROJECT_READ_ONLY) }
        asFixedAccount(account) {
            assertEquals(1, summary(build).path("count").asInt())
            assertEquals(listOf("CVE-HIDDEN"), findingIds(build))
        }
    }

    @Test
    fun `No summary for a build without any scan`() {
        asAdmin {
            project {
                branch {
                    findingsStamp()
                    build {
                        assertTrue(summary(this).isNull)
                        assertEquals(emptyList(), findingIds(this))
                    }
                }
            }
        }
    }

    @Test
    fun `A build of a disabled branch still lists its findings`() {
        asAdmin {
            project {
                branch {
                    val vs = findingsStamp()
                    build {
                        scan(vs, entry("CVE-1"))
                        structureService.disableBranch(branch)
                        assertEquals(1, summary(this).path("count").asInt())
                        assertEquals(listOf("CVE-1"), findingIds(this))
                    }
                }
            }
        }
    }

    private fun summary(build: Build): JsonNode =
        run(
            """
                {
                    build(id: ${build.id}) {
                        findingsSummary {
                            count
                            bySeverity {
                                severity
                                count
                            }
                            newCount
                            hasPreviousScans
                            previousBuild {
                                name
                            }
                            scans {
                                id
                                validationStamp {
                                    name
                                }
                            }
                        }
                    }
                }
            """
        ).path("build").path("findingsSummary")

    private fun findings(build: Build, filter: String? = null, offset: Int = 0, size: Int = 20): JsonNode {
        val filterArg = filter?.let { "filter: $it, " } ?: ""
        return run(
            """
                {
                    build(id: ${build.id}) {
                        findings($filterArg offset: $offset, size: $size) {
                            pageInfo {
                                totalSize
                            }
                            pageItems {
                                finding {
                                    externalId
                                }
                                severity
                                rawSeverity
                                installedVersion
                                fixedVersion
                                acceptance {
                                    statement
                                }
                                stateOnBranch
                                new
                                observations {
                                    severity
                                    validationRun {
                                        id
                                        validationStamp {
                                            name
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            """
        ).path("build").path("findings")
    }

    private fun findingIds(build: Build, filter: String? = null): List<String> =
        findings(build, filter).path("pageItems").toList().map { it.path("finding").path("externalId").asText() }

    private fun net.nemerosa.ontrack.model.structure.Branch.findingsStamp(name: String = uid("vs-")): ValidationStamp =
        validationStamp(
            name = name,
            validationDataTypeConfig = findingsValidationDataType.config(
                CHMLValidationDataTypeConfig(
                    warningLevel = CHMLLevel(CHML.HIGH, 1),
                    failedLevel = CHMLLevel(CHML.CRITICAL, 1),
                )
            )
        )

    private fun Build.scan(
        vs: ValidationStamp,
        vararg entries: String,
        scanner: String = "trivy",
        kind: String = "IMAGE",
    ): FindingsIngestionResult =
        findingsIngestionService.ingest(
            build = this,
            request = FindingsIngestionRequest(
                validation = vs.name,
                format = "findings",
                report = """{"scanner": "$scanner", "kind": "$kind", "findings": [${entries.joinToString(",")}]}"""
                    .parseAsJson(),
            )
        )

    private fun entry(
        externalId: String,
        severity: String = "HIGH",
        location: String = "pkg:maven/org.x/y",
        installedVersion: String? = null,
    ): String {
        val installedVersionField = installedVersion?.let { """, "installedVersion": "$it"""" } ?: ""
        return """{"externalId": "$externalId", "location": "$location", "severity": "$severity", "title": "Title of $externalId"$installedVersionField}"""
    }
}
