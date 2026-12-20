package net.nemerosa.ontrack.graphql.security

import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.it.AsAdminTest
import net.nemerosa.ontrack.model.security.Roles
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * A user narrowed to read-only by `SecurityService.asReadOnly` runs the queries, and is refused
 * every mutation, exactly as a read-only token.
 */
@AsAdminTest
class ReadOnlyNarrowingGraphQLIT : AbstractQLKTITSupport() {

    @Test
    fun `A narrowed user runs a query`() {
        project {
            val owner = asAdmin { doCreateAccountWithProjectRole(this, Roles.PROJECT_OWNER) }
            asFixedAccount(owner) {
                securityService.asReadOnly {
                    run("""{ project(id: ${id}) { name } }""") { data ->
                        assertEquals(name, data.path("project").path("name").asString())
                    }
                    run("{ user { tokenReadOnly } }") { data ->
                        assertTrue(data.path("user").path("tokenReadOnly").isNull, "No token")
                    }
                }
            }
        }
    }

    @Test
    fun `A narrowed user is refused every mutation`() {
        project {
            val owner = asAdmin { doCreateAccountWithProjectRole(this, Roles.PROJECT_OWNER) }
            asFixedAccount(owner) {
                securityService.asReadOnly {
                    runWithError(
                        """mutation { updateProject(input: {id: ${id}, description: "Changed"}) { errors { message } } }""",
                        errorMessage = "read-only context may not run a mutation",
                    )
                }
            }
            assertNotEquals("Changed", asAdmin { structureService.getProject(id).description })
        }
    }

    @Test
    fun `A narrowed user is refused a mutation even inside asAdmin`() {
        project {
            val owner = asAdmin { doCreateAccountWithProjectRole(this, Roles.PROJECT_OWNER) }
            asFixedAccount(owner) {
                securityService.asReadOnly {
                    securityService.asAdmin {
                        runWithError(
                            """mutation { updateProject(input: {id: ${id}, description: "Changed"}) { errors { message } } }""",
                            errorMessage = "read-only context may not run a mutation",
                        )
                    }
                }
            }
            assertNotEquals("Changed", asAdmin { structureService.getProject(id).description })
        }
    }
}
