package net.nemerosa.ontrack.graphql

import net.nemerosa.ontrack.it.AsAdminTest
import net.nemerosa.ontrack.model.structure.ValidationRunStatusID
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * Summary of the validation statuses of a build, for the quick filters of the build page (#2307).
 */
@AsAdminTest
class BuildValidationStatusSummaryGraphQLIT : AbstractQLKTITSupport() {

    @Test
    fun `Counts by last status and stamps not run`() {
        project {
            branch {
                val build = validationStamp("build")
                val unit = validationStamp("unit")
                val sonar = validationStamp("sonar")
                val deploy = validationStamp("deploy")
                validationStamp("perf")
                validationStamp("security")
                build {
                    validate(build, ValidationRunStatusID.STATUS_PASSED)
                    validate(unit, ValidationRunStatusID.STATUS_PASSED)
                    // Moved from FAILED to FIXED: only the last status counts
                    validate(sonar, ValidationRunStatusID.STATUS_FAILED)
                        .validationStatus(ValidationRunStatusID.STATUS_FIXED, "Fixed")
                    validate(deploy, ValidationRunStatusID.STATUS_WARNING)
                    // Another build, which must not be counted
                    branch.build {
                        validate(build, ValidationRunStatusID.STATUS_FAILED)
                    }
                    run(
                        """{
                            build(id: $id) {
                                validationStatusSummary {
                                    statuses {
                                        statusID { id name passed }
                                        count
                                    }
                                    notRunCount
                                }
                            }
                        }"""
                    ) { data ->
                        val summary = data.path("build").path("validationStatusSummary")
                        val counts = summary.path("statuses").associate {
                            it.path("statusID").path("id").asText() to it.path("count").asInt()
                        }
                        assertEquals(
                            mapOf("PASSED" to 2, "FIXED" to 1, "WARNING" to 1),
                            counts
                        )
                        assertEquals(2, summary.path("notRunCount").asInt())
                    }
                }
            }
        }
    }

    @Test
    fun `Build without any validation stamp nor run`() {
        project {
            branch {
                build {
                    run(
                        """{
                            build(id: $id) {
                                validationStatusSummary {
                                    statuses { statusID { id } count }
                                    notRunCount
                                }
                            }
                        }"""
                    ) { data ->
                        val summary = data.path("build").path("validationStatusSummary")
                        assertEquals(0, summary.path("statuses").size())
                        assertEquals(0, summary.path("notRunCount").asInt())
                    }
                }
            }
        }
    }

    @Test
    fun `Build without any run counts all the stamps of the branch as not run`() {
        project {
            branch {
                validationStamp("build")
                validationStamp("unit")
                build {
                    run(
                        """{
                            build(id: $id) {
                                validationStatusSummary {
                                    statuses { statusID { id } count }
                                    notRunCount
                                }
                            }
                        }"""
                    ) { data ->
                        val summary = data.path("build").path("validationStatusSummary")
                        assertEquals(0, summary.path("statuses").size())
                        assertEquals(2, summary.path("notRunCount").asInt())
                    }
                }
            }
        }
    }

    @Test
    fun `Counts are consistent with the paginated runs filtered on status`() {
        project {
            branch {
                val soak = validationStamp("soak")
                val unit = validationStamp("unit")
                val sonar = validationStamp("sonar")
                validationStamp("never")
                build {
                    // Several runs for the same stamp: each run counts
                    repeat(2) { validate(soak, ValidationRunStatusID.STATUS_PASSED) }
                    validate(soak, ValidationRunStatusID.STATUS_FAILED)
                    validate(unit, ValidationRunStatusID.STATUS_FAILED)
                    validate(unit, ValidationRunStatusID.STATUS_WARNING)
                        .validationStatus(ValidationRunStatusID.STATUS_INVESTIGATING, "Looking")
                    validate(sonar, ValidationRunStatusID.STATUS_FAILED)
                        .validationStatus(ValidationRunStatusID.STATUS_DEFECTIVE, "Defective")
                    val counts = run(
                        """{
                            build(id: $id) {
                                validationStatusSummary {
                                    statuses { statusID { id } count }
                                }
                            }
                        }"""
                    ).path("build").path("validationStatusSummary").path("statuses").associate {
                        it.path("statusID").path("id").asText() to it.path("count").asInt()
                    }
                    assertEquals(mapOf("PASSED" to 2, "FAILED" to 2, "INVESTIGATING" to 1, "DEFECTIVE" to 1), counts)
                    counts.forEach { (status, count) ->
                        val totalSize = run(
                            """{
                                build(id: $id) {
                                    validationRunsPaginated(statuses: ["$status"]) {
                                        pageInfo { totalSize }
                                    }
                                }
                            }"""
                        ).path("build").path("validationRunsPaginated").path("pageInfo").path("totalSize").asInt()
                        assertEquals(count, totalSize, "Count for $status")
                    }
                }
            }
        }
    }

    /**
     * Summary of the build, restricted by the given filter on the validation stamp name.
     */
    private fun summary(buildId: Int, filter: String?): Pair<Map<String, Int>, Int> {
        val summary = run(
            """query(${'$'}filter: String) {
                build(id: $buildId) {
                    validationStatusSummary(validationStampFilter: ${'$'}filter) {
                        statuses { statusID { id } count }
                        notRunCount
                    }
                }
            }""",
            mapOf("filter" to filter)
        ).path("build").path("validationStatusSummary")
        return summary.path("statuses").associate {
            it.path("statusID").path("id").asText() to it.path("count").asInt()
        } to summary.path("notRunCount").asInt()
    }

    /**
     * Names of the stamps of the runs of the build, restricted by the given filters, and the total size.
     */
    private fun runs(
        buildId: Int,
        filter: String?,
        statuses: List<String>? = null,
        validationStamp: String? = null,
    ): Pair<List<String>, Int> {
        val page = run(
            """query(${'$'}filter: String, ${'$'}statuses: [String], ${'$'}validationStamp: String) {
                build(id: $buildId) {
                    validationRunsPaginated(
                        validationStampFilter: ${'$'}filter,
                        statuses: ${'$'}statuses,
                        validationStamp: ${'$'}validationStamp,
                        size: 50,
                    ) {
                        pageInfo { totalSize }
                        pageItems { validationStamp { name } }
                    }
                }
            }""",
            mapOf("filter" to filter, "statuses" to statuses, "validationStamp" to validationStamp)
        ).path("build").path("validationRunsPaginated")
        val names = mutableListOf<String>()
        page.path("pageItems").forEach { item -> names += item.path("validationStamp").path("name").asText() }
        val totalSize: Int = page.path("pageInfo").path("totalSize").asInt()
        return names.sorted() to totalSize
    }

    @Test
    fun `Filter on the validation stamp name, partial and ignoring case`() {
        project {
            branch {
                val unit = validationStamp("unit-tests")
                val integration = validationStamp("Integration-Tests")
                val sonar = validationStamp("sonar")
                validationStamp("perf-tests")
                validationStamp("security")
                build {
                    validate(unit, ValidationRunStatusID.STATUS_PASSED)
                    validate(integration, ValidationRunStatusID.STATUS_FAILED)
                    validate(integration, ValidationRunStatusID.STATUS_PASSED)
                    validate(sonar, ValidationRunStatusID.STATUS_FAILED)
                    val buildId = id()

                    // Partial, case-insensitive match: unit-tests, Integration-Tests, perf-tests (not run)
                    assertEquals(mapOf("PASSED" to 2, "FAILED" to 1) to 1, summary(buildId, "TEST"))
                    assertEquals(
                        listOf("Integration-Tests", "Integration-Tests", "unit-tests") to 3,
                        runs(buildId, "TEST")
                    )

                    // Blank or null means no filter
                    assertEquals(mapOf("PASSED" to 2, "FAILED" to 2) to 2, summary(buildId, null))
                    assertEquals(mapOf("PASSED" to 2, "FAILED" to 2) to 2, summary(buildId, "  "))
                    assertEquals(4, runs(buildId, null).second)
                    assertEquals(4, runs(buildId, "").second)

                    // Combined with the statuses
                    assertEquals(listOf("Integration-Tests") to 1, runs(buildId, "tests", listOf("FAILED")))

                    // Combined with the validation stamp
                    assertEquals(
                        listOf("Integration-Tests", "Integration-Tests") to 2,
                        runs(buildId, "integ", validationStamp = "Integration-Tests")
                    )
                    assertEquals(emptyList<String>() to 0, runs(buildId, "sonar", validationStamp = "Integration-Tests"))

                    // No match
                    assertEquals(emptyMap<String, Int>() to 0, summary(buildId, "nothing"))
                    assertEquals(emptyList<String>() to 0, runs(buildId, "nothing"))
                    assertEquals(emptyList<String>() to 0, runs(buildId, "nothing", listOf("PASSED")))
                }
            }
        }
    }

    @Test
    fun `Filtered counts are consistent with the filtered paginated runs`() {
        project {
            branch {
                val unit = validationStamp("unit-tests")
                val integration = validationStamp("Integration-Tests")
                val sonar = validationStamp("sonar")
                build {
                    repeat(2) { validate(unit, ValidationRunStatusID.STATUS_PASSED) }
                    validate(unit, ValidationRunStatusID.STATUS_WARNING)
                    validate(integration, ValidationRunStatusID.STATUS_FAILED)
                        .validationStatus(ValidationRunStatusID.STATUS_INVESTIGATING, "Looking")
                    validate(sonar, ValidationRunStatusID.STATUS_FAILED)
                    val buildId = id()
                    listOf("Tests", "sonar", "u", "nothing").forEach { filter ->
                        val (counts, _) = summary(buildId, filter)
                        counts.forEach { (status, count) ->
                            assertEquals(
                                count,
                                runs(buildId, filter, listOf(status)).second,
                                "Count for $status with filter $filter"
                            )
                        }
                        assertEquals(runs(buildId, filter).second, counts.values.sum(), "Total with filter $filter")
                    }
                }
            }
        }
    }
}
