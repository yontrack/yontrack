package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.model.structure.ValidationRunStatusID
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ValidationSchedulePropertyIT : AbstractGeneralExtensionTestSupport() {

    @Test
    fun `Setting the schedule of a validation stamp`() {
        asAdmin {
            project {
                branch {
                    val vs = validationStamp()
                    run(
                        """
                            mutation {
                                setValidationStampValidationSchedulePropertyById(input: {
                                    id: ${vs.id},
                                    cron: "0 2 * * *",
                                    timeZone: "Europe/Brussels"
                                }) {
                                    errors { message }
                                }
                            }
                        """
                    ).let { data ->
                        assertNoUserError(data, "setValidationStampValidationSchedulePropertyById")
                        assertNotNull(getProperty(vs, ValidationSchedulePropertyType::class.java)) { property ->
                            assertEquals("0 2 * * *", property.cron)
                            assertEquals("Europe/Brussels", property.timeZone)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `An invalid cron is rejected`() {
        asAdmin {
            project {
                branch {
                    val vs = validationStamp()
                    run(
                        """
                            mutation {
                                setValidationStampValidationSchedulePropertyById(input: {
                                    id: ${vs.id},
                                    cron: "H/15 * * * *"
                                }) {
                                    errors { message }
                                }
                            }
                        """
                    ).let { data ->
                        val message = data.path("setValidationStampValidationSchedulePropertyById")
                            .path("errors").path(0).path("message").asText()
                        assertTrue(message.contains("not a valid cron"), message)
                        assertNull(getProperty(vs, ValidationSchedulePropertyType::class.java))
                    }
                }
            }
        }
    }

    @Test
    fun `Schedule of a validation stamp and next expected run for a build`() {
        asAdmin {
            project {
                branch {
                    val vs = validationStamp()
                    setProperty(vs, ValidationSchedulePropertyType::class.java, ValidationScheduleProperty("*/15 * * * *"))
                    val build = build()
                    val empty = build()
                    build.validate(vs, ValidationRunStatusID.STATUS_PASSED)
                    val lastRun = build.validate(vs, ValidationRunStatusID.STATUS_WARNING)
                    run(
                        """{
                            validationStamp(id: ${vs.id}) {
                                validationSchedule {
                                    cron
                                    timeZone
                                    description
                                    nextExpectedRun(buildId: ${build.id})
                                    noRun: nextExpectedRun(buildId: ${empty.id})
                                }
                            }
                        }"""
                    ).let { data ->
                        val schedule = data.path("validationStamp").path("validationSchedule")
                        assertEquals("*/15 * * * *", schedule.path("cron").asText())
                        assertEquals("UTC", schedule.path("timeZone").asText())
                        assertEquals("Every 15 minutes", schedule.path("description").asText())
                        // The next quarter of an hour after the last run
                        val next = java.time.LocalDateTime.parse(schedule.path("nextExpectedRun").asText().removeSuffix("Z"))
                        val lastRunTime = lastRun.signature.time
                        assertTrue(next.isAfter(lastRunTime), "$next is after $lastRunTime")
                        assertTrue(!next.isAfter(lastRunTime.plusMinutes(15)), "$next is at most 15 minutes after $lastRunTime")
                        assertEquals(0, next.minute % 15)
                        assertEquals(0, next.second)
                        assertTrue(schedule.path("noRun").isNull)
                    }
                }
            }
        }
    }

    @Test
    fun `No schedule for a validation stamp`() {
        asAdmin {
            project {
                branch {
                    val vs = validationStamp()
                    run(
                        """{
                            validationStamp(id: ${vs.id}) {
                                validationSchedule { cron }
                            }
                        }"""
                    ).let { data ->
                        assertTrue(data.path("validationStamp").path("validationSchedule").isNull)
                    }
                }
            }
        }
    }
}
