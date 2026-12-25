package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.common.Time
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Explicit timeout of a validation stamp (#2292).
 */
class ValidationTimeoutPropertyIT : AbstractGeneralExtensionTestSupport() {

    @Autowired
    private lateinit var validationExpectationService: ValidationExpectationService

    @Test
    fun `Setting the timeout of a validation stamp`() {
        asAdmin {
            project {
                branch {
                    val vs = validationStamp()
                    run(
                        """
                            mutation {
                                setValidationStampValidationTimeoutPropertyById(input: {
                                    id: ${vs.id},
                                    minutes: 90
                                }) {
                                    errors { message }
                                }
                            }
                        """
                    ).let { data ->
                        assertNoUserError(data, "setValidationStampValidationTimeoutPropertyById")
                        assertEquals(ValidationTimeoutProperty(90), getProperty(vs, ValidationTimeoutPropertyType::class.java))
                    }
                }
            }
        }
    }

    @Test
    fun `A timeout of less than 1 minute is rejected`() {
        asAdmin {
            project {
                branch {
                    val vs = validationStamp()
                    run(
                        """
                            mutation {
                                setValidationStampValidationTimeoutPropertyById(input: {
                                    id: ${vs.id},
                                    minutes: 0
                                }) {
                                    errors { message }
                                }
                            }
                        """
                    ).let { data ->
                        val message = data.path("setValidationStampValidationTimeoutPropertyById")
                            .path("errors").path(0).path("message").asString()
                        assertTrue(message.contains("at least 1 minute"), message)
                        assertNull(getProperty(vs, ValidationTimeoutPropertyType::class.java))
                    }
                }
            }
        }
    }

    @Test
    fun `The timeout of a stamp gives the limit of its expected validations`() {
        asAdmin {
            project {
                branch {
                    val tests = validationStamp("TESTS")
                    val silver = promotionLevel("SILVER")
                    setProperty(
                        silver, AutoPromotionPropertyType::class.java,
                        AutoPromotionProperty(listOf(tests), "", "", emptyList())
                    )
                    // No history: no learned limit
                    val build = build("1").updateBuildSignature(time = Time.now().minusMinutes(20))
                    assertNull(validationExpectationService.getBranchExpectations(this).forBuild(build).single().limitMinutes)
                    setProperty(tests, ValidationTimeoutPropertyType::class.java, ValidationTimeoutProperty(10))
                    val stuck = validationExpectationService.getBranchExpectations(this).forBuild(build).single()
                    assertEquals(ValidationExpectationState.STUCK, stuck.state)
                    assertEquals(10, stuck.limitMinutes)
                    assertEquals(ValidationExpectationLimitFrom.TIMEOUT, stuck.limitFrom)
                    run("""{ builds(id: ${build.id}) { validationExpectations { state limitMinutes limitFrom } } }""")
                        .path("builds").path(0).path("validationExpectations").path(0).let { node ->
                            assertNotNull(node)
                            assertEquals("STUCK", node.path("state").asString())
                            assertEquals("TIMEOUT", node.path("limitFrom").asString())
                        }
                }
            }
        }
    }
}
