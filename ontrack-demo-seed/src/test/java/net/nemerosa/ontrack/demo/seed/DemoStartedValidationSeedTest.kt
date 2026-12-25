package net.nemerosa.ontrack.demo.seed

import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #2291 - validations reported as started by their pipelines, on [DemoContent.STUCK_BRANCH] of the sample
 * service: the security scan of the latest build is running, and the failed one of the build before is
 * being re-run. The server computes both; this checks that the dataset gives it every reason to, whenever
 * the demo is looked at after the reset:
 *
 * * the running scan has no run on its build, and fewer than 5 builds ran the scan: no limit, never stuck;
 * * the re-run starts after the failed run of its build, and no newer build has a run of the scan;
 * * neither touches what SILVER requires, so that the stuck story of #2283 is unchanged.
 */
class DemoStartedValidationSeedTest {

    private val clock = Clock.fixed(Instant.parse("2026-09-01T10:15:30Z"), ZoneOffset.UTC)

    private fun seededBranch(): InMemoryDemoTarget.InMemoryBranch =
        InMemoryDemoTarget().also { DemoSeed(it, clock, log = {}).run(DemoContent.dataset(emptyList())) }
            .projects()
            .filterIsInstance<InMemoryDemoTarget.InMemoryProject>()
            .single { it.name == DemoContent.SERVICE }
            .branches.single { it.name == DemoContent.STUCK_BRANCH }

    @Test
    fun `the security scan of the latest build is started, and has no run`() {
        val latest = seededBranch().builds.last()
        // Besides the deployment check, stuck by its timeout (#2292)
        val (_, at, url) = latest.starts.single { it.first == DemoContent.SECURITY_SCAN }
        assertEquals(DemoContent.STARTED_SCAN_URL, url)
        assertTrue(at.isBefore(LocalDateTime.now(clock)))
        assertTrue(latest.validations.none { it.stamp == DemoContent.SECURITY_SCAN })
    }

    @Test
    fun `too few builds ran the security scan to learn a limit, so the running scan is never stuck`() {
        val ran = seededBranch().builds.count { build -> build.validations.any { it.stamp == DemoContent.SECURITY_SCAN } }
        assertTrue(ran < 5, "$ran builds ran ${DemoContent.SECURITY_SCAN}")
    }

    @Test
    fun `the failed security scan of the build before the latest is re-run after its run`() {
        val builds = seededBranch().builds
        val previous = builds[builds.size - 2]
        val run = previous.validations.single { it.stamp == DemoContent.SECURITY_SCAN }
        assertEquals(ValidationStatus.FAILED, run.status)
        val (stamp, at, _) = previous.starts.single()
        assertEquals(DemoContent.SECURITY_SCAN, stamp)
        assertTrue(at.isAfter(run.at), "Re-run started after the run")
    }

    @Test
    fun `SILVER does not require the security scan`() {
        val spec = DemoContent.dataset(emptyList()).projects
            .single { it.name == DemoContent.SERVICE }
            .branches.single { it.name == DemoContent.STUCK_BRANCH }
        val silver = spec.promotionLevels.single { it.name == DemoContent.SILVER }.autoPromotion!!
        assertTrue(DemoContent.SECURITY_SCAN !in silver.validationStamps)
        assertTrue(!Regex(silver.include).matches(DemoContent.SECURITY_SCAN))
    }
}
