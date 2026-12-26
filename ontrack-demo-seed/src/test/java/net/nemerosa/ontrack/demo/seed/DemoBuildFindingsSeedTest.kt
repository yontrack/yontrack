package net.nemerosa.ontrack.demo.seed

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The findings of a build (#2299): two consecutive builds of [DemoContent.MAIN] of
 * [DemoContent.SECURITY] scanned by two `security-findings` stamps sharing one finding, the later
 * build introducing a new one. The two stamps name two components (#2302), `backend` and `frontend`.
 */
class DemoBuildFindingsSeedTest {

    private val dataset = DemoContent.dataset(emptyList())

    private val main = dataset.projects.single { it.name == DemoContent.SECURITY }
        .branches.single { it.name == DemoContent.MAIN }

    private fun build(name: String) = main.builds.single { it.name == name }

    /** Keys of the findings reported by the scans of a build on a stamp: scanner, external ID, location. */
    private fun BuildSpec.keys(stamp: String): Set<Triple<String, String, String>> =
        scans.filter { it.validationStamp == stamp }
            .flatMap { scan -> scan.findings.map { Triple(scan.scanner, it.externalId, it.location) } }
            .toSet()

    private fun BuildSpec.keys(): Set<Triple<String, String, String>> =
        scans.flatMap { scan -> scan.findings.map { Triple(scan.scanner, it.externalId, it.location) } }.toSet()

    @Test
    fun `the image stamp is a security-findings stamp of main`() {
        val stamp = main.validationStamps.single { it.name == DemoContent.SECURITY_IMAGE }
        assertTrue(stamp.findings != null, "The image stamp collects findings")
    }

    @Test
    fun `build 313 has a finding reported by both the dependency and the image scans`() {
        val build = build("313")
        val shared = build.keys(DemoContent.SECURITY_DEPENDENCIES) intersect build.keys(DemoContent.SECURITY_IMAGE)
        assertEquals(setOf(DemoContent.CVE_ACCEPTED), shared.map { it.second }.toSet())
    }

    @Test
    fun `the finding shared by the dependency and the image scans of build 313 is seen by two components`() {
        val build = build("313")
        val components = build.scans
            .filter { scan -> scan.findings.any { it.externalId == DemoContent.CVE_ACCEPTED } }
            .map { it.component }
            .toSet()
        assertEquals(setOf(DemoContent.SECURITY_BACKEND, DemoContent.SECURITY_FRONTEND), components)
    }

    @Test
    fun `build 313 introduces a finding its previous build 312 did not report`() {
        val previous = build("312")
        val build = build("313")
        assertEquals(main.builds.indexOf(previous) + 1, main.builds.indexOf(build), "312 and 313 are consecutive")
        val new = build.keys() - previous.keys()
        assertTrue(new.any { it.second == DemoContent.CVE_REOPENED }, "CVE_REOPENED is new in 313")
    }
}
