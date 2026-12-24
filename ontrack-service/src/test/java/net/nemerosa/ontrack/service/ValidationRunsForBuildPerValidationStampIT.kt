package net.nemerosa.ontrack.service

import net.nemerosa.ontrack.extension.api.support.TestValidationData
import net.nemerosa.ontrack.extension.api.support.TestValidationDataType
import net.nemerosa.ontrack.it.AbstractDSLTestSupport
import net.nemerosa.ontrack.it.AsAdminTest
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.ValidationRun
import net.nemerosa.ontrack.model.structure.ValidationRunData
import net.nemerosa.ontrack.model.structure.ValidationRunStatus
import net.nemerosa.ontrack.model.structure.ValidationRunStatusID
import net.nemerosa.ontrack.model.structure.ValidationStamp
import net.nemerosa.ontrack.model.structure.config
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The runs of all the validation stamps of a build, loaded in one go (#2285), are the same as the
 * ones loaded stamp by stamp.
 */
@AsAdminTest
class ValidationRunsForBuildPerValidationStampIT : AbstractDSLTestSupport() {

    @Autowired
    private lateinit var testValidationDataType: TestValidationDataType

    @Test
    fun `Same runs as stamp by stamp, for several sizes and offsets`() {
        project {
            branch {
                val vsa = validationStamp("VSA")
                val vsb = validationStamp("VSB", testValidationDataType.config(null))
                val vsc = validationStamp("VSC")
                val vsNone = validationStamp("VSNone")
                val stamps = listOf(vsa, vsb, vsc, vsNone)
                build {
                    // Several runs for VSA, with a history of statuses
                    validate(vsa, ValidationRunStatusID.STATUS_FAILED)
                        .validationStatus(ValidationRunStatusID.STATUS_INVESTIGATING, "Looking")
                        .validationStatus(ValidationRunStatusID.STATUS_EXPLAINED, "Flaky")
                    validate(vsa, ValidationRunStatusID.STATUS_PASSED)
                    validate(vsa, ValidationRunStatusID.STATUS_FAILED)
                    // Runs with data for VSB
                    validateWithData(
                        validationStamp = vsb,
                        validationDataTypeId = testValidationDataType.descriptor.id,
                        validationRunData = TestValidationData(1, 2, 3),
                    )
                    validateWithData(
                        validationStamp = vsb,
                        validationDataTypeId = testValidationDataType.descriptor.id,
                        validationRunData = TestValidationData(0, 0, 0),
                    )
                    // One run for VSC
                    validate(vsc, ValidationRunStatusID.STATUS_PASSED)

                    // Another build, whose runs must not be mixed in
                    branch.build {
                        validate(vsa, ValidationRunStatusID.STATUS_PASSED)
                        validate(vsc, ValidationRunStatusID.STATUS_FAILED)
                    }

                    listOf(0 to 1, 0 to 2, 0 to 10, 1 to 1, 1 to 10, 5 to 10, 1 to Int.MAX_VALUE).forEach { (offset, size) ->
                        assertSameAsStampByStamp(this, stamps, offset, size)
                    }
                }
            }
        }
    }

    @Test
    fun `Restricted to the given validation stamps`() {
        project {
            branch {
                val vsa = validationStamp("VSA")
                val vsb = validationStamp("VSB")
                build {
                    validate(vsa)
                    validate(vsb)
                    val runs = structureService.getValidationRunsForBuildPerValidationStamp(
                        build = this,
                        validationStamps = listOf(vsb),
                        offset = 0,
                        count = 10,
                    )
                    assertEquals(setOf(vsb.id()), runs.keys)
                }
            }
        }
    }

    @Test
    fun `Negative offset rejected`() {
        project {
            branch {
                val vs = validationStamp()
                build {
                    validate(vs)
                    assertFailsWith<IllegalArgumentException> {
                        structureService.getValidationRunsForBuildPerValidationStamp(
                            build = this,
                            validationStamps = listOf(vs),
                            offset = -1,
                            count = 10,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `No validation stamp, no run`() {
        project {
            branch {
                val vs = validationStamp()
                build {
                    validate(vs)
                    val runs = structureService.getValidationRunsForBuildPerValidationStamp(
                        build = this,
                        validationStamps = emptyList(),
                        offset = 0,
                        count = 10,
                    )
                    assertTrue(runs.isEmpty())
                }
            }
        }
    }

    private fun assertSameAsStampByStamp(build: Build, stamps: List<ValidationStamp>, offset: Int, size: Int) {
        val batched = structureService.getValidationRunsForBuildPerValidationStamp(
            build = build,
            validationStamps = stamps,
            offset = offset,
            count = size,
        )
        stamps.forEach { stamp ->
            val expected = structureService.getValidationRunsForBuildAndValidationStamp(
                build = build,
                validationStamp = stamp,
                offset = offset,
                count = size,
            )
            assertEquals(
                expected.map { it.comparable() },
                (batched[stamp.id()] ?: emptyList()).map { it.comparable() },
                "Runs of ${stamp.name} for offset = $offset and size = $size",
            )
        }
    }

    /**
     * [ValidationRunStatus] and [ValidationRunData] have no equality of their own: the run is compared
     * with its statuses and data as values.
     */
    private fun ValidationRun.comparable() = listOf(
        listOf(id, build, validationStamp, runOrder, data?.descriptor?.id, data?.data),
        validationRunStatuses.map { status ->
            listOf(status.id, status.signature, status.statusID.id, status.description)
        },
    )
}
