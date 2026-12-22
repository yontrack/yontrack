package net.nemerosa.ontrack.kdsl.acceptance.tests.core

import com.apollographql.apollo.api.Optional
import net.nemerosa.ontrack.kdsl.acceptance.tests.AbstractACCDSLTestSupport
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.StandardBuildFilter
import net.nemerosa.ontrack.kdsl.spec.lastBuildBefore
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * `Build.lastBuildBefore`: the reference build of the change log "since" a filter.
 */
class ACCBuildLastBuildBefore : AbstractACCDSLTestSupport() {

    @Test
    fun `Previous build, last promoted build and a release pattern`() {
        project {
            branch {
                promotion("GOLD")
                build("1.0.0") { promote("GOLD") }
                build("1.0.1-rc.1") {}
                build("1.0.1") { promote("GOLD") }
                build("1.1.0-rc.1") {}
                val selected = build("1.1.0-rc.2") { this }

                val previous = selected.lastBuildBefore(StandardBuildFilter())
                assertEquals("1.1.0-rc.1", previous?.build)
                assertEquals(1, previous?.distance)

                val gold = selected.lastBuildBefore(StandardBuildFilter(withPromotionLevel = Optional.Present("GOLD")))
                assertEquals("1.0.1", gold?.build)
                assertEquals(2, gold?.distance)

                val release = selected.lastBuildBefore(
                    StandardBuildFilter(withDisplayName = Optional.Present("""^\d+\.\d+\.\d+$"""))
                )
                assertEquals("1.0.1", release?.build)
            }
        }
    }

    @Test
    fun `Nothing before the first build, and since criteria not applicable`() {
        project {
            branch {
                promotion("GOLD")
                val first = build { promote("GOLD"); this }
                val none = first.lastBuildBefore(StandardBuildFilter())
                assertNull(none?.build)
                assertNull(none?.error)

                val second = build { this }
                val since = second.lastBuildBefore(StandardBuildFilter(sincePromotionLevel = Optional.Present("GOLD")))
                assertNull(since?.build)
                assertNotNull(since?.error)
            }
        }
    }
}
