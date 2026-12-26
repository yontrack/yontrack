package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.ValidationRunStartService
import net.nemerosa.ontrack.model.structure.ValidationStamp
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Expected validations of the builds of a branch (#2283), read from the database and through GraphQL.
 */
class ValidationExpectationsIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var validationExpectationService: ValidationExpectationService

    @Autowired
    private lateinit var autoPromotionConditionsService: AutoPromotionConditionsService

    @Autowired
    private lateinit var validationRunStartService: ValidationRunStartService

    /**
     * A branch with:
     *
     * * `TESTS`, required by `SILVER`, which ran 20 min after the creation of builds 1 to 6;
     * * `LINT`, neither required nor run: never expected;
     * * build 7, created 2 hours ago, without `TESTS`: stuck (limit of 30 min);
     * * build 8, created 10 min ago, without `TESTS`: in flight.
     */
    private fun scenario(code: Branch.(tests: ValidationStamp, lint: ValidationStamp, builds: List<Build>) -> Unit) {
        asAdmin {
            project {
                branch {
                    setProperty(this, NotGrantedMedalsPropertyType::class.java, NotGrantedMedalsProperty(enabled = true))
                    val tests = validationStamp("TESTS")
                    val lint = validationStamp("LINT")
                    val silver = promotionLevel("SILVER")
                    setProperty(
                        silver, AutoPromotionPropertyType::class.java,
                        AutoPromotionProperty(listOf(tests), "", "", emptyList())
                    )
                    val now = Time.now()
                    val builds = (1..8).map { n ->
                        val creation = when (n) {
                            8 -> now.minusMinutes(10)
                            7 -> now.minusHours(2)
                            else -> now.minusHours(24L - n)
                        }
                        build("$n").updateBuildSignature(time = creation).also { build ->
                            if (n <= 6) {
                                build.validateWithTime(tests, time = creation.plusMinutes(20))
                            }
                        }
                    }
                    code(tests, lint, builds)
                }
            }
        }
    }

    @Test
    fun `Stuck and in-flight validations computed from the database`() {
        scenario { tests, _, builds ->
            val expectations = validationExpectationService.getBranchExpectations(this)
            builds.take(6).forEach { build ->
                assertTrue(expectations.forBuild(build).isEmpty(), "Build ${build.name} has its run")
            }
            val stuck = expectations.forBuild(builds[6]).single()
            assertEquals(tests.id(), stuck.validationStampId)
            assertEquals(ValidationExpectationState.STUCK, stuck.state)
            assertEquals(listOf("SILVER"), stuck.requiredBy)
            assertEquals(30, stuck.limitMinutes)
            assertEquals(6, stuck.limitBuilds)
            val inFlight = expectations.forBuild(builds[7]).single()
            assertEquals(ValidationExpectationState.WAITING, inFlight.state)
            assertEquals(6, inFlight.historyRuns)
            assertEquals(7, inFlight.historyBuilds)
        }
    }

    @Test
    fun `A run on a newer build ends the tracking of an older one, which is superseded (#2294)`() {
        scenario { tests, _, builds ->
            builds[7].validate(tests)
            val expectations = validationExpectationService.getBranchExpectations(this)
            val superseded = expectations.forBuild(builds[6]).single()
            assertEquals(ValidationExpectationState.SUPERSEDED, superseded.state)
            assertEquals(listOf("SILVER"), superseded.requiredBy)
            assertEquals(builds[7].id(), superseded.supersededByBuildId)
            assertEquals("8", superseded.supersededByBuildName)
            assertTrue(expectations.forBuild(builds[7]).isEmpty())
        }
    }

    @Test
    fun `Expected validations and promotion states through GraphQL`() {
        scenario { tests, _, _ ->
            val data = run(
                """
                    {
                        branches(id: $id) {
                            builds {
                                name
                                validationExpectations {
                                    validationStampId
                                    state
                                    requiredBy
                                    historyRuns
                                    historyBuilds
                                    elapsedMinutes
                                    limitMinutes
                                    limitBuilds
                                    missedScheduledRuns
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
            val stuck = builds.getValue("7").path("validationExpectations").single()
            assertEquals(tests.id(), stuck.path("validationStampId").asInt())
            assertEquals("STUCK", stuck.path("state").asString())
            assertEquals("SILVER", stuck.path("requiredBy").path(0).asString())
            assertEquals(30, stuck.path("limitMinutes").asInt())
            assertTrue(stuck.path("missedScheduledRuns").isNull)
            assertEquals("WAITING", builds.getValue("8").path("validationExpectations").single().path("state").asString())
            assertTrue(builds.getValue("1").path("validationExpectations").isEmpty)
            assertEquals(
                "BLOCKED",
                builds.getValue("7").path("notGrantedPromotions").single().path("state").asString()
            )
            assertEquals(
                "PENDING",
                builds.getValue("8").path("notGrantedPromotions").single().path("state").asString()
            )
        }
    }

    @Test
    fun `Expectation of each required validation in the conditions of a promotion`() {
        scenario { _, _, builds ->
            val silver = structureService.findPromotionLevelByName(project.name, name, "SILVER").get()
            val conditions = autoPromotionConditionsService.getBuildConditions(builds[6], silver)!!
            assertEquals(NotGrantedPromotionState.BLOCKED, conditions.state)
            assertEquals(ValidationExpectationState.STUCK, conditions.validationStamps.single().expectation)
            assertNull(
                autoPromotionConditionsService.getBuildConditions(builds[0], silver)!!
                    .validationStamps.single().expectation
            )
        }
    }

    @Test
    fun `A validation reported as started is running (#2291)`() {
        scenario { tests, lint, builds ->
            validationRunStartService.startValidationRun(builds[7], tests.name, url = "https://ci/run/8")
            // Neither required nor in the history: the start alone makes it expected
            validationRunStartService.startValidationRun(builds[7], lint.name)
            val expectations = validationExpectationService.getBranchExpectations(this)
                .forBuild(builds[7]).associateBy { it.validationStampId }
            val running = expectations.getValue(tests.id())
            assertEquals(ValidationExpectationState.RUNNING, running.state)
            assertEquals("https://ci/run/8", running.startUrl)
            assertEquals(ValidationExpectationState.RUNNING, expectations.getValue(lint.id()).state)
            // Through GraphQL
            val data = run(
                """
                    {
                        builds(id: ${builds[7].id}) {
                            validationExpectations {
                                validationStampId
                                state
                                startedAt
                                startUrl
                                rerun
                                limitFrom
                            }
                            notGrantedPromotions { state }
                        }
                    }
                """
            )
            val build = data.path("builds").path(0)
            val node = build.path("validationExpectations").first { it.path("validationStampId").asInt() == tests.id() }
            assertEquals("RUNNING", node.path("state").asString())
            assertEquals("https://ci/run/8", node.path("startUrl").asString())
            assertTrue(node.path("startedAt").asString().isNotBlank())
            assertEquals(false, node.path("rerun").asBoolean())
            // No start history: the limit comes from the creation of the builds
            assertEquals("BUILD", node.path("limitFrom").asString())
            assertEquals("PENDING", build.path("notGrantedPromotions").single().path("state").asString())
        }
    }

    @Test
    fun `A start after the run of a build is a re-run (#2291)`() {
        scenario { tests, _, builds ->
            validationRunStartService.startValidationRun(builds[5], tests.name)
            val expectation = validationExpectationService.getBranchExpectations(this)
                .forBuild(builds[5]).single()
            assertEquals(ValidationExpectationState.RUNNING, expectation.state)
            assertTrue(expectation.rerun)
            // The promotions follow the last run
            assertNull(validationExpectationService.getBranchExpectations(this).stateOf(builds[5], tests.id()))
        }
    }

    @Test
    fun `The limit of a started validation is learned from the first run after each start (#2291)`() {
        scenario { tests, _, builds ->
            // Builds 1 to 6 ran TESTS 20 min after their creation, were re-run at 30 min, reported 10 min later,
            // and were run again by hand hours later
            builds.take(6).forEach { build ->
                val creation = build.signature.time
                validationRunStartService.startValidationRun(build, tests.name, dateTime = creation.plusMinutes(30))
                build.validateWithTime(tests, time = creation.plusMinutes(40))
                build.validateWithTime(tests, time = creation.plusHours(8))
            }
            validationRunStartService.startValidationRun(builds[7], tests.name)
            val running = validationExpectationService.getBranchExpectations(this).forBuild(builds[7]).single()
            assertEquals(ValidationExpectationState.RUNNING, running.state)
            assertEquals(ValidationExpectationLimitFrom.START, running.limitFrom)
            // 10 min x 1.5, at least 15 min - not inflated by the runs by hand
            assertEquals(15, running.limitMinutes)
            assertEquals(6, running.limitBuilds)
        }
    }

    @Test
    fun `Deleting the run of a start deletes the start (#2291)`() {
        scenario { tests, _, builds ->
            validationRunStartService.startValidationRun(builds[7], tests.name)
            val run = builds[7].validate(tests)
            structureService.deleteValidationRun(run)
            assertTrue(validationRunStartService.getValidationRunStarts(builds[7]).isEmpty())
        }
    }
}
