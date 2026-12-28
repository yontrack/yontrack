package net.nemerosa.ontrack.extension.mcp.oauth

import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.model.security.Roles
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The MCP server disabled, as by default (#2314): the GraphQL of the authorization server is still
 * there, the list of the grants empty and the authorization requests refused, so that the UI can ask
 * whatever the configuration.
 */
class MCPOAuthDisabledIT : AbstractQLKTITSupport() {

    @Test
    fun `The authorization server is not available`() {
        val account = asAdmin { doCreateAccountWithGlobalRole(Roles.GLOBAL_READ_ONLY) }
        val available = asFixedAccount(account).call { run("{ mcpOAuthAvailable }").path("mcpOAuthAvailable") }
        assertTrue(available.isBoolean)
        assertFalse(available.asBoolean())
    }

    @Test
    fun `The grants are an empty list`() {
        val account = asAdmin { doCreateAccountWithGlobalRole(Roles.GLOBAL_READ_ONLY) }
        val grants = asFixedAccount(account).call {
            run("{ mcpOAuthGrants { id } }").path("mcpOAuthGrants")
        }
        assertTrue(grants.isArray)
        assertEquals(0, grants.size())
    }

    @Test
    fun `An authorization request is refused on the page`() {
        val error = asAdmin {
            run(
                """
                    {
                        mcpOAuthAuthorizationCheck(input: {clientId: "x", redirectUri: "https://c.example.com/cb", responseType: "code"}) {
                            request { scope }
                            error { code redirectUri }
                        }
                    }
                """
            ).path("mcpOAuthAuthorizationCheck")
        }
        assertTrue(error.path("request").isNull)
        assertEquals("temporarily_unavailable", error.path("error").path("code").asString())
        assertTrue(error.path("error").path("redirectUri").isNull)
    }
}
