package net.nemerosa.ontrack.demo.seed

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #2284 - performance tests which only run in the nightly job, on the latest build of
 * [DemoContent.NIGHTLY_BRANCH] of the sample service. The server finds the builds the job skipped
 * superseded; this checks that the dataset gives it every reason to, whenever the demo is looked at:
 *
 * * the stamp is scheduled on the latest build of the branch;
 * * the latest build has its run - neither scheduled nor late, which would depend on the time;
 * * older builds without a run are followed by a build with one: superseded.
 */
class DemoScheduledValidationSeedTest {

    private val clock = Clock.fixed(Instant.parse("2026-09-01T10:15:30Z"), ZoneOffset.UTC)

    private fun seededBranch(): InMemoryDemoTarget.InMemoryBranch =
        InMemoryDemoTarget().also { DemoSeed(it, clock, log = {}).run(DemoContent.dataset(emptyList())) }
            .projects()
            .filterIsInstance<InMemoryDemoTarget.InMemoryProject>()
            .single { it.name == DemoContent.SERVICE }
            .branches.single { it.name == DemoContent.NIGHTLY_BRANCH }

    @Test
    fun `the nightly stamp is scheduled on the latest build`() {
        val branch = seededBranch()
        assertEquals("0 2 * * *", branch.validationSchedules[DemoContent.NIGHTLY_PERF])
        assertTrue(DemoContent.NIGHTLY_PERF in branch.latestBuildSchedules)
    }

    @Test
    fun `the latest build has its run, and the builds the job skipped are superseded`() {
        val builds = seededBranch().builds
        fun ran(build: InMemoryDemoTarget.InMemoryBuild) = build.validations.any { it.stamp == DemoContent.NIGHTLY_PERF }
        assertTrue(ran(builds.last()), "The latest build has its run")
        val skipped = builds.dropLast(1).filterNot { ran(it) }
        assertTrue(skipped.isNotEmpty(), "Some builds were skipped by the nightly job")
        skipped.forEach { build ->
            assertTrue(
                builds.dropWhile { it !== build }.drop(1).any { ran(it) },
                "Build ${build.name} is followed by a build with a run",
            )
        }
    }

    @Test
    fun `no promotion requires the nightly stamp`() {
        val spec = DemoContent.dataset(emptyList()).projects
            .single { it.name == DemoContent.SERVICE }
            .branches.single { it.name == DemoContent.NIGHTLY_BRANCH }
        assertTrue(spec.promotionLevels.all { it.autoPromotion == null })
    }
}
