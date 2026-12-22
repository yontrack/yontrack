package net.nemerosa.ontrack.demo.seed

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The shared build filters of the demo, which the "Changes since" menu of a selected build offers
 * (#2281).
 */
class DemoBuildFiltersSeedTest {

    private val clock = Clock.fixed(Instant.parse("2026-09-01T10:15:30Z"), ZoneOffset.UTC)

    @Test
    fun `a branch shares its build filters`() {
        val target = InMemoryDemoTarget()
        val dataset = DemoDataset(
            projects = listOf(
                ProjectSpec(
                    name = "one",
                    description = "",
                    branches = listOf(
                        BranchSpec(
                            name = "main",
                            description = "",
                            buildFilters = listOf(BuildFilterSpec("Releases", mapOf("withDisplayName" to "^1"))),
                        ),
                    ),
                ),
            ),
        )
        DemoSeed(target, clock, log = {}).run(dataset)
        val snapshot = target.snapshot()
        assertTrue("    build filter Releases {withDisplayName=^1}" in snapshot, snapshot)
    }

    @Test
    fun `the main branch of the service offers its releases, skipping a release candidate`() {
        val service = DemoContent.dataset(emptyList()).projects.first { it.name == "petclinic" }
        val main = service.branches.first { it.name == "main" }
        val releases = assertNotNull(main.buildFilters.firstOrNull { it.name == "Releases" })
        val pattern = Regex(releases.data["withDisplayName"] as String)
        val names = main.builds.map { it.release }
        // From 107, the previous build is a release candidate, and the last release is 105
        assertEquals("1.4.6-rc.1", names[names.size - 2])
        assertEquals(
            "1.4.4",
            names.dropLast(1).filterNotNull().last { pattern.containsMatchIn(it) },
        )
    }
}
