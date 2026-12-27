package net.nemerosa.ontrack.boot.mcp

import net.nemerosa.ontrack.boot.Application
import net.nemerosa.ontrack.boot.support.AbstractJwtHttpIT
import net.nemerosa.ontrack.extension.ai.security.AIRoleContributor
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.security.PermissionInput
import net.nemerosa.ontrack.model.security.PermissionTargetType
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import kotlin.test.assertEquals

/**
 * The MCP server called with an OIDC JWT as a bearer token, as an MCP client gets it from the
 * identity provider through the discovery (#2303).
 */
@SpringBootTest(
    classes = [Application::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "ontrack.config.extension.mcp.enabled=true",
    ],
)
class MCPServerJwtHttpIT : AbstractJwtHttpIT() {

    @Test
    fun `A JWT is accepted, the user needing McpUse`() {
        val email = "${uid("mcp-")}@yontrack.test"
        val mcp = MCPHttpClient.bearer(port, jwt(email = email, name = "MCP user"))
        // The account is provisioned on the first call, without McpUse
        assertEquals(403, mcp.post("tools/list").statusCode())
        asAdmin {
            val account = accountService.findAccountByName(email) ?: error("Account provisioned")
            accountService.saveGlobalPermission(
                PermissionTargetType.ACCOUNT,
                account.id(),
                PermissionInput(AIRoleContributor.AI_ASSISTANT_USER),
            )
        }
        val result = mcp.callTool("graphql_query", mapOf("query" to "{ user { account { email } } }"))
        assertEquals(
            email,
            result.path("content").path(0).path("text").asString().parseAsJson().path("user").path("account").path("email").asString(),
        )
    }
}
