package net.nemerosa.ontrack.kdsl.acceptance.tests.general

import net.nemerosa.ontrack.kdsl.acceptance.tests.AbstractACCDSLTestSupport
import net.nemerosa.ontrack.kdsl.spec.extension.general.validationExpectations
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A pipeline reports a validation as started, before its result (#2291).
 */
class ACCDSLValidationStart : AbstractACCDSLTestSupport() {

    @Test
    fun `A started validation is running until its run reports`() {
        project {
            branch {
                val vs = validationStamp(name = "integration-tests")
                build {
                    val start = startValidation(vs.name, url = "https://ci.example.com/run/1")
                    assertEquals(vs.name, start.validationStamp)
                    assertEquals("https://ci.example.com/run/1", start.url)
                    // Running
                    val running = validationExpectations.single { it.validationStampId == vs.id.toInt() }
                    assertEquals("RUNNING", running.state)
                    assertEquals("https://ci.example.com/run/1", running.startUrl)
                    assertEquals(false, running.rerun)
                    // Reported
                    validate(vs.name, "FAILED")
                    assertTrue(validationExpectations.none { it.validationStampId == vs.id.toInt() })
                }
            }
        }
    }

    @Test
    fun `A start after the run of a validation is a re-run`() {
        project {
            branch {
                val vs = validationStamp(name = "integration-tests")
                build {
                    validate(vs.name, "FAILED")
                    startValidation(vs.name)
                    val rerun = validationExpectations.single { it.validationStampId == vs.id.toInt() }
                    assertEquals("RUNNING", rerun.state)
                    assertTrue(rerun.rerun)
                    // The re-run reports
                    validate(vs.name, "PASSED")
                    assertTrue(validationExpectations.none { it.validationStampId == vs.id.toInt() })
                }
            }
        }
    }
}
