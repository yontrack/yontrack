package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.ValidationRunStatusID
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * `Build.notGrantedPromotions`: the state of each auto-promoted level a build does not have, read
 * with the builds of a branch, in one query (#2280).
 */
class NotGrantedPromotionsGraphQLIT : AbstractQLKTITSupport() {

    private fun Branch.notGrantedPromotions(): Map<String, List<Pair<String, String>>> =
        asUserWithView(this).call {
            run(
                """
                    {
                        branches(id: $id) {
                            builds {
                                name
                                notGrantedPromotions {
                                    promotionLevel { name }
                                    state
                                }
                            }
                        }
                    }
                """
            )
        }.path("branches").path(0).path("builds").toList().associate { build ->
            build.path("name").asString() to build.path("notGrantedPromotions").toList().map {
                it.path("promotionLevel").path("name").asString() to it.path("state").asString()
            }
        }

    private fun Branch.showNotGrantedMedals(enabled: Boolean) {
        setProperty(this, NotGrantedMedalsPropertyType::class.java, NotGrantedMedalsProperty(enabled = enabled))
    }

    @Test
    fun `The state of each auto-promoted level a build does not have, in branch order`() {
        asAdmin {
            project {
                branch {
                    showNotGrantedMedals(true)
                    val unit = validationStamp("UNIT.TESTS")
                    val integration = validationStamp("INTEGRATION.TESTS")
                    val bronze = promotionLevel("BRONZE")
                    val silver = promotionLevel("SILVER")
                    // No auto promotion: never listed
                    promotionLevel("MANUAL")
                    bronze.let {
                        setProperty(it, AutoPromotionPropertyType::class.java, AutoPromotionProperty(listOf(unit), "", "", emptyList()))
                    }
                    silver.let {
                        setProperty(
                            it, AutoPromotionPropertyType::class.java,
                            AutoPromotionProperty(listOf(integration), "", "", listOf(bronze))
                        )
                    }
                    build("1") {
                        validate(unit, ValidationRunStatusID.STATUS_FAILED)
                    }
                    build("2") {
                        validate(unit)
                        validate(integration, ValidationRunStatusID.STATUS_FAILED)
                    }
                    build("3") {
                        validate(unit)
                    }

                    val promotions = notGrantedPromotions()
                    // INTEGRATION.TESTS, required by SILVER, did not run on build 1 and ran on build 2: superseded (#2294)
                    assertEquals(listOf("BRONZE" to "FAILED", "SILVER" to "SUPERSEDED"), promotions["1"])
                    assertEquals(listOf("SILVER" to "FAILED"), promotions["2"], "BRONZE granted")
                    // INTEGRATION.TESTS ran on build 2, is required by SILVER and is not reported on build 3: in flight (#2283)
                    assertEquals(listOf("SILVER" to "PENDING"), promotions["3"])
                }
            }
        }
    }

    @Test
    fun `Empty when the branch does not show the medals of the levels not granted`() {
        asAdmin {
            project {
                branch {
                    showNotGrantedMedals(false)
                    val unit = validationStamp("UNIT.TESTS")
                    val bronze = promotionLevel("BRONZE")
                    setProperty(bronze, AutoPromotionPropertyType::class.java, AutoPromotionProperty(listOf(unit), "", "", emptyList()))
                    build("1") {
                        validate(unit, ValidationRunStatusID.STATUS_FAILED)
                    }
                    assertEquals(emptyList(), notGrantedPromotions()["1"])
                }
            }
        }
    }
}
