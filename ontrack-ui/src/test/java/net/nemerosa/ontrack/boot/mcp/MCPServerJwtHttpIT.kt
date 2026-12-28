package net.nemerosa.ontrack.boot.mcp

import net.nemerosa.ontrack.boot.Application
import net.nemerosa.ontrack.boot.support.AbstractJwtHttpIT
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The MCP server called with an OIDC JWT of the identity provider as a bearer token: refused since
 * Yontrack is the authorization server of its MCP clients (#2314, ADR 0028), while the rest of the
 * API still accepts it.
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
    fun `A JWT of the identity provider is refused on the MCP server, pointing at the metadata`() {
        val jwt = jwt(email = "${uid("mcp-")}@yontrack.test", name = "MCP user")
        val response = MCPHttpClient.bearer(port, jwt).post("tools/list")
        assertEquals(401, response.statusCode())
        val header = response.headers().firstValue("WWW-Authenticate").orElse("")
        assertTrue(header.contains("""error="invalid_token""""), header)
        assertTrue(header.contains("""resource_metadata="http://localhost:$port/.well-known/oauth-protected-resource/mcp""""), header)
    }

    @Test
    fun `The same JWT is accepted by the GraphQL API`() {
        val jwt = jwt(email = "${uid("mcp-")}@yontrack.test", name = "MCP user")
        val response = client.send(
            HttpRequest.newBuilder(URI("http://localhost:$port/graphql"))
                .header("Authorization", "Bearer $jwt")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""{"query": "{ user { account { email } } }"}"""))
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, response.statusCode(), response.body())
    }
}
