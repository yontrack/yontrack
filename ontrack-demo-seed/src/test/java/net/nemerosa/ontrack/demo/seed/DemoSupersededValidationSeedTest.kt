package net.nemerosa.ontrack.demo.seed

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * #2294 - an expected validation which ran on a newer build, on [DemoContent.SUPERSEDED_BRANCH] of the sample
 * service. The server finds [DemoContent.SUPERSEDED_BUILD]'s integration tests superseded, and SILVER, which
 * requires them, superseded; this checks that the dataset gives it every reason to, whenever the demo is
 * looked at:
 *
 * * SILVER requires the stamp;
 * * the superseded build has no run of it, and a newer build has one;
 * * the superseded build has everything else SILVER requires, passed - superseded, not failed.
 *
 * The states themselves are computed by the server, and checked by `ValidationExpectationsIT` and
 * `NotGrantedPromotionsGraphQLIT`: the in-memory target computes none.
 */
class DemoSupersededValidationSeedTest {

    private val clock = Clock.fixed(Instant.parse("2026-09-01T10:15:30Z"), ZoneOffset.UTC)

    private val spec: BranchSpec
        get() = DemoContent.dataset(emptyList()).projects
            .single { it.name == DemoContent.SERVICE }
            .branches.single { it.name == DemoContent.SUPERSEDED_BRANCH }

    private fun seededBranch(): InMemoryDemoTarget.InMemoryBranch =
        InMemoryDemoTarget().also { DemoSeed(it, clock, log = {}).run(DemoContent.dataset(emptyList())) }
            .projects()
            .filterIsInstance<InMemoryDemoTarget.InMemoryProject>()
            .single { it.name == DemoContent.SERVICE }
            .branches.single { it.name == DemoContent.SUPERSEDED_BRANCH }

    @Test
    fun `the superseded build has no run of the integration tests, and a newer build has one`() {
        val builds = seededBranch().builds
        fun ran(build: InMemoryDemoTarget.InMemoryBuild) =
            build.validations.any { it.stamp == DemoContent.INTEGRATION_TESTS }
        val superseded = builds.single { it.name == DemoContent.SUPERSEDED_BUILD }
        assertFalse(ran(superseded), "No run on ${superseded.name}")
        assertTrue(builds.dropWhile { it !== superseded }.drop(1).any { ran(it) }, "A newer build has a run")
    }

    @Test
    fun `SILVER requires the integration tests, and nothing else is missing for it on the superseded build`() {
        val silver = spec.promotionLevels.single { it.name == DemoContent.SILVER }.autoPromotion!!
        val pattern = Regex(silver.include)
        fun required(stamp: String) = stamp in silver.validationStamps || pattern.matches(stamp)
        assertTrue(required(DemoContent.INTEGRATION_TESTS))

        val build = spec.builds.single { it.name == DemoContent.SUPERSEDED_BUILD }
        assertTrue(DemoContent.SILVER !in build.promotionLevels)
        assertTrue(silver.promotionLevels.all { it in build.promotionLevels }, "Required promotions granted")
        spec.validationStamps.map { it.name }.filter { required(it) && it != DemoContent.INTEGRATION_TESTS }
            .forEach { stamp ->
                assertEquals(
                    ValidationStatus.PASSED,
                    build.validations.single { it.validationStamp == stamp }.status,
                    "$stamp passed on ${build.name}: SILVER is superseded, not failed",
                )
            }
    }
}
