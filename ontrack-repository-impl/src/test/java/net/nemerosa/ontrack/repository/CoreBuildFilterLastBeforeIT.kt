package net.nemerosa.ontrack.repository

import net.nemerosa.ontrack.it.AbstractDSLTestSupport
import net.nemerosa.ontrack.it.AsAdminTest
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.PromotionLevel
import net.nemerosa.ontrack.model.structure.PropertyType
import net.nemerosa.ontrack.model.structure.StandardBuildFilterData
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.jvm.optionals.getOrNull
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/**
 * The last build of a branch, before a given one, matching a filter - and the distance between them.
 */
@AsAdminTest
class CoreBuildFilterLastBeforeIT : AbstractDSLTestSupport() {

    @Autowired
    private lateinit var coreBuildFilterRepository: CoreBuildFilterRepository

    private val noProperty: (String) -> PropertyType<*> = { error("No property expected: $it") }

    private fun Branch.lastBefore(data: StandardBuildFilterData, before: Build): Build? =
        coreBuildFilterRepository.lastMatchingBuildBefore(this, data, before.id(), null, noProperty)

    private fun Branch.goldLevel(): PromotionLevel =
        structureService.findPromotionLevelByName(project.name, name, "GOLD").getOrNull()
            ?: promotionLevel("GOLD")

    private fun Branch.promotedBuilds(vararg promoted: Boolean): List<Build> {
        val level = goldLevel()
        return promoted.map { isPromoted ->
            build().apply { if (isPromoted) promote(level) }
        }
    }

    private val gold = StandardBuildFilterData.of(10).withWithPromotionLevel("GOLD")
    private val all = StandardBuildFilterData.of(10)

    @Test
    fun `The last match before the build, not the first one`() {
        project {
            branch {
                val builds = promotedBuilds(true, true, false, false)
                assertEquals(builds[1].id, lastBefore(gold, builds[3])?.id)
            }
        }
    }

    @Test
    fun `The build itself does not count`() {
        project {
            branch {
                val builds = promotedBuilds(true, true)
                assertEquals(builds[0].id, lastBefore(gold, builds[1])?.id)
            }
        }
    }

    @Test
    fun `Builds after the build do not count`() {
        project {
            branch {
                val builds = promotedBuilds(false, false, true)
                assertNull(lastBefore(gold, builds[1]))
            }
        }
    }

    @Test
    fun `An empty filter gives the previous build`() {
        project {
            branch {
                val builds = promotedBuilds(false, false, false)
                assertEquals(builds[1].id, lastBefore(all, builds[2])?.id)
                assertNull(lastBefore(all, builds[0]))
            }
        }
    }

    @Test
    fun `Other branches do not count`() {
        project {
            val other = branch()
            val otherBuilds = other.promotedBuilds(true)
            branch {
                val builds = promotedBuilds(false)
                assertNull(lastBefore(gold, builds[0]))
                assertNull(lastBefore(all, builds[0]))
            }
            assertEquals(1, otherBuilds.size)
        }
    }

    @Test
    fun `The count is ignored`() {
        project {
            branch {
                val builds = promotedBuilds(true, false, false, false)
                assertEquals(builds[0].id, lastBefore(gold.copy(count = 1), builds[3])?.id)
                assertEquals(builds[0].id, lastBefore(gold.copy(count = 0), builds[3])?.id)
            }
        }
    }

    @Test
    fun `The since criteria are left out of the query`() {
        project {
            branch {
                val builds = promotedBuilds(true, false, false)
                assertEquals(
                    builds[0].id,
                    lastBefore(gold.withSinceValidationStamp("NOT-THERE"), builds[2])?.id,
                )
            }
        }
    }

    @Test
    fun `A link to several builds gives one match`() {
        project {
            val target = project()
            val targetBranch = target.branch()
            val targets = (1..2).map { targetBranch.build() }
            branch {
                val linked = build()
                targets.forEach { linked.linkTo(it) }
                val selected = build()
                val filter = StandardBuildFilterData.of(10).withLinkedTo("${target.name}:*")
                assertEquals(linked.id, lastBefore(filter, selected)?.id)
            }
        }
    }

    @Test
    fun `An invalid regular expression is refused`() {
        project {
            branch {
                val builds = promotedBuilds(true, true)
                assertFailsWith<CoreBuildFilterInvalidException> {
                    lastBefore(StandardBuildFilterData.of(10).withWithDisplayName("["), builds[1])
                }
            }
        }
    }

    @Test
    fun `Distance between two builds of a branch`() {
        project {
            val other = branch()
            branch {
                val builds = promotedBuilds(false, false, false, false)
                // Builds of another branch, in between, do not count
                other.build()
                val last = build()
                assertEquals(1, coreBuildFilterRepository.countBuildsAfter(this, builds[0].id(), builds[1].id()))
                assertEquals(3, coreBuildFilterRepository.countBuildsAfter(this, builds[0].id(), builds[3].id()))
                assertEquals(4, coreBuildFilterRepository.countBuildsAfter(this, builds[0].id(), last.id()))
            }
        }
    }
}
