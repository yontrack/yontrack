package net.nemerosa.ontrack.extension.general

import tools.jackson.databind.JsonNode
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.it.AsAdminTest
import net.nemerosa.ontrack.model.structure.PromotionLevel
import net.nemerosa.ontrack.model.structure.PromotionRun
import net.nemerosa.ontrack.model.structure.ValidationRunStatusID
import net.nemerosa.ontrack.model.structure.Build
import org.junit.jupiter.api.Test
import org.springframework.graphql.execution.ErrorType
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@AsAdminTest
class AutoPromotionConditionsGraphQLIT : AbstractQLKTITSupport() {

    private fun PromotionLevel.autoPromote(property: AutoPromotionProperty) {
        setProperty(this, AutoPromotionPropertyType::class.java, property)
    }

    private fun levelConditions(pl: PromotionLevel): JsonNode =
        run(
            """
                {
                    promotionLevel(id: ${pl.id}) {
                        autoPromotionConditions {
                            include
                            exclude
                            autoRevoke
                            validationStamps { name }
                            promotionLevels { name }
                        }
                    }
                }
            """
        ).path("promotionLevel").path("autoPromotionConditions")

    private fun runConditions(run: PromotionRun): JsonNode =
        run(
            """
                {
                    promotionRuns(id: ${run.id}) {
                        autoPromotionConditions {
                            include
                            exclude
                            autoRevoke
                            validationStamps {
                                validationStamp { name }
                                lastRun { id }
                                passed
                            }
                            promotionLevels {
                                promotionLevel { name }
                                promotionRun { id }
                            }
                        }
                    }
                }
            """
        ).path("promotionRuns").path(0).path("autoPromotionConditions")

    private val buildConditionsQuery = """
        query BuildConditions(${'$'}buildId: Int!, ${'$'}promotionLevelId: Int!) {
            build(id: ${'$'}buildId) {
                autoPromotionConditions(promotionLevelId: ${'$'}promotionLevelId) {
                    include
                    exclude
                    autoRevoke
                    state
                    validationStamps {
                        validationStamp { name }
                        lastRun { id }
                        passed
                        failed
                    }
                    promotionLevels {
                        promotionLevel { name }
                        promotionRun { id }
                    }
                }
            }
        }
    """

    private fun buildConditions(build: Build, pl: PromotionLevel): JsonNode =
        run(
            buildConditionsQuery,
            mapOf("buildId" to build.id(), "promotionLevelId" to pl.id())
        ).path("build").path("autoPromotionConditions")

    private fun JsonNode.names(field: String, path: String? = null): List<String> =
        path(field).toList().map { item -> (if (path != null) item.path(path) else item).path("name").asString() }

    private fun JsonNode.stamp(name: String): JsonNode =
        path("validationStamps").first { it.path("validationStamp").path("name").asString() == name }

    private fun JsonNode.level(name: String): JsonNode =
        path("promotionLevels").first { it.path("promotionLevel").path("name").asString() == name }

    @Test
    fun `No property gives no conditions`() {
        project {
            branch {
                val pl = promotionLevel()
                build {
                    val run = promote(pl)
                    assertTrue(levelConditions(pl).isNull)
                    assertTrue(runConditions(run).isNull)
                }
            }
        }
    }

    @Test
    fun `Empty property gives no conditions`() {
        project {
            branch {
                validationStamp()
                val pl = promotionLevel()
                pl.autoPromote(AutoPromotionProperty(emptyList(), "", "", emptyList()))
                build {
                    val run = promote(pl)
                    assertTrue(levelConditions(pl).isNull)
                    assertTrue(runConditions(run).isNull)
                }
            }
        }
    }

    @Test
    fun `Promotion level conditions resolve include and exclude in branch order`() {
        project {
            branch {
                val build = validationStamp("BUILD")
                validationStamp("UNIT.TESTS")
                validationStamp("INTEGRATION.TESTS")
                validationStamp("SECURITY.SCAN")
                validationStamp("SLOW.TESTS")
                val bronze = promotionLevel("BRONZE")
                val silver = promotionLevel("SILVER")
                silver.autoPromote(
                    AutoPromotionProperty(
                        validationStamps = listOf(build),
                        include = ".*TESTS",
                        exclude = "SLOW.*",
                        promotionLevels = listOf(bronze),
                        autoRevoke = true,
                    )
                )
                val conditions = levelConditions(silver)
                assertEquals(".*TESTS", conditions.path("include").asString())
                assertEquals("SLOW.*", conditions.path("exclude").asString())
                assertEquals(true, conditions.path("autoRevoke").asBoolean())
                assertEquals(
                    listOf("BUILD", "UNIT.TESTS", "INTEGRATION.TESTS"),
                    conditions.names("validationStamps")
                )
                assertEquals(listOf("BRONZE"), conditions.names("promotionLevels"))
            }
        }
    }

    @Test
    fun `Promotion run conditions give the state of each prerequisite for the build`() {
        project {
            branch {
                val notRun = validationStamp("BUILD")
                val failed = validationStamp("UNIT.TESTS")
                val fixed = validationStamp("INTEGRATION.TESTS")
                val passed = validationStamp("ACCEPTANCE.TESTS")
                validationStamp("SLOW.TESTS")
                val bronze = promotionLevel("BRONZE")
                val iron = promotionLevel("IRON")
                val silver = promotionLevel("SILVER")
                silver.autoPromote(
                    AutoPromotionProperty(
                        validationStamps = listOf(notRun),
                        include = ".*TESTS",
                        exclude = "SLOW.*",
                        promotionLevels = listOf(bronze, iron),
                    )
                )
                build {
                    // Passed first, then failed: only the latest run counts
                    validate(failed, ValidationRunStatusID.STATUS_PASSED)
                    val failedRun = validate(failed, ValidationRunStatusID.STATUS_FAILED)
                    val fixedRun = validate(fixed, ValidationRunStatusID.STATUS_FAILED)
                        .validationStatus(ValidationRunStatusID.STATUS_INVESTIGATING, "Investigating")
                        .validationStatus(ValidationRunStatusID.STATUS_FIXED, "Fixed")
                    val passedRun = validate(passed)
                    val bronzeRun = promote(bronze)
                    // Manually granted
                    val silverRun = promote(silver)

                    val conditions = runConditions(silverRun)
                    assertEquals(".*TESTS", conditions.path("include").asString())
                    assertEquals("SLOW.*", conditions.path("exclude").asString())
                    assertEquals(false, conditions.path("autoRevoke").asBoolean())

                    assertEquals(
                        listOf("BUILD", "UNIT.TESTS", "INTEGRATION.TESTS", "ACCEPTANCE.TESTS"),
                        conditions.names("validationStamps", "validationStamp")
                    )
                    conditions.stamp("BUILD").let {
                        assertTrue(it.path("lastRun").isNull, "Not run")
                        assertEquals(false, it.path("passed").asBoolean())
                    }
                    conditions.stamp("UNIT.TESTS").let {
                        assertEquals(failedRun.id(), it.path("lastRun").path("id").asInt())
                        assertEquals(false, it.path("passed").asBoolean())
                    }
                    conditions.stamp("INTEGRATION.TESTS").let {
                        assertEquals(fixedRun.id(), it.path("lastRun").path("id").asInt())
                        assertEquals(true, it.path("passed").asBoolean())
                    }
                    conditions.stamp("ACCEPTANCE.TESTS").let {
                        assertEquals(passedRun.id(), it.path("lastRun").path("id").asInt())
                        assertEquals(true, it.path("passed").asBoolean())
                    }

                    assertEquals(
                        listOf("BRONZE", "IRON"),
                        conditions.names("promotionLevels", "promotionLevel")
                    )
                    assertEquals(bronzeRun.id(), conditions.level("BRONZE").path("promotionRun").path("id").asInt())
                    assertTrue(conditions.level("IRON").path("promotionRun").isNull, "Not granted")
                }
            }
        }
    }

    @Test
    fun `Promotion run conditions point to the latest run of a required promotion`() {
        project {
            branch {
                val bronze = promotionLevel("BRONZE")
                val silver = promotionLevel("SILVER")
                silver.autoPromote(AutoPromotionProperty(emptyList(), "", "", listOf(bronze)))
                build {
                    promote(bronze)
                    // Auto promotion grants SILVER on BRONZE
                    val latestBronze = promote(bronze)
                    val silverRun = structureService.getLastPromotionRunForBuildAndPromotionLevel(this, silver)
                        .orElseThrow()
                    val conditions = runConditions(silverRun)
                    assertEquals(latestBronze.id(), conditions.level("BRONZE").path("promotionRun").path("id").asInt())
                }
            }
        }
    }

    @Test
    fun `Build conditions are null for a promotion level without property`() {
        project {
            branch {
                val pl = promotionLevel()
                build {
                    assertTrue(buildConditions(this, pl).isNull)
                }
            }
        }
    }

    @Test
    fun `Build conditions are null for a promotion level with an empty property`() {
        project {
            branch {
                validationStamp()
                val pl = promotionLevel()
                pl.autoPromote(AutoPromotionProperty(emptyList(), "", "", emptyList()))
                build {
                    assertTrue(buildConditions(this, pl).isNull)
                }
            }
        }
    }

    @Test
    fun `Build conditions give the state of each prerequisite of a promotion not granted`() {
        project {
            branch {
                val notRun = validationStamp("BUILD")
                val failed = validationStamp("UNIT.TESTS")
                val passed = validationStamp("INTEGRATION.TESTS")
                val bronze = promotionLevel("BRONZE")
                val iron = promotionLevel("IRON")
                val silver = promotionLevel("SILVER")
                silver.autoPromote(
                    AutoPromotionProperty(
                        validationStamps = listOf(notRun),
                        include = ".*TESTS",
                        exclude = "",
                        promotionLevels = listOf(bronze, iron),
                        autoRevoke = true,
                    )
                )
                build {
                    val failedRun = validate(failed, ValidationRunStatusID.STATUS_FAILED)
                    val passedRun = validate(passed)
                    val bronzeRun = promote(bronze)

                    assertTrue(
                        structureService.getLastPromotionRunForBuildAndPromotionLevel(this, silver).isEmpty,
                        "SILVER is not granted"
                    )

                    val conditions = buildConditions(this, silver)
                    assertEquals("FAILED", conditions.path("state").asString())
                    assertEquals(".*TESTS", conditions.path("include").asText())
                    assertEquals("", conditions.path("exclude").asText())
                    assertEquals(true, conditions.path("autoRevoke").asBoolean())

                    assertEquals(
                        listOf("BUILD", "UNIT.TESTS", "INTEGRATION.TESTS"),
                        conditions.names("validationStamps", "validationStamp")
                    )
                    conditions.stamp("BUILD").let {
                        assertTrue(it.path("lastRun").isNull, "Not run")
                        assertEquals(false, it.path("passed").asBoolean())
                    }
                    conditions.stamp("UNIT.TESTS").let {
                        assertEquals(failedRun.id(), it.path("lastRun").path("id").asInt())
                        assertEquals(false, it.path("passed").asBoolean())
                        assertEquals(true, it.path("failed").asBoolean())
                    }
                    conditions.stamp("INTEGRATION.TESTS").let {
                        assertEquals(passedRun.id(), it.path("lastRun").path("id").asInt())
                        assertEquals(true, it.path("passed").asBoolean())
                        assertEquals(false, it.path("failed").asBoolean())
                    }
                    assertEquals(false, conditions.stamp("BUILD").path("failed").asBoolean())

                    assertEquals(
                        listOf("BRONZE", "IRON"),
                        conditions.names("promotionLevels", "promotionLevel")
                    )
                    assertEquals(bronzeRun.id(), conditions.level("BRONZE").path("promotionRun").path("id").asInt())
                    assertTrue(conditions.level("IRON").path("promotionRun").isNull, "Not granted")
                }
            }
        }
    }

    private fun state(build: Build, pl: PromotionLevel): String? =
        buildConditions(build, pl).path("state").takeUnless { it.isNull }?.asString()

    @Test
    fun `A promotion not granted is pending while a required validation has not reported on the latest build`() {
        project {
            branch {
                val unit = validationStamp("UNIT.TESTS")
                validationStamp("INTEGRATION.TESTS")
                val silver = promotionLevel("SILVER")
                silver.autoPromote(AutoPromotionProperty(emptyList(), ".*TESTS", "", emptyList()))
                build {
                    validate(unit)
                    // INTEGRATION.TESTS is required and not reported yet: in flight (#2283)
                    assertEquals("PENDING", state(this, silver))
                }
            }
        }
    }

    @Test
    fun `A promotion not granted is failed only on the last run of a required validation`() {
        project {
            branch {
                val unit = validationStamp("UNIT.TESTS")
                validationStamp("INTEGRATION.TESTS")
                val silver = promotionLevel("SILVER")
                silver.autoPromote(AutoPromotionProperty(emptyList(), ".*TESTS", "", emptyList()))
                build {
                    validate(unit, ValidationRunStatusID.STATUS_FAILED)
                    assertEquals("FAILED", state(this, silver))
                    validate(unit)
                    assertEquals("PENDING", state(this, silver), "Fixed by its last run, INTEGRATION.TESTS still in flight")
                }
            }
        }
    }

    @Test
    fun `A validation the promotion does not require does not make it failed`() {
        project {
            branch {
                validationStamp("UNIT.TESTS")
                val slow = validationStamp("SLOW.TESTS")
                val silver = promotionLevel("SILVER")
                silver.autoPromote(AutoPromotionProperty(emptyList(), ".*TESTS", "SLOW.*", emptyList()))
                build {
                    validate(slow, ValidationRunStatusID.STATUS_FAILED)
                    // Not failed: UNIT.TESTS, the only required validation, is in flight (#2283)
                    assertEquals("PENDING", state(this, silver))
                }
            }
        }
    }

    @Test
    fun `A required promotion which failed only makes the promotion missing`() {
        project {
            branch {
                val unit = validationStamp("UNIT.TESTS")
                val bronze = promotionLevel("BRONZE")
                val silver = promotionLevel("SILVER")
                bronze.autoPromote(AutoPromotionProperty(listOf(unit), "", "", emptyList()))
                silver.autoPromote(AutoPromotionProperty(emptyList(), "", "", listOf(bronze)))
                build {
                    validate(unit, ValidationRunStatusID.STATUS_FAILED)
                    assertEquals("FAILED", state(this, bronze))
                    assertEquals("MISSING", state(this, silver), "No cascade")
                }
            }
        }
    }

    @Test
    fun `A granted promotion has no state`() {
        project {
            branch {
                val unit = validationStamp("UNIT.TESTS")
                val silver = promotionLevel("SILVER")
                silver.autoPromote(AutoPromotionProperty(listOf(unit), "", "", emptyList()))
                build {
                    validate(unit)
                    assertTrue(
                        structureService.getLastPromotionRunForBuildAndPromotionLevel(this, silver).isPresent,
                        "SILVER is granted"
                    )
                    assertEquals(null, state(this, silver))
                }
            }
        }
    }

    @Test
    fun `Build conditions for a promotion level of another branch are an error`() {
        project {
            val otherPl = branch().promotionLevel("SILVER").apply {
                autoPromote(AutoPromotionProperty(emptyList(), ".*", "", emptyList()))
            }
            branch {
                build {
                    runWithError(
                        buildConditionsQuery,
                        mapOf("buildId" to id(), "promotionLevelId" to otherPl.id()),
                        errorClassification = ErrorType.BAD_REQUEST,
                    )
                }
            }
        }
    }
}
