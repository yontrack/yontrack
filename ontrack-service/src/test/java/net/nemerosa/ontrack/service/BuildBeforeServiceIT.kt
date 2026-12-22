package net.nemerosa.ontrack.service

import net.nemerosa.ontrack.it.AbstractDSLTestSupport
import net.nemerosa.ontrack.it.AsAdminTest
import net.nemerosa.ontrack.model.structure.BuildBeforeService
import net.nemerosa.ontrack.model.structure.StandardBuildFilterData
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@AsAdminTest
class BuildBeforeServiceIT : AbstractDSLTestSupport() {

    @Autowired
    private lateinit var buildBeforeService: BuildBeforeService

    private val all = StandardBuildFilterData.of(10)

    @Test
    fun `Previous build at a distance of 1`() {
        project {
            branch {
                val previous = build()
                val selected = build()
                val result = buildBeforeService.lastBuildBefore(selected, all)
                assertEquals(previous.id, result.build?.id)
                assertEquals(1, result.distance)
                assertNull(result.error)
            }
        }
    }

    @Test
    fun `Last promoted build with its distance`() {
        project {
            branch {
                val gold = promotionLevel("GOLD")
                val promoted = build { promote(gold) }
                build()
                build()
                val selected = build()
                val result = buildBeforeService.lastBuildBefore(selected, all.withWithPromotionLevel("GOLD"))
                assertEquals(promoted.id, result.build?.id)
                assertEquals(3, result.distance)
            }
        }
    }

    @Test
    fun `Nothing before the build`() {
        project {
            branch {
                promotionLevel("GOLD")
                val selected = build()
                val result = buildBeforeService.lastBuildBefore(selected, all.withWithPromotionLevel("GOLD"))
                assertNull(result.build)
                assertNull(result.distance)
                assertNull(result.error)
            }
        }
    }

    @Test
    fun `Since criteria make the filter not applicable`() {
        project {
            branch {
                promotionLevel("GOLD")
                build()
                val selected = build()
                val result = buildBeforeService.lastBuildBefore(selected, all.withSincePromotionLevel("GOLD"))
                assertNull(result.build)
                assertEquals(BuildBeforeService.SINCE_NOT_USABLE, result.error)
            }
        }
    }

    @Test
    fun `An unknown promotion level makes the filter not applicable`() {
        project {
            branch {
                build()
                val selected = build()
                val result = buildBeforeService.lastBuildBefore(selected, all.withWithPromotionLevel("NOT-THERE"))
                assertNull(result.build)
                assertNotNull(result.error)
            }
        }
    }

    @Test
    fun `A release pattern on the build name`() {
        project {
            branch {
                val release = build("1.2.3")
                build("1.2.4-rc.1")
                val selected = build("1.2.4")
                val result = buildBeforeService.lastBuildBefore(
                    selected,
                    all.withWithDisplayName("""^\d+\.\d+\.\d+$"""),
                )
                assertEquals(release.id, result.build?.id)
                assertEquals(2, result.distance)
            }
        }
    }
}
