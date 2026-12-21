package net.nemerosa.ontrack.kdsl.acceptance.tests.general

import net.nemerosa.ontrack.kdsl.acceptance.tests.AbstractACCDSLTestSupport
import net.nemerosa.ontrack.kdsl.spec.extension.general.ValidationScheduleProperty
import net.nemerosa.ontrack.kdsl.spec.extension.general.validationSchedule
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A validation stamp running again and again against the same build, like a soak test (#2278).
 */
class ACCDSLValidationSchedule : AbstractACCDSLTestSupport() {

    @Test
    fun `Setting, reading and deleting the schedule of a validation stamp`() {
        project {
            branch {
                val vs = validationStamp(name = "soak-test")
                assertNull(vs.validationSchedule)

                vs.validationSchedule = ValidationScheduleProperty(cron = "0 2 * * *", timeZone = "Europe/Brussels")
                assertEquals(ValidationScheduleProperty(cron = "0 2 * * *", timeZone = "Europe/Brussels"), vs.validationSchedule)

                vs.validationSchedule = null
                assertNull(vs.validationSchedule)
            }
        }
    }

    @Test
    fun `Counts of the runs of a continuous validation, by last status`() {
        project {
            branch {
                val vs = validationStamp(name = "soak-test")
                vs.validationSchedule = ValidationScheduleProperty(cron = "*/15 * * * *")
                build {
                    repeat(3) { validate(vs.name, "PASSED") }
                    repeat(2) { validate(vs.name, "WARNING") }
                    validate(vs.name, "FAILED")
                    validate(vs.name, "PASSED")
                    assertEquals(
                        mapOf("PASSED" to 4, "WARNING" to 2, "FAILED" to 1),
                        getValidationRunStatusCounts(vs.name)
                    )
                }
            }
        }
    }
}
