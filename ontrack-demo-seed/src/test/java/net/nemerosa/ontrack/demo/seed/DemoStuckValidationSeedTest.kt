package net.nemerosa.ontrack.demo.seed

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #2283 - a validation which never reported, on [DemoContent.STUCK_BRANCH] of the sample service: the
 * server finds it stuck, and SILVER, which requires it, blocked. The server computes both; this checks
 * that the dataset gives it every reason to, whenever the demo is looked at after the reset:
 *
 * * the stamp ran on every earlier build of the branch, at least the 5 the server needs to learn a limit;
 * * SILVER requires it, and the latest build has everything else SILVER requires;
 * * the latest build is older than the limit learned from the earlier runs - 1.5 × their p95, at least
 * 15 min - as soon as it is seeded, so that it does not depend on when the demo is opened.
 */
class DemoStuckValidationSeedTest {

    private val clock = Clock.fixed(Instant.parse("2026-09-01T10:15:30Z"), ZoneOffset.UTC)

    private fun seededBranch(): InMemoryDemoTarget.InMemoryBranch =
        InMemoryDemoTarget().also { DemoSeed(it, clock, log = {}).run(DemoContent.dataset(emptyList())) }
            .projects()
            .filterIsInstance<InMemoryDemoTarget.InMemoryProject>()
            .single { it.name == DemoContent.SERVICE }
            .branches.single { it.name == DemoContent.STUCK_BRANCH }

    private val spec: BranchSpec
        get() = DemoContent.dataset(emptyList()).projects
            .single { it.name == DemoContent.SERVICE }
            .branches.single { it.name == DemoContent.STUCK_BRANCH }

    @Test
    fun `the stuck stamp ran on every earlier build, and not on the latest one`() {
        val builds = spec.builds
        val earlier = builds.dropLast(1)
        assertTrue(earlier.size >= 5, "At least 5 earlier builds to learn a limit from")
        earlier.forEach { build ->
            assertTrue(
                build.validations.any { it.validationStamp == DemoContent.INTEGRATION_TESTS },
                "Build ${build.name} ran ${DemoContent.INTEGRATION_TESTS}",
            )
        }
        assertTrue(builds.last().validations.none { it.validationStamp == DemoContent.INTEGRATION_TESTS })
    }

    @Test
    fun `SILVER requires the stuck stamp, and nothing else is missing for it on the latest build`() {
        val silver = spec.promotionLevels.single { it.name == DemoContent.SILVER }.autoPromotion!!
        val pattern = Regex(silver.include)
        fun required(stamp: String) = stamp in silver.validationStamps || pattern.matches(stamp)
        assertTrue(required(DemoContent.INTEGRATION_TESTS))

        val latest = spec.builds.last()
        assertTrue(DemoContent.SILVER !in latest.promotionLevels)
        assertTrue(silver.promotionLevels.all { it in latest.promotionLevels }, "Required promotions granted")
        val others = spec.validationStamps.map { it.name }.filter { required(it) && it != DemoContent.INTEGRATION_TESTS }
        others.forEach { stamp ->
            assertEquals(
                ValidationStatus.PASSED,
                latest.validations.single { it.validationStamp == stamp }.status,
                "$stamp passed on the latest build: SILVER is blocked, not failed",
            )
        }
    }

    @Test
    fun `the latest build is older than the limit learned from the earlier runs`() {
        val branch = seededBranch()
        val now = LocalDateTime.now(clock)
        val earlier = branch.builds.dropLast(1)
        val durations = earlier.map { build ->
            val run = build.validations.filter { it.stamp == DemoContent.INTEGRATION_TESTS }.minOf { it.at }
            Duration.between(build.creation, run).toSeconds()
        }.sorted()
        val p95 = durations[ceil(0.95 * durations.size).toInt() - 1]
        val limitMinutes = maxOf(15L, ceil(1.5 * p95 / 60.0).toLong())
        val age = Duration.between(branch.builds.last().creation, now).toMinutes()
        assertTrue(age > limitMinutes, "Latest build $age min old, limit of $limitMinutes min")
    }

    /**
     * #2293 - [DemoContent.DEPLOY_CHECK], stuck as soon as it is seeded, alerts by mail.
     */
    @Test
    fun `the deployment check alerts by mail when stuck`() {
        val branch = seededBranch()
        assertEquals(
            mapOf(DemoContent.DEPLOY_CHECK to DemoContent.DEPLOY_CHECK_STUCK_ALERT_MAIL),
            branch.stuckAlertMails,
        )
    }

    /**
     * #2292 - [DemoContent.DEPLOY_CHECK] has a timeout, and no earlier run to learn a limit from: started on
     * the latest build longer ago than its timeout, it is stuck by it as soon as it is seeded.
     */
    @Test
    fun `the deployment check is stuck by its timeout, without any history`() {
        val branch = seededBranch()
        val timeout = branch.validationTimeouts.getValue(DemoContent.DEPLOY_CHECK)
        assertEquals(DemoContent.DEPLOY_CHECK_TIMEOUT_MINUTES, timeout)
        assertTrue(
            branch.builds.all { build -> build.validations.none { it.stamp == DemoContent.DEPLOY_CHECK } },
            "No run of ${DemoContent.DEPLOY_CHECK} to learn a limit from",
        )
        val start = branch.builds.last().starts.single { it.first == DemoContent.DEPLOY_CHECK }.second
        val elapsed = Duration.between(start, LocalDateTime.now(clock)).toMinutes()
        assertTrue(elapsed > timeout, "Started $elapsed min ago, timeout of $timeout min")
    }
}
