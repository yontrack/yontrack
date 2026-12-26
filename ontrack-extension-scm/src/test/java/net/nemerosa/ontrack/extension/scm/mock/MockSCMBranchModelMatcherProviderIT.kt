package net.nemerosa.ontrack.extension.scm.mock

import net.nemerosa.ontrack.extension.scm.branching.BranchingModelProperty
import net.nemerosa.ontrack.extension.scm.branching.BranchingModelPropertyType
import net.nemerosa.ontrack.it.AbstractDSLTestSupport
import net.nemerosa.ontrack.model.structure.BranchModelMatcherService
import net.nemerosa.ontrack.model.support.NameValue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * A project on the mock SCM has a branch model only when it says which one, through its branching
 * model property: the tests and the demo can then have branches outside of it, without every
 * project on the mock SCM getting the default model.
 */
class MockSCMBranchModelMatcherProviderIT : AbstractDSLTestSupport() {

    @Autowired
    private lateinit var mockSCMTester: MockSCMTester

    @Autowired
    private lateinit var branchModelMatcherService: BranchModelMatcherService

    @Test
    fun `A project on the mock SCM with a branching model matches its branches on their SCM branch`() {
        asAdmin {
            mockSCMTester.withMockSCMRepository {
                project {
                    val main = branch("main") { configureMockSCMBranch("main") }
                    val release = branch("release-1.0") { configureMockSCMBranch("release/1.0") }
                    val feature = branch("feature-x") { configureMockSCMBranch("feature/x") }
                    val noScm = branch("no-scm")
                    setProperty(
                        this, BranchingModelPropertyType::class.java, BranchingModelProperty(
                            listOf(
                                NameValue("Development", "main"),
                                NameValue("Releases", "release/.*"),
                            )
                        )
                    )

                    val matcher = assertNotNull(branchModelMatcherService.getBranchModelMatcher(this))
                    assertEquals(
                        mapOf("main" to true, "release-1.0" to true, "feature-x" to false, "no-scm" to false),
                        listOf(main, release, feature, noScm).associate { it.name to matcher.matches(it) }
                    )
                }
            }
        }
    }

    @Test
    fun `A project on the mock SCM without any branching model has no branch model`() {
        asAdmin {
            mockSCMTester.withMockSCMRepository {
                project {
                    branch("feature-x") { configureMockSCMBranch("feature/x") }
                    assertNull(branchModelMatcherService.getBranchModelMatcher(this))
                }
            }
        }
    }

    @Test
    fun `A project with a branching model but not on the mock SCM has no branch model`() {
        asAdmin {
            project {
                branch("feature-x")
                setProperty(
                    this, BranchingModelPropertyType::class.java, BranchingModelProperty(
                        listOf(NameValue("Development", "main"))
                    )
                )
                assertNull(branchModelMatcherService.getBranchModelMatcher(this))
            }
        }
    }
}
