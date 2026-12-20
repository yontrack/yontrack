package net.nemerosa.ontrack.service.security

import net.nemerosa.ontrack.it.AbstractDSLTestSupport
import net.nemerosa.ontrack.it.AsAdminTest
import net.nemerosa.ontrack.model.security.*
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.NameDescription
import net.nemerosa.ontrack.model.structure.Signature
import net.nemerosa.ontrack.model.structure.TokenOptions
import net.nemerosa.ontrack.model.structure.TokensService
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.test.*

/**
 * The current user, narrowed to read-only by [SecurityService.asReadOnly]: same account, same grants,
 * intersected with the read-only token policy, without any token.
 */
@AsAdminTest
class ReadOnlyNarrowingIT : AbstractDSLTestSupport() {

    @Autowired
    private lateinit var tokensService: TokensService

    @Autowired
    private lateinit var authenticationStorageService: AuthenticationStorageService

    @Test
    fun `A narrowed user reads what they could read, and never more`() {
        withNoGrantViewToAll<Unit> {
            val other = project()
            project {
                val owner = asAdmin { doCreateAccountWithProjectRole(this, Roles.PROJECT_OWNER) }
                asFixedAccount(owner) {
                    securityService.asReadOnly {
                        assertEquals(owner.email, securityService.currentUser?.account?.email)
                        assertEquals(name, structureService.getProject(ID.of(id())).name)
                        assertTrue(securityService.isProjectFunctionGranted(id(), ProjectView::class.java))
                        assertFalse(securityService.isProjectFunctionGranted(other.id(), ProjectView::class.java))
                        assertFalse(structureService.findProjectByName(other.name).isPresent, "Not more than before")
                    }
                }
            }
        }
    }

    @Test
    fun `A narrowed user is refused every write through the services`() {
        project {
            branch {
                val owner = asAdmin { doCreateAccountWithProjectRole(project, Roles.PROJECT_OWNER) }
                val buildName = uid("b-")
                asFixedAccount(owner) {
                    // The owner can write
                    assertTrue(securityService.isProjectFunctionGranted(project.id(), ProjectEdit::class.java))
                    securityService.asReadOnly {
                        val ex = assertFailsWith<ReadOnlyTokenException> {
                            structureService.saveProject(project.withDescription("Changed"))
                        }
                        assertEquals("read-only context may not use ProjectEdit", ex.message)
                        assertFailsWith<ReadOnlyTokenException> {
                            structureService.newBuild(Build.of(this, NameDescription.nd(buildName, ""), Signature.of("test")))
                        }
                        assertFailsWith<ReadOnlyTokenException> {
                            securityService.checkGlobalFunction(ProjectCreation::class.java)
                        }
                        assertFailsWith<ReadOnlyTokenException> {
                            tokensService.generateNewToken(TokenOptions(name = "full"))
                        }
                    }
                }
                asAdmin {
                    assertNotEquals("Changed", structureService.getProject(project.id).description)
                    assertFalse(structureService.findBuildByName(project.name, name, buildName).isPresent)
                    assertTrue(tokensService.getTokens(owner).isEmpty())
                }
            }
        }
    }

    @Test
    fun `An administrator narrowed holds what the policy allows only`() {
        val admin = asAdmin { doCreateAccountWithGlobalRole(Roles.GLOBAL_ADMINISTRATOR) }
        asFixedAccount(admin) {
            securityService.asReadOnly {
                assertTrue(securityService.isGlobalFunctionGranted(ProjectList::class.java))
                assertFalse(securityService.isGlobalFunctionGranted(AccountManagement::class.java))
                assertFalse(securityService.isGlobalFunctionGranted(ProjectCreation::class.java))
            }
        }
    }

    @Test
    fun `The policy does not apply inside asAdmin, which stays read-only`() {
        project {
            val owner = asAdmin { doCreateAccountWithProjectRole(this, Roles.PROJECT_OWNER) }
            asFixedAccount(owner) {
                securityService.asReadOnly {
                    securityService.asAdmin {
                        assertTrue(securityService.isGlobalFunctionGranted(AccountManagement::class.java))
                        assertEquals(ReadOnlyStatus.NARROWED, securityService.currentUser?.readOnly)
                        // No token, even inside asAdmin
                        assertFailsWith<ReadOnlyTokenException> {
                            tokensService.generateNewToken(TokenOptions(name = "full"))
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `The read-only status is stored and restored across boundaries`() {
        project {
            branch {
                val owner = asAdmin { doCreateAccountWithProjectRole(project, Roles.PROJECT_OWNER) }
                val (accountId, actor, readOnly) = asFixedAccount(owner) {
                    securityService.asReadOnly {
                        Triple(
                            authenticationStorageService.getAccountId(),
                            authenticationStorageService.getActor(),
                            authenticationStorageService.getReadOnly(),
                        )
                    }
                }
                assertEquals(ReadOnlyStatus.NARROWED, readOnly)
                authenticationStorageService.withAccountId(accountId, actor, readOnly) {
                    val user = assertIs<AccountAuthenticatedUser>(securityService.currentUser)
                    assertEquals(owner.email, user.account.email)
                    assertEquals(ReadOnlyStatus.NARROWED, user.readOnly)
                    assertTrue(securityService.isProjectFunctionGranted(project.id(), ProjectView::class.java))
                    assertFailsWith<ReadOnlyTokenException> {
                        structureService.newBuild(Build.of(this, NameDescription.nd(uid("b-"), ""), Signature.of("test")))
                    }
                }
                // Not read-only by default
                authenticationStorageService.withAccountId(accountId, actor) {
                    assertNull(securityService.currentUser?.readOnly)
                    assertTrue(securityService.isProjectFunctionGranted(project.id(), BuildCreate::class.java))
                }
            }
        }
    }

    @Test
    fun `The read-only status of a user who is not narrowed is null`() {
        val account = asAdmin { doCreateAccount() }
        asFixedAccount(account) {
            assertNull(authenticationStorageService.getReadOnly())
        }
    }
}
