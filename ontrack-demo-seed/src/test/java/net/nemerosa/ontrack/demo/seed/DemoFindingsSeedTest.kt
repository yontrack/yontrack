package net.nemerosa.ontrack.demo.seed

import net.nemerosa.ontrack.demo.seed.BuildCreation.DaysAgo
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The security findings of the demo (#1867): what the dataset says about them, and how the seed
 * posts them.
 *
 * The story of a finding - exposed, resolved, accepted - is the server's reading of the scans, not
 * something the in-memory target reproduces. What is pinned here is that the scans the dataset
 * declares tell that story, which is all the seed controls.
 */
class DemoFindingsSeedTest {

    private val clock = Clock.fixed(Instant.parse("2026-09-01T10:15:30Z"), ZoneOffset.UTC)

    private val dataset = DemoContent.dataset(emptyList())

    private val project = dataset.projects.single { it.name == DemoContent.SECURITY }

    private fun branch(name: String) = project.branches.single { it.name == name }

    /** Whether a build's scans of a stamp report a finding. */
    private fun BuildSpec.reports(stamp: String, externalId: String): Boolean =
        scans.filter { it.validationStamp == stamp }.any { scan -> scan.findings.any { it.externalId == externalId } }

    private fun seed(target: DemoTarget) = DemoSeed(target, clock, log = {})

    @Test
    fun `the demo shows a MEDIUM fixed on main, back two builds later, and still exposed`() {
        val main = branch(DemoContent.MAIN).builds
        val reports = main.map { it.reports(DemoContent.SECURITY_DEPENDENCIES, DemoContent.CVE_REOPENED) }
        assertEquals(listOf(true, false, false, true, true), reports)
        val finding = main.first().scans.flatMap { it.findings }.single { it.externalId == DemoContent.CVE_REOPENED }
        // A MEDIUM, invisible to the gating, the remediation time and the overdue findings
        assertEquals(FindingSeverity.MEDIUM, finding.severity)
        assertEquals(null, finding.acceptance)
        // Also on the feature branch, which is outside the branch model and counts for nothing
        assertTrue(
            project.branches.filter { it.name != DemoContent.MAIN && inBranchModel(it) }.none { branch ->
                branch.builds.any { it.reports(DemoContent.SECURITY_DEPENDENCIES, DemoContent.CVE_REOPENED) }
            },
            "Reported on main only, in the branch model",
        )
    }

    @Test
    fun `the fix of the reopened finding is in a build which is not promoted, and the next one is clean and promoted`() {
        val (_, fix, next) = branch(DemoContent.MAIN).builds
        assertEquals(false, fix.reports(DemoContent.SECURITY_DEPENDENCIES, DemoContent.CVE_REOPENED))
        assertTrue(fix.promotionLevels.isEmpty(), "The build fixing it is not promoted")
        assertEquals(false, next.reports(DemoContent.SECURITY_DEPENDENCIES, DemoContent.CVE_REOPENED))
        assertTrue(next.promotionLevels.isNotEmpty(), "The next one is promoted, still without the finding")
    }

    @Test
    fun `the demo shows a MEDIUM fixed by the last build of the release branch, with no promoted build after it`() {
        val builds = branch(DemoContent.SECURITY_RELEASE).builds
        assertEquals(
            listOf(true, true, false),
            builds.map { it.reports(DemoContent.SECURITY_DEPENDENCIES, DemoContent.CVE_FIX_NOT_PROMOTED) },
        )
        assertTrue(builds.last().promotionLevels.isEmpty(), "Nothing promoted has the fix")
        val finding = builds.first().scans.flatMap { it.findings }.single { it.externalId == DemoContent.CVE_FIX_NOT_PROMOTED }
        // A MEDIUM, invisible to the gating, the remediation time and the overdue findings
        assertEquals(FindingSeverity.MEDIUM, finding.severity)
        assertEquals(null, finding.acceptance)
        assertTrue(
            project.branches.filter { it.name != DemoContent.SECURITY_RELEASE }.none { branch ->
                branch.builds.any { it.reports(DemoContent.SECURITY_DEPENDENCIES, DemoContent.CVE_FIX_NOT_PROMOTED) }
            },
            "Reported on the release branch only",
        )
    }

    @Test
    fun `the demo shows a HIGH reported by a few builds of main then fixed there, and still exposed on the release branch`() {
        val main = branch(DemoContent.MAIN).builds
        val reporting = main.takeWhile { it.reports(DemoContent.SECURITY_DEPENDENCIES, DemoContent.CVE_FIXED_ON_MAIN) }
        assertTrue(reporting.size >= 2, "The HIGH is reported by a few builds of main, not one")
        assertTrue(
            main.drop(reporting.size).none { it.reports(DemoContent.SECURITY_DEPENDENCIES, DemoContent.CVE_FIXED_ON_MAIN) },
            "Once fixed on main, it does not come back",
        )
        assertTrue(reporting.size < main.size, "The latest scan of main no longer reports it")

        val release = branch(DemoContent.SECURITY_RELEASE)
        assertTrue(
            release.builds.last().reports(DemoContent.SECURITY_DEPENDENCIES, DemoContent.CVE_FIXED_ON_MAIN),
            "The latest scan of the release branch still reports it",
        )
        // On a release branch of the SCM, so in the branch model: it counts for the state of the
        // findings - and keeps the HIGH open for the project
        assertTrue(inBranchModel(release), "The release branch is in the branch model")

        val finding = main.first().scans.flatMap { it.findings }.single { it.externalId == DemoContent.CVE_FIXED_ON_MAIN }
        assertEquals(FindingSeverity.HIGH, finding.severity)
        assertEquals(null, finding.acceptance)
    }

    @Test
    fun `the demo shows a CRITICAL under an acceptance which has not expired`() {
        project.branches.forEach { branch ->
            // Reported by the dependency scan, and on main by the image scan as well, the same way (#2299)
            val finding = branch.builds.last().scans.flatMap { it.findings }
                .filter { it.externalId == DemoContent.CVE_ACCEPTED }
                .distinct()
                .single()
            assertEquals(FindingSeverity.CRITICAL, finding.severity)
            val acceptance = assertNotNull(finding.acceptance, "Accepted on ${branch.name}")
            val days = assertNotNull(acceptance.expiresInDays, "The acceptance on ${branch.name} has an expiry")
            assertTrue(days > 0, "The acceptance on ${branch.name} has not expired")
        }
    }

    @Test
    fun `the expiry of an acceptance follows the day of the reset`() {
        val target = InMemoryDemoTarget()

        seed(target).run(dataset)

        val report = target.scansOf(DemoContent.SECURITY, DemoContent.MAIN)
            .last { it.spec.validationStamp == DemoContent.SECURITY_DEPENDENCIES }
            .report
        val accepted = report.path("findings").values().single { it.path("externalId").asString() == DemoContent.CVE_ACCEPTED }
        assertEquals(
            LocalDate.of(2026, 9, 1).plusDays(90).toString(),
            accepted.path("acceptance").path("expiresAt").asString(),
        )
    }

    @Test
    fun `one of the scans of the demo is in SARIF, and the CVE is in the neutral format`() {
        val scans = project.branches.flatMap { it.builds }.flatMap { it.scans }
        assertTrue(scans.any { it.format == ScanFormat.SARIF }, "A scan is in SARIF")
        assertTrue(
            scans.filter { scan -> scan.findings.any { it.externalId == DemoContent.CVE_ACCEPTED } }
                .all { it.format == ScanFormat.FINDINGS },
            "The acceptance with an expiry needs the neutral format",
        )
    }

    @Test
    fun `every build of the security project is scanned on both stamps, on every branch, and its image on main`() {
        assertEquals(3, project.branches.size)
        project.branches.forEach { branch ->
            branch.builds.forEach { build ->
                assertEquals(
                    listOf(DemoContent.SECURITY_DEPENDENCIES, DemoContent.SECURITY_CODE) +
                            listOfNotNull(DemoContent.SECURITY_IMAGE.takeIf { branch.name == DemoContent.MAIN }),
                    build.scans.map { it.validationStamp },
                    "Scans of ${branch.name}/${build.name}",
                )
            }
        }
    }

    @Test
    fun `the scans are posted with their rendered report, dated between the validations and the promotions`() {
        val target = InMemoryDemoTarget()

        seed(target).run(dataset)

        val build = target.buildOf(DemoContent.SECURITY, DemoContent.MAIN, "310")
        assertEquals(
            listOf(DemoContent.SECURITY_DEPENDENCIES, DemoContent.SECURITY_CODE, DemoContent.SECURITY_IMAGE),
            build.scans.map { it.spec.validationStamp },
        )
        val validation = build.validations.single().at
        val promotion = build.promotions.single().second
        build.scans.forEach { scan ->
            assertTrue(scan.at.isAfter(validation), "A scan comes after the plain validations")
            assertTrue(scan.at.isBefore(promotion), "A scan comes before the promotions")
        }
        assertEquals(
            listOf(validation.plusHours(1), validation.plusHours(2), validation.plusHours(3)),
            build.scans.map { it.at },
        )
        assertEquals("2.1.0", build.scans[1].report.path("version").asString())
        assertEquals("trivy", build.scans.first().report.path("scanner").asString())
    }

    @Test
    fun `the security project tags its dependency and image scans with a component, and its code scan with none`() {
        project.branches.flatMap { it.builds }.flatMap { it.scans }.forEach { scan ->
            val expected = when (scan.validationStamp) {
                DemoContent.SECURITY_DEPENDENCIES -> DemoContent.SECURITY_BACKEND
                DemoContent.SECURITY_IMAGE -> DemoContent.SECURITY_FRONTEND
                else -> null
            }
            assertEquals(expected, scan.component, "Component of a ${scan.validationStamp} scan")
        }
    }

    @Test
    fun `the security project is the only one of the demo whose scans name a component`() {
        val tagged = dataset.projects
            .filter { project -> project.branches.any { branch -> branch.builds.any { build -> build.scans.any { it.component != null } } } }
            .map { it.name }
        assertEquals(listOf(DemoContent.SECURITY), tagged)
    }

    @Test
    fun `the component of a scan is posted with it`() {
        val target = InMemoryDemoTarget()

        seed(target).run(dataset)

        val build = target.buildOf(DemoContent.SECURITY, DemoContent.MAIN, "310")
        assertEquals(
            listOf(DemoContent.SECURITY_BACKEND, null, DemoContent.SECURITY_FRONTEND),
            build.scans.map { it.spec.component },
        )
    }

    /** Whether the SCM branch of a branch matches a pattern of the branching model of the project. */
    private fun inBranchModel(branch: BranchSpec): Boolean {
        val scmBranch = branch.scmBranch ?: return false
        return project.scm?.branchingModel.orEmpty().values.any { it.toRegex().matches(scmBranch) }
    }

    @Test
    fun `the demo shows a finding exposed on a branch outside the branch model, which counts for nothing`() {
        assertTrue(inBranchModel(branch(DemoContent.MAIN)), "main is in the branch model")
        assertTrue(inBranchModel(branch(DemoContent.SECURITY_RELEASE)), "The release branch is in the branch model")
        val feature = branch(DemoContent.SECURITY_FEATURE)
        assertEquals(false, inBranchModel(feature), "The feature branch is outside the branch model")
        // The finding page of the reopened MEDIUM shows it exposed there, set apart from main
        assertTrue(feature.builds.last().reports(DemoContent.SECURITY_DEPENDENCIES, DemoContent.CVE_REOPENED))
        assertTrue(branch(DemoContent.MAIN).builds.last().reports(DemoContent.SECURITY_DEPENDENCIES, DemoContent.CVE_REOPENED))
    }

    @Test
    fun `the seed gives the project its branching model, and scans the feature branch last`() {
        val target = InMemoryDemoTarget()

        seed(target).run(dataset)

        val seeded = target.projects().single { it.name == DemoContent.SECURITY } as InMemoryDemoTarget.InMemoryProject
        assertEquals(mapOf("Development" to "main", "Releases" to "release/.*"), seeded.branchingModel)
        // Never where a finding is first seen: built after every build of the other branches
        val (others, feature) = seeded.branches.partition { it.name != DemoContent.SECURITY_FEATURE }
        val latestElsewhere = others.flatMap { it.builds }.maxOf { it.creation }
        assertTrue(feature.single().builds.all { it.creation.isAfter(latestElsewhere) }, "The feature build is the latest")
    }

    @Test
    fun `the release branch is scanned before main, since its builds are the oldest`() {
        val target = InMemoryDemoTarget()

        seed(target).run(dataset)

        val project = target.projects().single { it.name == DemoContent.SECURITY } as InMemoryDemoTarget.InMemoryProject
        assertEquals(
            listOf(DemoContent.SECURITY_RELEASE, DemoContent.MAIN, DemoContent.SECURITY_FEATURE),
            project.branches.map { it.name },
        )
        val oldestRelease = project.branches.first().builds.first().creation
        val oldestMain = project.branches.last().builds.first().creation
        assertTrue(oldestRelease.isBefore(oldestMain))
    }

    @Test
    fun `an instance whose licence does not allow SARIF is refused before anything is deleted`() {
        val target = InMemoryDemoTarget(nativeFindingsFormats = false)
        target.createProject("left-over", "A project a visitor created.")

        val ex = assertFailsWith<IllegalStateException> {
            seed(target).run(dataset)
        }

        assertTrue("Nothing was deleted" in ex.message!!)
        assertEquals(listOf("left-over"), target.projects().map { it.name })
    }

    @Test
    fun `a dataset posting no SARIF scan does not need the licence`() {
        val target = InMemoryDemoTarget(nativeFindingsFormats = false)

        seed(target).run(scannedDataset(ScanFormat.FINDINGS))

        assertEquals(1, target.scansOf("scanned", DemoContent.MAIN).size)
    }

    @Test
    fun `a SARIF scan declaring the expiry of an acceptance is refused before anything is deleted`() {
        val ex = assertFailsWith<IllegalArgumentException> {
            scannedDataset(
                ScanFormat.SARIF,
                acceptance = AcceptanceSpec("Tolerated", "suppressions.sarif", expiresInDays = 10),
            ).validate()
        }
        assertTrue("SARIF, which has no field for the expiry" in ex.message!!, ex.message)
    }

    @Test
    fun `a scan on a stamp which is not a security-findings one is refused before anything is deleted`() {
        val dataset = scannedDataset(ScanFormat.FINDINGS, findingsStamp = false)
        val ex = assertFailsWith<IllegalArgumentException> { dataset.validate() }
        assertTrue("not a security-findings one" in ex.message!!, ex.message)
    }

    @Test
    fun `a status on a security-findings stamp is refused before anything is deleted`() {
        val dataset = scannedDataset(ScanFormat.FINDINGS).let { dataset ->
            dataset.copy(projects = dataset.projects.map { project ->
                project.copy(branches = project.branches.map { branch ->
                    branch.copy(builds = branch.builds.map {
                        it.copy(validations = listOf(ValidationSpec("SCAN", ValidationStatus.PASSED)))
                    })
                })
            })
        }
        val ex = assertFailsWith<IllegalArgumentException> { dataset.validate() }
        assertTrue("declare a scan instead" in ex.message!!, ex.message)
    }

    @Test
    fun `a threshold at UNKNOWN is refused before anything is deleted`() {
        val dataset = scannedDataset(
            ScanFormat.FINDINGS,
            thresholds = FindingsThresholdsSpec(warningLevel = FindingSeverity.UNKNOWN),
        )
        val ex = assertFailsWith<IllegalArgumentException> { dataset.validate() }
        assertTrue("threshold at UNKNOWN" in ex.message!!, ex.message)
    }

    /**
     * A dataset of one project, one branch and one build scanned once on a stamp `SCAN`.
     */
    private fun scannedDataset(
        format: ScanFormat,
        acceptance: AcceptanceSpec? = null,
        findingsStamp: Boolean = true,
        thresholds: FindingsThresholdsSpec = FindingsThresholdsSpec(),
    ) = DemoDataset(
        projects = listOf(
            ProjectSpec(
                name = "scanned",
                description = "Scanned",
                branches = listOf(
                    BranchSpec(
                        name = DemoContent.MAIN,
                        description = "Main",
                        validationStamps = listOf(
                            ValidationStampSpec("SCAN", "Scan", findings = thresholds.takeIf { findingsStamp }),
                        ),
                        builds = listOf(
                            BuildSpec(
                                name = "1",
                                description = "Scanned build",
                                creation = DaysAgo(1),
                                scans = listOf(
                                    ScanSpec(
                                        validationStamp = "SCAN",
                                        format = format,
                                        kind = ScanKind.CODE,
                                        scanner = "codeql",
                                        findings = listOf(
                                            FindingSpec(
                                                externalId = "java/rule",
                                                location = "src/Main.java",
                                                severity = FindingSeverity.LOW,
                                                title = "A rule",
                                                acceptance = acceptance,
                                            ),
                                        ),
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        ),
    )

    @Test
    fun `the demo dashboard shows the findings of the project, and of the release branch where the HIGH is still open`() {
        val target = InMemoryDemoTarget()
        seed(target).run(dataset)
        val widgets = target.dashboards()
            .filterIsInstance<InMemoryDemoTarget.InMemoryDashboard>()
            .single { it.dashboard.uuid == DemoContent.DASHBOARD_UUID }.dashboard.widgets

        val projectWidget = widgets.single { it.uuid == DemoContent.FINDINGS_PROJECT_WIDGET_UUID }
        assertEquals("extension/findings/ProjectFindings", projectWidget.key)
        assertEquals(DemoContent.SECURITY, projectWidget.config.path("project").asString())
        assertTrue(projectWidget.config.path("showBranches").asBoolean())

        val branchWidget = widgets.single { it.uuid == DemoContent.FINDINGS_BRANCH_WIDGET_UUID }
        assertEquals("extension/findings/BranchFindings", branchWidget.key)
        assertEquals(DemoContent.SECURITY, branchWidget.config.path("project").asString())
        assertEquals(DemoContent.SECURITY_RELEASE, branchWidget.config.path("branch").asString())
    }

    private fun InMemoryDemoTarget.buildOf(project: String, branch: String, build: String) =
        (projects().single { it.name == project } as InMemoryDemoTarget.InMemoryProject)
            .branches.single { it.name == branch }
            .builds.single { it.name == build }

    private fun InMemoryDemoTarget.scansOf(project: String, branch: String) =
        (projects().single { it.name == project } as InMemoryDemoTarget.InMemoryProject)
            .branches.single { it.name == branch }
            .builds.flatMap { it.scans }
}
