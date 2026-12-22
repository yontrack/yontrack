package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.ValidationStamp
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Validations which only run on a schedule, on the latest build of a branch (#2284), read from the
 * database and through GraphQL.
 */
class ScheduledValidationExpectationsIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var validationExpectationService: ValidationExpectationService

    /**
     * A branch with `NIGHTLY`, run every day on the latest build and required by `GOLD`, and four builds:
     *
     * * build 1, three days ago, without any run: superseded by build 2;
     * * build 2, two days ago, with a run;
     * * build 3, yesterday, without any run: superseded, no newer build having a run;
     * * build 4, a minute ago, without any run: scheduled.
     */
    private fun scenario(code: Branch.(nightly: ValidationStamp, builds: List<Build>) -> Unit) {
        asAdmin {
            project {
                branch {
                    setProperty(this, NotGrantedMedalsPropertyType::class.java, NotGrantedMedalsProperty(enabled = true))
                    val nightly = validationStamp("NIGHTLY")
                    setProperty(
                        nightly, ValidationSchedulePropertyType::class.java,
                        ValidationScheduleProperty(
                            cron = "0 2 * * *",
                            runsOn = ValidationScheduleRunsOn.LATEST_BUILD,
                            triggerText = "gh workflow run nightly.yml",
                        )
                    )
                    val gold = promotionLevel("GOLD")
                    setProperty(
                        gold, AutoPromotionPropertyType::class.java,
                        AutoPromotionProperty(listOf(nightly), "", "", emptyList())
                    )
                    val now = Time.now()
                    val builds = (1..4).map { n ->
                        val creation = if (n == 4) now.minusMinutes(1) else now.minusDays(4L - n)
                        build("$n").updateBuildSignature(time = creation).also { build ->
                            if (n == 2) {
                                build.validateWithTime(nightly, time = creation.plusHours(12))
                            }
                        }
                    }
                    code(nightly, builds)
                }
            }
        }
    }

    @Test
    fun `Scheduled and superseded validations computed from the database`() {
        scenario { nightly, builds ->
            val expectations = validationExpectationService.getBranchExpectations(this)
            val superseded = expectations.forBuild(builds[0]).single()
            assertEquals(nightly.id(), superseded.validationStampId)
            assertEquals(ValidationExpectationState.SUPERSEDED, superseded.state)
            assertEquals(builds[1].id(), superseded.supersededByBuildId)
            assertTrue(expectations.forBuild(builds[1]).isEmpty())
            assertEquals(ValidationExpectationState.SUPERSEDED, expectations.forBuild(builds[2]).single().state)
            assertNull(expectations.forBuild(builds[2]).single().supersededByBuildId)
            val scheduled = expectations.forBuild(builds[3]).single()
            assertEquals(ValidationExpectationState.SCHEDULED, scheduled.state)
            assertEquals(listOf("GOLD"), scheduled.requiredBy)
            assertEquals(builds[1].id(), scheduled.lastRunBuildId)
        }
    }

    @Test
    fun `Scheduled and superseded validations and promotions through GraphQL`() {
        scenario { _, _ ->
            val data = run(
                """
                    {
                        branches(id: $id) {
                            builds {
                                name
                                validationExpectations {
                                    state
                                    stuckReason
                                    scheduledRun
                                    nextRun
                                    supersededBy { name }
                                    supersededByBuildName
                                    lastRun { build { name } }
                                }
                                notGrantedPromotions {
                                    promotionLevel { name }
                                    state
                                }
                            }
                        }
                    }
                """
            )
            val builds = data.path("branches").path(0).path("builds").associateBy { it.path("name").asString() }
            val superseded = builds.getValue("1").path("validationExpectations").single()
            assertEquals("SUPERSEDED", superseded.path("state").asString())
            assertEquals("2", superseded.path("supersededBy").path("name").asString())
            assertEquals("2", superseded.path("supersededByBuildName").asString())
            val scheduled = builds.getValue("4").path("validationExpectations").single()
            assertEquals("SCHEDULED", scheduled.path("state").asString())
            assertTrue(scheduled.path("stuckReason").isNull)
            assertTrue(scheduled.path("scheduledRun").isString)
            assertTrue(scheduled.path("nextRun").isString)
            assertEquals("2", scheduled.path("lastRun").path("build").path("name").asString())
            assertEquals("SUPERSEDED", builds.getValue("1").path("notGrantedPromotions").single().path("state").asString())
            assertEquals("SUPERSEDED", builds.getValue("3").path("notGrantedPromotions").single().path("state").asString())
            assertEquals("SCHEDULED", builds.getValue("4").path("notGrantedPromotions").single().path("state").asString())
        }
    }
}
