package net.nemerosa.ontrack.graphql

import net.nemerosa.ontrack.it.AsAdminTest
import net.nemerosa.ontrack.model.structure.ValidationRunStatusID
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * Counts of the validation runs of a build per validation stamp and last status (#2278).
 */
@AsAdminTest
class BuildValidationRunStatusCountsQLIT : AbstractQLKTITSupport() {

    @Test
    fun `Run status counts per validation stamp, by last status`() {
        project {
            branch {
                val soak = validationStamp("soak")
                val once = validationStamp("once")
                validationStamp("never")
                build {
                    repeat(3) { validate(soak, ValidationRunStatusID.STATUS_PASSED) }
                    repeat(2) { validate(soak, ValidationRunStatusID.STATUS_WARNING) }
                    validate(soak, ValidationRunStatusID.STATUS_FAILED)
                    // A failure which was then fixed counts by its last status
                    validate(soak, ValidationRunStatusID.STATUS_FAILED)
                        .validationStatus(ValidationRunStatusID.STATUS_FIXED, "Fixed")
                    validate(once, ValidationRunStatusID.STATUS_FAILED)
                    // Another build, which must not be counted
                    branch.build {
                        validate(soak, ValidationRunStatusID.STATUS_FAILED)
                    }
                    run(
                        """{
                            build(id: $id) {
                                validations(size: 1) {
                                    validationStamp { name }
                                    runStatusCounts {
                                        statusID { id }
                                        count
                                    }
                                }
                            }
                        }"""
                    ) { data ->
                        val counts = data.path("build").path("validations").associate { validation ->
                            validation.path("validationStamp").path("name").asText() to
                                    validation.path("runStatusCounts").associate { count ->
                                        count.path("statusID").path("id").asText() to count.path("count").asInt()
                                    }
                        }
                        assertEquals(
                            mapOf(
                                "soak" to mapOf("PASSED" to 3, "WARNING" to 2, "FAILED" to 1, "FIXED" to 1),
                                "once" to mapOf("FAILED" to 1),
                                "never" to emptyMap(),
                            ),
                            counts
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `Run status counts with a filter on the validation stamp`() {
        project {
            branch {
                val soak = validationStamp("soak")
                val once = validationStamp("once")
                build {
                    validate(soak, ValidationRunStatusID.STATUS_PASSED)
                    validate(soak, ValidationRunStatusID.STATUS_WARNING)
                    validate(once, ValidationRunStatusID.STATUS_FAILED)
                    run(
                        """{
                            build(id: $id) {
                                validations(validationStamp: "soak") {
                                    runStatusCounts {
                                        statusID { id }
                                        count
                                    }
                                }
                            }
                        }"""
                    ) { data ->
                        val counts = data.path("build").path("validations").first().path("runStatusCounts")
                            .associate { count ->
                                count.path("statusID").path("id").asText() to count.path("count").asInt()
                            }
                        assertEquals(mapOf("PASSED" to 1, "WARNING" to 1), counts)
                    }
                }
            }
        }
    }
}
