package net.nemerosa.ontrack.demo.seed

import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * An [InMemoryDemoTarget] which also records the order the seed calls it in.
 *
 * The fake records state, and state says nothing about ordering: a build promoted then validated
 * and one validated then promoted leave the same snapshot. On a real instance the two differ, so
 * the order is worth a test of its own.
 */
private class RecordingDemoTarget(
    private val delegate: InMemoryDemoTarget,
    private val record: (String) -> Unit,
) : DemoTarget by delegate {

    override fun createProject(name: String, description: String): DemoProject =
        RecordingProject(delegate.createProject(name, description), record)

    private class RecordingProject(
        private val delegate: DemoProject,
        private val record: (String) -> Unit,
    ) : DemoProject by delegate {
        override fun createBranch(name: String, description: String): DemoBranch =
            RecordingBranch(delegate.createBranch(name, description), record)
    }

    private class RecordingBranch(
        private val delegate: DemoBranch,
        private val record: (String) -> Unit,
    ) : DemoBranch by delegate {
        override fun createBuild(name: String, description: String, creation: LocalDateTime, token: DemoToken?): DemoBuild =
            RecordingBuild(delegate.createBuild(name, description, creation, token), record)
    }

    private class RecordingBuild(
        private val delegate: DemoBuild,
        private val record: (String) -> Unit,
    ) : DemoBuild by delegate {

        override fun promote(promotionLevel: String, description: String, at: LocalDateTime, byPerson: Boolean) {
            record("promote $promotionLevel")
            delegate.promote(promotionLevel, description, at, byPerson)
        }

        override fun validate(
            validationStamp: String,
            status: ValidationStatus,
            description: String,
            at: LocalDateTime,
            byPerson: Boolean,
            data: RunDataSpec?,
        ): DemoValidationRun {
            record("validate $validationStamp")
            return delegate.validate(validationStamp, status, description, at, byPerson, data)
        }
    }
}

class DemoSeedTest {

    private val clock = Clock.fixed(Instant.parse("2026-09-01T10:15:30Z"), ZoneOffset.UTC)

    /**
     * In `git log` order — the newest commit first — because that is what
     * [GitChangelogSource] yields, and the seed has to turn that into a branch which reads
     * the right way round.
     */
    private val changelog = listOf(
        ChangelogEntry("e4f5a6b", "#1680 Report the full version in the running application", LocalDateTime.of(2026, 8, 31, 9, 30)),
        ChangelogEntry("a1b2c3d", "#1664 Drive the demo deployment through the CLI", LocalDateTime.of(2026, 8, 30, 14, 0)),
    )

    private fun seed(target: DemoTarget) = DemoSeed(target, clock, log = {})

    @Test
    fun `running it twice in a row yields the same demo state`() {
        val target = InMemoryDemoTarget()
        val dataset = DemoContent.dataset(changelog)

        seed(target).run(dataset)
        val first = target.snapshot()

        seed(target).run(dataset)
        val second = target.snapshot()

        assertEquals(first, second)
    }

    @Test
    fun `the reset deletes whatever was there before`() {
        val target = InMemoryDemoTarget()
        target.createProject("left-over", "A project a visitor created.")
        target.createEnvironment("left-over-env", 500, "An environment nobody remembers.")

        seed(target).run(DemoContent.dataset(changelog))

        val snapshot = target.snapshot()
        assertTrue("left-over" !in snapshot, "The left-over project is gone")
        assertTrue("left-over-env" !in snapshot, "The left-over environment is gone")
    }

    @Test
    fun `the curated dataset and the changelog project are both created`() {
        val target = InMemoryDemoTarget()

        seed(target).run(DemoContent.dataset(changelog))

        assertEquals(
            listOf(
                DemoContent.LIBRARY,
                DemoContent.SERVICE,
                DemoContent.UI,
                DemoContent.SECURITY,
                DemoContent.VISITS,
                DemoContent.E2E,
                DemoContent.VETS,
                DemoContent.PORTAL,
                DemoContent.SUITE_CORE,
                DemoContent.SUITE_MODULES,
                DemoContent.SUITE,
                DemoContent.AUDIT_TRAIL,
                DemoContent.AUDIT_TRAIL_TAMPERED,
                DemoContent.CHANGELOG,
            ),
            target.projects().map { it.name },
        )
        assertEquals(
            listOf(DemoContent.STAGING, DemoContent.PRODUCTION),
            target.environments().map { it.name },
        )
    }

    @Test
    fun `one build per changelog entry, named after the commit`() {
        val target = InMemoryDemoTarget()

        seed(target).run(DemoContent.dataset(changelog))

        val snapshot = target.snapshot()
        changelog.forEach { entry ->
            assertTrue(
                "build ${entry.id} \"${entry.message}\" at ${entry.time}" in snapshot,
                "Build for commit ${entry.id}",
            )
        }
    }

    /**
     * Yontrack orders the builds of a branch by creation ORDER, newest first — the build
     * created last is the one every view shows first, whatever creation time it carries.
     * `git log` yields the newest commit first, so seeding the entries as they come makes
     * the branch read backwards: the pipeline timeline showed the oldest commit leftmost
     * and the builds table showed it on top (#1647).
     */
    @Test
    fun `the changelog builds are created oldest commit first, so the branch reads newest first`() {
        val target = InMemoryDemoTarget()

        seed(target).run(DemoContent.dataset(changelog))

        val snapshot = target.snapshot()
        val newest = snapshot.indexOf("build ${changelog.first().id} ")
        val oldest = snapshot.indexOf("build ${changelog.last().id} ")
        assertTrue(oldest >= 0 && newest >= 0, "Both commits have a build")
        assertTrue(
            oldest < newest,
            "The oldest commit is created first, so Yontrack shows the newest one first",
        )
    }

    @Test
    fun `an empty changelog still leaves the changelog project standing`() {
        val target = InMemoryDemoTarget()

        seed(target).run(DemoContent.dataset(emptyList()))

        assertTrue(target.projects().any { it.name == DemoContent.CHANGELOG })
    }

    @Test
    fun `build creation times follow the clock, not the wall clock`() {
        val target = InMemoryDemoTarget()

        seed(target).run(DemoContent.dataset(changelog))

        // The most recent curated build is one day old, at 09:00.
        assertTrue(
            "at 2026-08-31T09:00" in target.snapshot(),
            "A build dated one day before the fixed clock",
        )
    }

    /**
     * A build promoted in two hours' time reads as a defect in Yontrack rather than in the dataset,
     * and it is what a naive hour-per-rung produces for the newest build of the demo: `DaysAgo(0)`
     * is a time of DAY, so every reset running before it - and before the rungs stacked on top of
     * it - dated the whole ladder in the future.
     */
    @Test
    fun `nothing of the demo is dated after the reset which created it`() {
        val target = InMemoryDemoTarget()
        // Early enough in the day that the curated dataset's own hour is still ahead of it, which
        // is the case this exists to catch
        val now = LocalDateTime.of(2026, 9, 1, 6, 30)
        val early = Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC)
        DemoSeed(target, early, log = {}).run(DemoContent.dataset(changelog))

        target.projects().forEach { project ->
            (project as InMemoryDemoTarget.InMemoryProject).branches.forEach { branch ->
                branch.builds.forEach { build ->
                    assertTrue(
                        !build.creation.isAfter(now),
                        "Build ${build.name} of ${project.name}/${branch.name} is created in the future",
                    )
                    build.promotions.forEach { (promotion, time) ->
                        assertTrue(
                            !time.isAfter(now),
                            "Promotion $promotion of build ${build.name} is dated in the future",
                        )
                        assertTrue(
                            !time.isBefore(build.creation),
                            "Promotion $promotion of build ${build.name} is dated before the build",
                        )
                    }
                    // A validation grants the promotions it is named by, so it is dated inside the
                    // same window as they are and, on top of that, before the first of them: a
                    // stamp reading as having run after the promotion it granted is what #1718 is.
                    val firstPromotion = build.promotions.minOfOrNull { it.second }
                    // A scan is a validation, and is bound the same way
                    build.scans.forEach { scan ->
                        val stamp = scan.spec.validationStamp
                        assertTrue(!scan.at.isAfter(now), "Scan $stamp of build ${build.name} is dated in the future")
                        assertTrue(!scan.at.isBefore(build.creation), "Scan $stamp of build ${build.name} is dated before the build")
                        if (firstPromotion != null) {
                            assertTrue(
                                !scan.at.isAfter(firstPromotion),
                                "Scan $stamp of build ${build.name} is dated after the first promotion of the build",
                            )
                        }
                    }
                    // A test run too, and the flaky build's retry above all: it is the latest of them
                    build.testRuns.forEach { run ->
                        val stamp = run.run.validationStamp
                        assertTrue(!run.at.isAfter(now), "Test run $stamp of build ${build.name} is dated in the future")
                        assertTrue(!run.at.isBefore(build.creation), "Test run $stamp of build ${build.name} is dated before the build")
                        if (firstPromotion != null) {
                            assertTrue(
                                !run.at.isAfter(firstPromotion),
                                "Test run $stamp of build ${build.name} is dated after the first promotion of the build",
                            )
                        }
                    }
                    build.validations.forEach { validation ->
                        assertTrue(
                            !validation.at.isAfter(now),
                            "Validation ${validation.stamp} of build ${build.name} is dated in the future",
                        )
                        assertTrue(
                            !validation.at.isBefore(build.creation),
                            "Validation ${validation.stamp} of build ${build.name} is dated before the build",
                        )
                        // Except a stamp with a schedule (#2278): a soak test runs again and again
                        // after the build is deployed, so after its promotions - it grants none
                        if (firstPromotion != null && validation.stamp !in branch.validationSchedules) {
                            assertTrue(
                                !validation.at.isAfter(firstPromotion),
                                "Validation ${validation.stamp} of build ${build.name} is dated " +
                                        "after the first promotion of the build",
                            )
                        }
                    }
                }
            }
        }
        // The backdated deployments: the server refuses one in the future, and one before its build
        target.environments().flatMap { (it as InMemoryDemoTarget.InMemoryEnvironment).slots }.forEach { slot ->
            slot.deployments.forEach { deployment ->
                val times = deployment.times ?: return@forEach
                val where = "The deployment of ${deployment.build.name} on ${slot.environment.name}/${slot.project.name}"
                assertTrue(!times.end.isAfter(now), "$where ends in the future")
                assertTrue(!times.start.isBefore(deployment.build.creation), "$where starts before its build")
            }
        }
    }

    @Test
    fun `the demo dashboard is reset like everything else`() {
        val target = InMemoryDemoTarget()
        target.saveDashboard(DemoDashboard("some-uuid", "A visitor's dashboard", emptyList()))

        seed(target).run(DemoContent.dataset(changelog))

        assertEquals(listOf("Yontrack demo", "Configurable widgets"), target.dashboards().map { it.name })
    }

    /**
     * The seed deletes before it creates, so a dataset the server would reject must be
     * caught before anything is gone. `release/1.3` — an illegal Yontrack entity name — is
     * the case that motivated this: it was found half-way through a real reset.
     */
    @Test
    fun `an invalid dataset is refused before anything is deleted`() {
        val target = InMemoryDemoTarget()
        seed(target).run(DemoContent.dataset(changelog))
        val before = target.snapshot()

        val error = assertFailsWith<IllegalArgumentException> {
            seed(target).run(
                DemoDataset(
                    projects = listOf(
                        ProjectSpec(
                            name = "one",
                            description = "",
                            branches = listOf(BranchSpec(name = "release/1.3", description = "")),
                        ),
                    ),
                )
            )
        }

        assertTrue("release/1.3" in error.message.orEmpty())
        assertEquals(before, target.snapshot(), "The demo is untouched")
    }

    @Test
    fun `a dataset pointing at a build it never creates is refused`() {
        val error = assertFailsWith<IllegalArgumentException> {
            seed(InMemoryDemoTarget()).run(
                DemoDataset(
                    projects = listOf(
                        ProjectSpec(
                            name = "one",
                            description = "",
                            branches = listOf(
                                BranchSpec(
                                    name = "main",
                                    description = "",
                                    builds = listOf(
                                        BuildSpec(
                                            name = "1",
                                            description = "",
                                            creation = BuildCreation.DaysAgo(1),
                                            links = listOf(BuildRef("other", "main", "1")),
                                        ),
                                    ),
                                ),
                            ),
                        ),
                    ),
                )
            )
        }
        assertTrue("never creates" in error.message.orEmpty())
    }

    @Test
    fun `a build promoted to a level its branch does not declare is refused`() {
        val error = assertFailsWith<IllegalArgumentException> {
            seed(InMemoryDemoTarget()).run(
                DemoDataset(
                    projects = listOf(
                        ProjectSpec(
                            name = "one",
                            description = "",
                            branches = listOf(
                                BranchSpec(
                                    name = "main",
                                    description = "",
                                    builds = listOf(
                                        BuildSpec(
                                            name = "1",
                                            description = "",
                                            creation = BuildCreation.DaysAgo(1),
                                            promotionLevels = listOf("BRONZE"),
                                        ),
                                    ),
                                ),
                            ),
                        ),
                    ),
                )
            )
        }
        assertTrue("BRONZE" in error.message.orEmpty())
    }

    /**
     * The delivery map's slot half has nothing to show without admission rules: they are what
     * joins a slot to a promotion level and to another slot. This pins the demo's own story so
     * that an edit which quietly drops it fails here rather than on the demo.
     */
    @Test
    fun `the demo slots carry the admission rules the delivery map reads`() {
        val target = InMemoryDemoTarget()
        seed(target).run(DemoContent.dataset(changelog))
        val snapshot = target.snapshot()

        assertTrue("rule silver promotion" in snapshot, "Staging admits SILVER builds")
        assertTrue("rule gold promotion" in snapshot, "Production admits GOLD builds")
        assertTrue("rule staging environment" in snapshot, "Production requires staging")
        assertTrue("rule mainOnly branchPattern" in snapshot, "Production takes main only")
    }

    /**
     * The promotion half of the delivery map has nothing to draw without these two properties: the
     * dependencies give it its *requires* edges between promotion levels, and auto promotion gives
     * it its *unlocks* edges and every validation stamp checkpoint it has. This pins the demo's own
     * story so that an edit which quietly drops it fails here rather than on the demo.
     */
    @Test
    fun `the demo carries the promotion properties the delivery map reads`() {
        val target = InMemoryDemoTarget()
        seed(target).run(DemoContent.dataset(changelog))

        // Read off the fake server rather than out of the dataset: what is under test is that the
        // seed APPLIES them, in a pass late enough for every name they use to resolve.
        val branch = (target.projects().single { it.name == DemoContent.SERVICE } as InMemoryDemoTarget.InMemoryProject)
            .branches.single { it.name == DemoContent.MAIN }

        assertEquals(listOf(DemoContent.SILVER), branch.promotionDependencies[DemoContent.GOLD])
        assertEquals(
            AutoPromotionSpec(
                validationStamps = listOf(DemoContent.BUILD),
                promotionLevels = listOf(DemoContent.BRONZE),
                include = DemoContent.TESTS_PATTERN,
            ),
            branch.autoPromotions[DemoContent.SILVER],
            "SILVER is granted by BRONZE, by BUILD, and by the stamps matching the pattern",
        )
    }

    /**
     * The map's third source of a *requires*, which is the easiest of the three to lose in an edit:
     * it names nothing, so nothing in the dataset points at it and no other assertion notices when
     * it goes. It lives on [DemoContent.LIBRARY] precisely because the pair it constrains carries
     * nothing else, which is also what makes a silent loss invisible on the demo itself.
     */
    @Test
    fun `the demo carries the previous promotion condition the delivery map reads`() {
        val target = InMemoryDemoTarget()
        seed(target).run(DemoContent.dataset(changelog))

        val branch = (target.projects().single { it.name == DemoContent.LIBRARY } as InMemoryDemoTarget.InMemoryProject)
            .branches.single { it.name == DemoContent.MAIN }

        assertEquals(
            setOf(DemoContent.SILVER),
            branch.previousPromotionRequired,
            "SILVER cannot be granted before BRONZE, and nothing on SILVER names BRONZE to say so",
        )
        assertEquals(
            DemoContent.BRONZE,
            branch.previousPromotionLevel(DemoContent.SILVER),
            "The condition reads the branch's promotion level order, so the order is the configuration",
        )
        assertNull(
            branch.autoPromotions[DemoContent.SILVER],
            "An auto promotion from BRONZE would suppress the very edge this exists to show (ADR 0010)",
        )
    }

    /**
     * The pattern is the only thing that produces an AGGREGATE checkpoint on the map, and it is the
     * easiest half of the auto promotion to lose in an edit - the demo would still draw edges, just
     * not that one. Pinned against the stamp names it has to select, and against the one it must
     * not: a stamp outside every edge is what shows that the map draws only what takes part in one.
     */
    @Test
    fun `the demo pattern selects the test stamps and leaves the security scan out`() {
        val autoPromotion = DemoContent.dataset(changelog).projects
            .single { it.name == DemoContent.SERVICE }
            .branches.first()
            .promotionLevels.single { it.name == DemoContent.SILVER }
            .autoPromotion

        assertNotNull(autoPromotion)
        assertEquals(
            listOf(DemoContent.UNIT_TESTS, DemoContent.INTEGRATION_TESTS),
            listOf(DemoContent.UNIT_TESTS, DemoContent.INTEGRATION_TESTS, DemoContent.SECURITY_SCAN)
                .filter { autoPromotionSelectsStamp(it, autoPromotion) },
        )
    }

    /**
     * *Arriving is not the same as succeeding* is the delivery map's central subtlety, and only a
     * validation stamp can show it: a promotion level names a build which WAS promoted, a slot one
     * which WAS deployed, and only a stamp names a build which got there and failed.
     *
     * The demo has to carry one, or the documentation explains a reading nothing on screen shows.
     * A checkpoint's build is the LATEST one to have run that stamp, which is what makes this
     * fragile in an edit: adding a greener build after the failing one takes the reading away
     * without touching anything that looks related.
     */
    @Test
    fun `the demo shows a validation stamp whose latest build arrived and failed`() {
        val failing = DemoContent.dataset(changelog).projects.flatMap { project ->
            project.branches.flatMap { branch ->
                // On the map at all: a stamp is drawn only when some auto promotion of the branch
                // names it or matches it
                val onTheMap = branch.promotionLevels
                    .mapNotNull { it.autoPromotion }
                    .flatMap { auto ->
                        branch.validationStamps.map { it.name }.filter { autoPromotionSelectsStamp(it, auto) }
                    }
                    .toSet()
                onTheMap.mapNotNull { stamp ->
                    // Builds are declared oldest first, so the last one to have run the stamp is
                    // the build its checkpoint names
                    val latest = branch.builds.lastOrNull { build ->
                        build.validations.any { it.validationStamp == stamp }
                    }
                    val run = latest?.validations?.last { it.validationStamp == stamp }
                    if (run != null && !validationStatusPasses(run.status, branch.stamp(stamp))) {
                        "${project.name}/${branch.name} ${latest.name} $stamp"
                    } else {
                        null
                    }
                }
            }
        }

        assertTrue(
            failing.isNotEmpty(),
            "At least one validation stamp of the demo is drawn showing a build which arrived and failed",
        )
    }

    /**
     * Auto promotion must reproduce the promotions the dataset declares rather than add any: a
     * promotion nobody wrote down would be stamped with the time of the reset instead of the
     * build's own, and the counts the pipeline view shows would stop matching the dataset.
     *
     * The fake server does not fire auto promotions, so this checks the dataset's own consistency -
     * that every build satisfying the rule is already declared as promoted by it.
     *
     * A stamp is passed by its last run, whichever way the dataset posts it: a validation with a
     * status, a test run - failed by one failed test - or a scan, whose status the findings give (#1982).
     */
    @Test
    fun `no build of the demo would be auto promoted beyond what the dataset declares`() {
        DemoContent.dataset(changelog).projects.forEach { project ->
            project.branches.forEach { branch ->
                val passed = { build: BuildSpec, stamp: String ->
                    val validation = build.validations.lastOrNull { it.validationStamp == stamp }
                    val testRun = build.tests.lastOrNull { it.validationStamp == stamp }
                    val scan = build.scans.lastOrNull { it.validationStamp == stamp }
                    when {
                        validation != null -> validationStatusPasses(validation.status, branch.stamp(stamp))
                        testRun != null -> testRun.failed == 0
                        scan != null -> scan.status(branch.stamp(stamp)?.findings!!) == ValidationStatus.PASSED
                        else -> false
                    }
                }
                branch.promotionLevels.forEach { promotionLevel ->
                    val autoPromotion = promotionLevel.autoPromotion ?: return@forEach
                    // A validation on promotion stamp is granted by the server when the links are
                    // created, after the build is seeded: the promotion it completes is the server's
                    // to grant, and a dataset declaring it would grant it by hand first - see
                    // `the demo shows a build auto promoted on the promotions of the builds it uses`
                    if (branch.validationStamps.any { it.onPromotion != null && autoPromotionSelectsStamp(it.name, autoPromotion) }) {
                        return@forEach
                    }
                    branch.builds.forEach { build ->
                        val satisfied =
                            branch.validationStamps
                                .map { it.name }
                                .filter { autoPromotionSelectsStamp(it, autoPromotion) }
                                .all { passed(build, it) } &&
                                    autoPromotion.promotionLevels.all { it in build.promotionLevels }
                        if (satisfied) {
                            assertTrue(
                                promotionLevel.name in build.promotionLevels,
                                "Build ${build.name} of ${project.name}/${branch.name} satisfies the " +
                                        "auto promotion of ${promotionLevel.name} and must declare it",
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * #2101 - the demo shows a consumer whose SILVER requires the SILVER of the builds it uses: one
     * build uses two SILVER builds, and is granted both stamps and SILVER by the server; the other
     * uses a service build which never reached SILVER. Neither declares SILVER, which is the server's
     * to grant.
     */
    @Test
    fun `the demo shows a build auto promoted on the promotions of the builds it uses`() {
        val projects = DemoContent.dataset(changelog).projects
        val promoted = { ref: BuildRef, promotion: String ->
            projects.first { it.name == ref.project }
                .branches.first { it.name == ref.branch }
                .builds.first { it.name == ref.build }
                .promotionLevels.contains(promotion)
        }
        val branch = projects.first { it.name == DemoContent.PORTAL }.branches.first { it.name == DemoContent.MAIN }
        val onPromotionStamps = branch.validationStamps.mapNotNull { stamp -> stamp.onPromotion?.let { stamp.name to it } }
        assertEquals(
            setOf(DemoContent.LIBRARY_SILVER, DemoContent.SERVICE_SILVER),
            onPromotionStamps.map { it.first }.toSet(),
        )
        val silver = branch.promotionLevels.first { it.name == DemoContent.SILVER }
        onPromotionStamps.forEach { (stamp, _) ->
            assertTrue(stamp in silver.autoPromotion!!.validationStamps, "SILVER requires $stamp")
        }
        // Stamps granted by the links of each build
        val granted = branch.builds.associate { build ->
            build.name to onPromotionStamps.filter { (_, config) ->
                build.links.any { it.project == config.project && promoted(it, config.promotion) }
            }.map { it.first }.toSet()
        }
        assertEquals(
            mapOf(
                "21" to setOf(DemoContent.LIBRARY_SILVER),
                "22" to setOf(DemoContent.LIBRARY_SILVER, DemoContent.SERVICE_SILVER),
            ),
            granted,
        )
        branch.builds.forEach { build ->
            assertFalse(DemoContent.SILVER in build.promotionLevels, "Build ${build.name} leaves SILVER to the server")
        }
    }

    /**
     * #1943 - the demo shows a build which a CHML stamp's WARNING did not hold back: the auto
     * promotion reads that WARNING as passed, and the build carries the promotion. Pinned because
     * nothing else in the dataset would notice the stamp losing its opt-in, or the build its warning.
     */
    @Test
    fun `the demo shows a build auto promoted over a WARNING its CHML stamp accepts`() {
        val shown = DemoContent.dataset(changelog).projects.flatMap { project ->
            project.branches.flatMap { branch ->
                branch.promotionLevels.mapNotNull { it.autoPromotion?.let { auto -> it.name to auto } }
                    .flatMap { (promotionLevel, auto) ->
                        branch.builds.filter { build ->
                            promotionLevel in build.promotionLevels &&
                                    build.validations.any { run ->
                                        run.status == ValidationStatus.WARNING &&
                                                autoPromotionSelectsStamp(run.validationStamp, auto) &&
                                                validationStatusPasses(run.status, branch.stamp(run.validationStamp))
                                    }
                        }.map { "${project.name}/${branch.name} ${it.name} $promotionLevel" }
                    }
            }
        }
        assertTrue(shown.isNotEmpty(), "At least one build of the demo is auto promoted over an accepted WARNING")
    }

    @Test
    fun `a WARNING passes the auto promotion only on a CHML stamp which opts in`() {
        val plain = ValidationStampSpec("SCAN", "")
        val strict = plain.copy(chml = CHMLSpec(CHML.CRITICAL, 1, CHML.HIGH, 1))
        val tolerant = plain.copy(chml = strict.chml!!.copy(warningPassesAutoPromotion = true))
        assertTrue(validationStatusPasses(ValidationStatus.PASSED, plain))
        assertTrue(validationStatusPasses(ValidationStatus.PASSED, tolerant))
        assertFalse(validationStatusPasses(ValidationStatus.WARNING, null))
        assertFalse(validationStatusPasses(ValidationStatus.WARNING, plain))
        assertFalse(validationStatusPasses(ValidationStatus.WARNING, strict))
        assertTrue(validationStatusPasses(ValidationStatus.WARNING, tolerant))
        assertFalse(validationStatusPasses(ValidationStatus.FAILED, tolerant))
    }

    private fun BranchSpec.stamp(name: String): ValidationStampSpec? =
        validationStamps.firstOrNull { it.name == name }

    @Test
    fun `a promotion depending on a level the branch does not declare is caught before anything is deleted`() {
        val error = assertFailsWith<IllegalArgumentException> {
            seed(InMemoryDemoTarget()).run(
                datasetWithPromotionLevels(PromotionLevelSpec("GOLD", "", dependsOn = listOf("SILVER")))
            )
        }
        assertTrue("requires SILVER" in error.message.orEmpty(), error.message.orEmpty())
    }

    @Test
    fun `a promotion depending on itself is caught before anything is deleted`() {
        val error = assertFailsWith<IllegalArgumentException> {
            seed(InMemoryDemoTarget()).run(
                datasetWithPromotionLevels(PromotionLevelSpec("GOLD", "", dependsOn = listOf("GOLD")))
            )
        }
        assertTrue("requires itself" in error.message.orEmpty(), error.message.orEmpty())
    }

    @Test
    fun `an auto promotion naming a stamp the branch does not declare is caught before anything is deleted`() {
        val error = assertFailsWith<IllegalArgumentException> {
            seed(InMemoryDemoTarget()).run(
                datasetWithPromotionLevels(
                    PromotionLevelSpec(
                        "GOLD", "",
                        autoPromotion = AutoPromotionSpec(validationStamps = listOf("SMOKE")),
                    )
                )
            )
        }
        assertTrue("auto promoted by SMOKE" in error.message.orEmpty(), error.message.orEmpty())
    }

    @Test
    fun `a validation on promotion stamp naming an unknown promotion is caught before anything is deleted`() {
        val error = assertFailsWith<IllegalArgumentException> {
            seed(InMemoryDemoTarget()).run(
                datasetWithPromotionLevels(
                    PromotionLevelSpec("SILVER", ""),
                    validationStamps = listOf(
                        ValidationStampSpec("ONE.GOLD", "", onPromotion = OnPromotionSpec(project = "one", promotion = "GOLD")),
                        ValidationStampSpec("OTHER.SILVER", "", onPromotion = OnPromotionSpec(project = "other", promotion = "SILVER")),
                    ),
                )
            )
        }
        val message = error.message.orEmpty()
        assertTrue("the GOLD promotion of one, which none of its branches declares" in message, message)
        assertTrue("a promotion of other, which the dataset never creates" in message, message)
    }

    /**
     * A pattern selecting nothing draws no aggregate checkpoint AND grants the promotion the moment
     * anything else it names is satisfied: it reads as configuration and behaves as none. The
     * product accepts it - it is what #1705 is about - but curated content must not carry one.
     */
    @Test
    fun `an auto promotion pattern matching no stamp of the branch is caught before anything is deleted`() {
        val error = assertFailsWith<IllegalArgumentException> {
            seed(InMemoryDemoTarget()).run(
                datasetWithPromotionLevels(
                    PromotionLevelSpec("GOLD", "", autoPromotion = AutoPromotionSpec(include = ".*SMOKE")),
                    validationStamps = listOf(ValidationStampSpec("BUILD", "")),
                )
            )
        }
        assertTrue("selects none of the branch" in error.message.orEmpty(), error.message.orEmpty())
    }

    /**
     * The server refuses the promotion as it is created, so a build promoted to GOLD before the
     * SILVER it depends on is refused even though it ends up carrying both. Caught from the dataset
     * rather than discovered half-way through a reset that has already deleted the demo.
     */
    @Test
    fun `a build promoted before the promotion it depends on is caught before anything is deleted`() {
        val error = assertFailsWith<IllegalArgumentException> {
            seed(InMemoryDemoTarget()).run(
                datasetWithPromotionLevels(
                    PromotionLevelSpec("SILVER", ""),
                    PromotionLevelSpec("GOLD", "", dependsOn = listOf("SILVER")),
                    builds = listOf(
                        BuildSpec(
                            name = "1",
                            description = "",
                            creation = BuildCreation.DaysAgo(1),
                            promotionLevels = listOf("GOLD", "SILVER"),
                        ),
                    ),
                )
            )
        }
        assertTrue("promoted to GOLD before SILVER" in error.message.orEmpty(), error.message.orEmpty())
    }

    /**
     * The exact ladder, on a build with room for it: the validations take the lower steps and the
     * promotions climb on top of them, an hour apart. Pinned rather than left to the invariant test
     * because "before the first promotion" is satisfied by a run dated at the build's creation too,
     * and a run stamped at the same instant as the build it belongs to reads no better than one
     * stamped at the reset.
     */
    @Test
    fun `validations are dated an hour apart, below the promotions of the same build`() {
        val target = InMemoryDemoTarget()
        seed(target).run(
            datasetWithPromotionLevels(
                PromotionLevelSpec("SILVER", ""),
                PromotionLevelSpec("GOLD", ""),
                validationStamps = listOf(
                    ValidationStampSpec("BUILD", ""),
                    ValidationStampSpec("TESTS", ""),
                ),
                builds = listOf(
                    BuildSpec(
                        name = "1",
                        description = "",
                        // Two days back, so the four steps of the ladder all get their full hour
                        creation = BuildCreation.DaysAgo(2),
                        promotionLevels = listOf("SILVER", "GOLD"),
                        validations = listOf(
                            ValidationSpec("BUILD", ValidationStatus.PASSED),
                            ValidationSpec("TESTS", ValidationStatus.PASSED),
                        ),
                    ),
                ),
            )
        )

        val build = (target.projects().single() as InMemoryDemoTarget.InMemoryProject)
            .branches.single().builds.single()
        assertEquals(
            listOf(
                "BUILD" to build.creation.plusHours(1),
                "TESTS" to build.creation.plusHours(2),
            ),
            build.validations.map { it.stamp to it.at },
        )
        assertEquals(
            listOf(
                "SILVER" to build.creation.plusHours(3),
                "GOLD" to build.creation.plusHours(4),
            ),
            build.promotions,
        )
    }

    /**
     * On a branch with an auto promotion, the promotions are created BEFORE the validations however
     * the times read, because `AutoPromotionEventListener` promotes a build as soon as a run
     * completes the set a level names and stamps that promotion with the time of the call. Seeding
     * the runs first would hand the demo a second promotion on the same level, dated at the reset —
     * which is the reading #1718 exists to remove.
     */
    @Test
    fun `a build of a branch with an auto promotion is promoted before its validations are recorded`() {
        val calls = mutableListOf<String>()
        val target = RecordingDemoTarget(InMemoryDemoTarget(), calls::add)
        seed(target).run(
            datasetWithPromotionLevels(
                PromotionLevelSpec("SILVER", "", autoPromotion = AutoPromotionSpec(validationStamps = listOf("BUILD"))),
                validationStamps = listOf(ValidationStampSpec("BUILD", "")),
                builds = listOf(
                    BuildSpec(
                        name = "1",
                        description = "",
                        creation = BuildCreation.DaysAgo(1),
                        promotionLevels = listOf("SILVER"),
                        validations = listOf(ValidationSpec("BUILD", ValidationStatus.PASSED)),
                    ),
                ),
            )
        )

        assertEquals(listOf("promote SILVER", "validate BUILD"), calls)
    }

    /**
     * Everywhere else, a build is validated then promoted, as a pipeline does it: the trail of a
     * build records its changes in the order they are made (#1970), and one reading "promoted to
     * GOLD, then validated" is the wrong story.
     */
    @Test
    fun `a build of a branch without auto promotion is validated before it is promoted`() {
        val calls = mutableListOf<String>()
        val target = RecordingDemoTarget(InMemoryDemoTarget(), calls::add)
        seed(target).run(
            datasetWithPromotionLevels(
                PromotionLevelSpec("SILVER", ""),
                validationStamps = listOf(ValidationStampSpec("BUILD", "")),
                builds = listOf(
                    BuildSpec(
                        name = "1",
                        description = "",
                        creation = BuildCreation.DaysAgo(1),
                        promotionLevels = listOf("SILVER"),
                        validations = listOf(ValidationSpec("BUILD", ValidationStatus.PASSED)),
                    ),
                ),
            )
        )

        assertEquals(listOf("validate BUILD", "promote SILVER"), calls)
    }

    private fun datasetWithPromotionLevels(
        vararg promotionLevels: PromotionLevelSpec,
        validationStamps: List<ValidationStampSpec> = emptyList(),
        builds: List<BuildSpec> = emptyList(),
    ) = DemoDataset(
        projects = listOf(
            ProjectSpec(
                name = "one",
                description = "",
                branches = listOf(
                    BranchSpec(
                        name = "main",
                        description = "",
                        promotionLevels = promotionLevels.toList(),
                        validationStamps = validationStamps,
                        builds = builds,
                    ),
                ),
            ),
        ),
    )

    /**
     * The demo's one deliberately broken configuration, which the delivery map draws as two
     * unresolved checkpoints (#1705). Both halves of it are easy to "fix" by accident - giving
     * the UI a GOLD promotion level, or a staging slot - and either would quietly take away the
     * thing the map exists to show.
     */
    @Test
    fun `the demo keeps the UI production slot pointing at things which do not exist`() {
        val dataset = DemoContent.dataset(changelog)

        val ui = dataset.projects.single { it.name == DemoContent.UI }
        assertTrue(
            ui.branches.none { branch -> branch.promotionLevels.any { it.name == DemoContent.GOLD } },
            "The UI declares no GOLD promotion level, so its production slot asks for one in vain",
        )
        assertTrue(
            dataset.environments.single { it.name == DemoContent.STAGING }
                .slots.none { it.project == DemoContent.UI },
            "The UI has no staging slot, so its production slot requires a deployment which cannot happen",
        )

        val slot = dataset.environments.single { it.name == DemoContent.PRODUCTION }
            .slots.single { it.project == DemoContent.UI }
        assertEquals(
            listOf(DemoContent.GOLD, DemoContent.STAGING),
            slot.admissionRules.map { it.config["promotion"] ?: it.config["environmentName"] },
            "The two rules still name what they cannot find",
        )
    }

    /**
     * What the matrix home (#1791) has to show and what nothing in the demo showed before it: a
     * project with more than one qualifier, a slot which has never been deployed, and a slot which
     * is *behind* the one upstream of it. One pair of `canary` slots carries all three.
     */
    @Test
    fun `the demo has a canary qualifier, never deployed, behind the slot upstream of it`() {
        val target = InMemoryDemoTarget()
        seed(target).run(DemoContent.dataset(changelog))

        val canary = target.environments()
            .flatMap { (it as InMemoryDemoTarget.InMemoryEnvironment).slots }
            .filter { it.qualifier == DemoContent.CANARY_QUALIFIER }
            .associateBy { it.environment.name }

        assertEquals(
            setOf(DemoContent.STAGING, DemoContent.PRODUCTION),
            canary.keys,
            "The canary qualifier exists in both environments, which is what gives it a graph",
        )
        assertTrue(
            canary.values.all { it.project.name == DemoContent.SERVICE },
            "One project has two qualifiers, so the matrix has one project row to nest under",
        )

        // Never deployed: the only slot of the dataset where a cell reads that. What the cell
        // reads is `lastDeployedPipeline`, so the blocked candidate parked on this slot (#1792)
        // leaves it intact - it is HELD builds which have to be empty, not deployments.
        assertTrue(
            canary.getValue(DemoContent.PRODUCTION).heldBuilds.isEmpty(),
            "Nothing has ever gone out to the production canary",
        )

        // ...and behind, because the slot upstream of it holds something newer than nothing.
        assertEquals(
            "107",
            canary.getValue(DemoContent.STAGING).heldBuilds.last().name,
            "The staging canary holds the head of main, which the production canary is behind",
        )
    }

    /**
     * The demo's answer to "show me why a deployment is stuck" (#1792). Before it, every check of
     * every slot in the dataset either passed or belonged to the deliberately broken [UI] slot,
     * whose builds are not even eligible - so "What's blocking" had nothing but green ticks to
     * draw anywhere.
     *
     * The three things it must not disturb are asserted beside it, because each is a reading the
     * matrix takes from this very slot.
     */
    @Test
    fun `the demo leaves one blocked candidate, so What's blocking has a failing check to show`() {
        val target = InMemoryDemoTarget()
        seed(target).run(DemoContent.dataset(changelog))

        val slot = target.environments()
            .flatMap { (it as InMemoryDemoTarget.InMemoryEnvironment).slots }
            .single {
                it.environment.name == DemoContent.PRODUCTION &&
                        it.project.name == DemoContent.SERVICE &&
                        it.qualifier == DemoContent.CANARY_QUALIFIER
            }

        val candidates = slot.deployments.filter { it.stopAt == DeploymentStop.CANDIDATE }
        assertEquals(1, candidates.size, "Exactly one deployment is left as a candidate")
        assertEquals("104", candidates.single().build.name)

        // What makes it blocked rather than merely waiting: a rule which asks a person.
        assertTrue(
            slot.admissionRules.any { it.ruleId == SlotAdmissionRules.MANUAL },
            "The slot carries a manual approval, which is the check with an Answer on it",
        )

        // ...and what it must not take away from the matrix.
        assertTrue(
            slot.heldBuilds.isEmpty(),
            "The slot still HOLDS nothing, so its cell still reads Never deployed",
        )
        val stagingCanary = target.environments()
            .flatMap { (it as InMemoryDemoTarget.InMemoryEnvironment).slots }
            .single {
                it.environment.name == DemoContent.STAGING &&
                        it.qualifier == DemoContent.CANARY_QUALIFIER
            }
        assertEquals(
            "107",
            stagingCanary.heldBuilds.last().name,
            "The candidate is OLDER than what the slot upstream holds, so this one still reads behind",
        )
    }

    /**
     * The canary slots are an addition *beside* the demo's existing story, not a change to it. Every
     * reading the rest of the demo depends on is taken from the default qualifier, so this pins that
     * the two histories do not touch.
     */
    @Test
    fun `the canary slots leave the default qualifier's history alone`() {
        val target = InMemoryDemoTarget()
        seed(target).run(DemoContent.dataset(changelog))

        val defaults = target.environments()
            .flatMap { (it as InMemoryDemoTarget.InMemoryEnvironment).slots }
            .filter { it.project.name == DemoContent.SERVICE && it.qualifier == "" }
            .associateBy { it.environment.name }

        assertEquals("89", defaults.getValue(DemoContent.STAGING).heldBuilds.last().name)
        assertEquals("104", defaults.getValue(DemoContent.PRODUCTION).heldBuilds.last().name)
        assertEquals(
            1,
            defaults.getValue(DemoContent.STAGING).deployments.count { it.stopAt == DeploymentStop.RUNNING },
            "The one running deployment is still the one on the default staging slot",
        )
    }

    /**
     * The one thing the demo's slot story hangs on, and the one an edit is most likely to
     * break: production holds a build of `main`, staging a build of the maintenance branch, so
     * the delivery map of `main` has a slot naming another branch's build to draw.
     */
    @Test
    fun `the demo leaves staging holding a maintenance build and production a main one`() {
        val target = InMemoryDemoTarget()
        seed(target).run(DemoContent.dataset(changelog))

        val slots = target.environments()
            .flatMap { (it as InMemoryDemoTarget.InMemoryEnvironment).slots }
            // The default qualifier: [SERVICE] also has a `canary` slot in both environments, and
            // its history is deliberately a different one.
            .filter { it.project.name == DemoContent.SERVICE && it.qualifier == "" }
            .associateBy { it.environment.name }

        // What the slot HOLDS, which is its last DONE deployment: staging also carries a
        // deployment left running on purpose (below), and the slot is not holding that one.
        assertEquals("89", slots.getValue(DemoContent.STAGING).heldBuilds.last().name)
        assertEquals(
            DemoContent.MAINTENANCE,
            slots.getValue(DemoContent.STAGING).heldBuilds.last().branch.name,
        )
        assertEquals("104", slots.getValue(DemoContent.PRODUCTION).heldBuilds.last().name)
        assertEquals(
            DemoContent.MAIN,
            slots.getValue(DemoContent.PRODUCTION).heldBuilds.last().branch.name,
        )
    }

    /**
     * The demo's own answer to "show me the feature you just shipped" for #1736: a deployment
     * a person can still complete or cancel. Without it the dataset has nothing in a state
     * where either action is possible at all.
     *
     * The three things it must not disturb are asserted beside it, because each is what a
     * different part of the demo reads: staging keeps holding the maintenance build, the
     * running one is the LAST pipeline on its slot - "only the last pipeline can be deployed"
     * - and it is a build staging's own admission rule admits.
     */
    @Test
    fun `the demo leaves one deployment running, so completing or cancelling one can be tried`() {
        val target = InMemoryDemoTarget()
        seed(target).run(DemoContent.dataset(changelog))

        val staging = target.environments()
            .flatMap { (it as InMemoryDemoTarget.InMemoryEnvironment).slots }
            .single {
                it.environment.name == DemoContent.STAGING &&
                        it.project.name == DemoContent.SERVICE &&
                        it.qualifier == ""
            }

        val running = staging.deployments.filter { it.stopAt == DeploymentStop.RUNNING }
        assertEquals(1, running.size, "Exactly one deployment is left running")
        assertEquals("107", running.single().build.name)
        assertEquals(
            staging.deployments.last(),
            running.single(),
            "It is the last pipeline on the slot, so it is the one which can be completed",
        )
        assertEquals(
            "89",
            staging.heldBuilds.last().name,
            "Staging still HOLDS the maintenance build, so nothing else in the demo moves",
        )
        assertTrue(
            running.single().build.promotions.any { it.first == DemoContent.SILVER },
            "It carries SILVER, staging's only admission rule, so it legitimately got that far",
        )
    }

    @Test
    fun `a deployment of a build the slot would refuse is caught before anything is deleted`() {
        // Not a theoretical case: the promotion and environment rules of the demo's own slots
        // make the ORDER of its deployments load-bearing
        val error = assertFailsWith<IllegalArgumentException> {
            seed(InMemoryDemoTarget()).run(
                DemoDataset(
                    projects = listOf(
                        ProjectSpec(
                            name = "one",
                            description = "",
                            branches = listOf(
                                BranchSpec(
                                    name = "main",
                                    description = "",
                                    promotionLevels = listOf(PromotionLevelSpec("GOLD", "")),
                                    builds = listOf(
                                        BuildSpec(name = "1", description = "", creation = BuildCreation.DaysAgo(1)),
                                    ),
                                ),
                            ),
                        ),
                    ),
                    environments = listOf(
                        EnvironmentSpec(
                            name = "production",
                            order = 100,
                            description = "",
                            slots = listOf(
                                SlotSpec(
                                    project = "one",
                                    description = "",
                                    admissionRules = listOf(
                                        SlotAdmissionRuleSpec("gold", "promotion", mapOf("promotion" to "GOLD")),
                                    ),
                                ),
                            ),
                        ),
                    ),
                    deployments = listOf(
                        DeploymentSpec("production", BuildRef("one", "main", "1")),
                    ),
                )
            )
        }
        assertTrue("promoted to GOLD" in error.message.orEmpty(), error.message.orEmpty())
    }

    /**
     * The same rule, enforced on the whole dataset rather than only on the changelog: a
     * branch whose builds are declared newest first reads backwards in every view.
     */
    @Test
    fun `a branch whose builds are declared newest first is refused`() {
        val error = assertFailsWith<IllegalArgumentException> {
            seed(InMemoryDemoTarget()).run(
                DemoDataset(
                    projects = listOf(
                        ProjectSpec(
                            name = "one",
                            description = "",
                            branches = listOf(
                                BranchSpec(
                                    name = "main",
                                    description = "",
                                    builds = listOf(
                                        BuildSpec(name = "2", description = "", creation = BuildCreation.DaysAgo(1)),
                                        BuildSpec(name = "1", description = "", creation = BuildCreation.DaysAgo(5)),
                                    ),
                                ),
                            ),
                        ),
                    ),
                )
            )
        }
        assertTrue("oldest first" in error.message.orEmpty(), error.message.orEmpty())
    }

    @Test
    fun `the demo user is left with favourites, so the mobile home is not blank`() {
        // The mobile home screen is the user's favourites and nothing else, so a demo
        // seeded without any opens blank on a phone - which reads as a broken app rather
        // than as an empty list (#1720).
        val target = InMemoryDemoTarget()

        seed(target).run(DemoContent.dataset(changelog))

        val snapshot = target.snapshot()
        assertTrue("favourite" in snapshot, "Something is marked as a favourite")
        assertTrue(
            target.projects().filterIsInstance<InMemoryDemoTarget.InMemoryProject>().any { it.favourite },
            "At least one project is a favourite",
        )
        assertTrue(
            target.projects().filterIsInstance<InMemoryDemoTarget.InMemoryProject>()
                .flatMap { it.branches }.any { it.favourite },
            "At least one branch is a favourite",
        )
    }

    @Test
    fun `a favourite is marked on the entity the dataset names`() {
        val target = InMemoryDemoTarget()

        seed(target).run(
            DemoDataset(
                projects = listOf(
                    ProjectSpec(
                        name = "starred",
                        description = "",
                        favourite = true,
                        branches = listOf(BranchSpec(name = "main", description = "", favourite = true)),
                    ),
                    ProjectSpec(
                        name = "plain",
                        description = "",
                        branches = listOf(BranchSpec(name = "main", description = "")),
                    ),
                ),
            )
        )

        val projects = target.projects().filterIsInstance<InMemoryDemoTarget.InMemoryProject>()
        assertEquals(
            listOf("starred" to true, "plain" to false),
            projects.map { it.name to it.favourite },
        )
        assertEquals(
            listOf(true, false),
            projects.map { project -> project.branches.single().favourite },
        )
    }

    @Test
    fun `the demo projects carry labels`() {
        // Labels are the demo of the whole labels UI initiative: the admin page, the chips
        // on a project and in the project lists, and the label filter all read what the
        // seed puts here, so a demo with no label shows none of them.
        val target = InMemoryDemoTarget()

        seed(target).run(DemoContent.dataset(changelog))

        val projects = target.projects().filterIsInstance<InMemoryDemoTarget.InMemoryProject>()
        assertTrue(
            projects.all { it.labels.isNotEmpty() },
            "Every demo project carries at least one label",
        )
        // Two categories rather than one: the chips only read as `category:name` where more
        // than one category is on screen, and filtering on two labels at once is an AND.
        val categories = target.labels()
            .filterIsInstance<InMemoryDemoTarget.InMemoryLabel>()
            .mapNotNull { it.spec.category }
            .distinct()
        assertTrue(categories.size >= 2, "The demo shows labels of more than one category")
    }

    @Test
    fun `labels are attached to the projects the dataset names`() {
        val target = InMemoryDemoTarget()

        seed(target).run(
            DemoDataset(
                labels = listOf(
                    LabelSpec(category = "team", name = "platform", description = "", color = "#FF0000"),
                    LabelSpec(category = null, name = "legacy", description = "", color = "#00FF00"),
                ),
                projects = listOf(
                    ProjectSpec(
                        name = "labelled",
                        description = "",
                        labels = listOf("team:platform", "legacy"),
                        branches = listOf(BranchSpec(name = "main", description = "")),
                    ),
                    ProjectSpec(
                        name = "plain",
                        description = "",
                        branches = listOf(BranchSpec(name = "main", description = "")),
                    ),
                ),
            )
        )

        val projects = target.projects().filterIsInstance<InMemoryDemoTarget.InMemoryProject>()
        assertEquals(
            listOf(
                "labelled" to listOf("team:platform", "legacy"),
                "plain" to emptyList(),
            ),
            projects.map { it.name to it.labels },
        )
    }

    @Test
    fun `the reset deletes the labels that were there before`() {
        // Labels are global: they outlive the projects the reset deletes, the way
        // dashboards and mock SCM repositories do, so the reset has to delete them itself.
        val target = InMemoryDemoTarget()
        target.createLabel(
            LabelSpec(category = "left-over", name = "label", description = "", color = "#123456")
        )

        seed(target).run(DemoContent.dataset(changelog))

        assertTrue(
            target.labels().none { it.display == "left-over:label" },
            "The left-over label is gone",
        )
    }

    @Test
    fun `a project cannot carry a label the dataset never declares`() {
        val error = assertFailsWith<IllegalArgumentException> {
            seed(InMemoryDemoTarget()).run(
                DemoDataset(
                    projects = listOf(
                        ProjectSpec(
                            name = "p",
                            description = "",
                            labels = listOf("team:ghost"),
                            branches = listOf(BranchSpec(name = "main", description = "")),
                        ),
                    ),
                )
            )
        }
        assertTrue("team:ghost" in error.message.orEmpty(), error.message.orEmpty())
        assertTrue("never creates" in error.message.orEmpty(), error.message.orEmpty())
    }

    @Test
    fun `a label Yontrack would refuse is a problem before anything is deleted`() {
        val error = assertFailsWith<IllegalArgumentException> {
            seed(InMemoryDemoTarget()).run(
                DemoDataset(
                    labels = listOf(
                        LabelSpec(category = "not a category", name = "ok", description = "", color = "#FF0000"),
                        LabelSpec(category = "team", name = "not a name", description = "", color = "#FF0000"),
                        LabelSpec(category = "team", name = "colourless", description = "", color = "red"),
                    ),
                    projects = emptyList(),
                )
            )
        }
        val message = error.message.orEmpty()
        assertTrue("not a category" in message, message)
        assertTrue("not a name" in message, message)
        assertTrue("red" in message, message)
    }

    @Test
    fun `two labels cannot share the same display`() {
        val error = assertFailsWith<IllegalArgumentException> {
            seed(InMemoryDemoTarget()).run(
                DemoDataset(
                    labels = listOf(
                        LabelSpec(category = "team", name = "platform", description = "", color = "#FF0000"),
                        LabelSpec(category = "team", name = "platform", description = "Again", color = "#00FF00"),
                    ),
                    projects = emptyList(),
                )
            )
        }
        assertTrue("team:platform" in error.message.orEmpty(), error.message.orEmpty())
    }

    @Test
    fun `a project cannot carry the same label twice`() {
        val error = assertFailsWith<IllegalArgumentException> {
            seed(InMemoryDemoTarget()).run(
                DemoDataset(
                    labels = listOf(
                        LabelSpec(category = "team", name = "platform", description = "", color = "#FF0000"),
                    ),
                    projects = listOf(
                        ProjectSpec(
                            name = "p",
                            description = "",
                            labels = listOf("team:platform", "team:platform"),
                            branches = listOf(BranchSpec(name = "main", description = "")),
                        ),
                    ),
                )
            )
        }
        assertTrue("twice" in error.message.orEmpty(), error.message.orEmpty())
    }

    @Test
    fun `every problem is reported at once, not one reset at a time`() {
        val error = assertFailsWith<IllegalArgumentException> {
            seed(InMemoryDemoTarget()).run(
                DemoDataset(
                    projects = listOf(
                        ProjectSpec(
                            name = "not a name",
                            description = "",
                            branches = listOf(BranchSpec(name = "release/1.3", description = "")),
                        ),
                    ),
                )
            )
        }
        assertTrue("not a name" in error.message.orEmpty())
        assertTrue("release/1.3" in error.message.orEmpty())
    }
}
