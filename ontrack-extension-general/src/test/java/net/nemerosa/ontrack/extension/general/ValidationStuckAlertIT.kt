package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.it.AbstractDSLTestSupport
import net.nemerosa.ontrack.model.events.Event
import net.nemerosa.ontrack.model.events.EventQueryService
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.ProjectEntityType
import net.nemerosa.ontrack.model.structure.ValidationRunStartService
import net.nemerosa.ontrack.model.structure.ValidationStamp
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Alerts on stuck validations (#2293): the scan posts the validation_stuck event once per build and stamp.
 */
class ValidationStuckAlertIT : AbstractDSLTestSupport() {

    @Autowired
    private lateinit var validationStuckAlertService: ValidationStuckAlertService

    @Autowired
    private lateinit var eventQueryService: EventQueryService

    @Autowired
    private lateinit var validationRunStartService: ValidationRunStartService

    /**
     * A branch with `TESTS`, required by `SILVER`, which ran 20 min after the creation of builds 1 to 6 - a
     * limit of 30 min - and build 7, created [stuckAge] ago before [reference], without `TESTS`: stuck.
     */
    private fun scenario(
        reference: LocalDateTime = Time.now(),
        stuckAge: java.time.Duration = java.time.Duration.ofHours(2),
        code: Branch.(tests: ValidationStamp, stuck: Build) -> Unit,
    ) {
        asAdmin {
            project {
                branch {
                    val tests = validationStamp("TESTS")
                    val silver = promotionLevel("SILVER")
                    setProperty(
                        silver, AutoPromotionPropertyType::class.java,
                        AutoPromotionProperty(listOf(tests), "", "", emptyList())
                    )
                    (1..6).forEach { n ->
                        val creation = reference.minusHours(48L - n)
                        build("$n").updateBuildSignature(time = creation).validateWithTime(
                            tests,
                            time = creation.plusMinutes(20),
                        )
                    }
                    val stuck = build("7").updateBuildSignature(time = reference.minus(stuckAge))
                    code(tests, stuck)
                }
            }
        }
    }

    private fun events(build: Build): List<Event> =
        eventQueryService.getEvents(ProjectEntityType.BUILD, build.id, ValidationStuckEvents.VALIDATION_STUCK, 0, 10)

    @Test
    fun `A stuck validation is notified once`() {
        scenario { tests, stuck ->
            val scan = validationStuckAlertService.scanBranch(this)
            assertEquals(1, scan.notified)
            val event = events(stuck).single()
            assertEquals(tests.id, event.getEntity<ValidationStamp>(ProjectEntityType.VALIDATION_STAMP).id)
            assertEquals("LIMIT", event.getValue(ValidationStuckEvents.EVENT_STUCK_REASON))
            assertEquals("30", event.getValue(ValidationStuckEvents.EVENT_LIMIT_MINUTES))
            assertTrue(
                event.getValue(ValidationStuckEvents.EVENT_REASON).startsWith("not reported after 2 h"),
                event.getValue(ValidationStuckEvents.EVENT_REASON),
            )
            // Not again at the next scan
            assertEquals(0, validationStuckAlertService.scanBranch(this).notified)
            assertEquals(1, events(stuck).size)
        }
    }

    @Test
    fun `A newer start re-arms the alert`() {
        scenario { tests, stuck ->
            // Recorded one minute ago
            validationStuckAlertService.scanBranch(this, now = Time.now().minusMinutes(1))
            assertEquals(1, events(stuck).size)
            // Started again, and still stuck by the limit from the creation of the build
            validationRunStartService.startValidationRun(stuck, tests.name)
            assertEquals(1, validationStuckAlertService.scanBranch(this).notified)
            assertEquals(2, events(stuck).size)
        }
    }

    @Test
    fun `A validation stuck for more than 24 hours is recorded without an event`() {
        scenario(stuckAge = java.time.Duration.ofHours(30)) { _, stuck ->
            val scan = validationStuckAlertService.scanBranch(this)
            assertEquals(0, scan.notified)
            assertEquals(1, scan.recorded)
            assertTrue(events(stuck).isEmpty())
            // Not recorded again
            assertEquals(0, validationStuckAlertService.scanBranch(this).recorded)
        }
    }

    @Test
    fun `A job re-started on a build stuck for more than 24 hours is notified`() {
        scenario(stuckAge = java.time.Duration.ofHours(30)) { tests, stuck ->
            // Recorded silently one minute ago
            assertEquals(1, validationStuckAlertService.scanBranch(this, now = Time.now().minusMinutes(1)).recorded)
            // Started again, and still stuck by the limit from the creation of the build
            validationRunStartService.startValidationRun(stuck, tests.name)
            assertEquals(1, validationStuckAlertService.scanBranch(this).notified)
            assertEquals(1, events(stuck).size)
        }
    }

    @Test
    fun `A start reported during the scan does not re-arm the alert`() {
        scenario { tests, stuck ->
            // The scan began one minute ago, the start was read after it
            validationRunStartService.startValidationRun(stuck, tests.name)
            assertEquals(1, validationStuckAlertService.scanBranch(this, now = Time.now().minusMinutes(1)).notified)
            assertEquals(0, validationStuckAlertService.scanBranch(this).notified)
            assertEquals(1, events(stuck).size)
        }
    }

    @Test
    fun `The scan alerts on the active branches`() {
        scenario { _, stuck ->
            validationStuckAlertService.scan()
            assertEquals(1, events(stuck).size)
        }
    }

    @Test
    fun `The scan ignores the inactive branches`() {
        // Nothing created nor run on the branch for 10 days
        scenario(reference = Time.now().minusDays(10), stuckAge = java.time.Duration.ofMinutes(60)) { _, stuck ->
            validationStuckAlertService.scan()
            assertTrue(events(stuck).isEmpty())
        }
    }

    @Test
    fun `The scan does nothing when disabled`() {
        withSettings<ValidationStuckAlertSettings> {
            asAdmin {
                settingsManagerService.saveSettings(ValidationStuckAlertSettings(enabled = false))
            }
            scenario { _, stuck ->
                assertEquals(ValidationStuckAlertScan.NONE, validationStuckAlertService.scan())
                assertTrue(events(stuck).isEmpty())
            }
        }
    }
}
