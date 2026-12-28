package net.nemerosa.ontrack.boot.mcp

import net.nemerosa.ontrack.boot.Application
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * The MCP server disabled, as by default (#2303): no `/mcp`, no discovery metadata. Its path is like
 * any unknown path of the API: refused without an authentication, not found with one.
 */
@SpringBootTest(
    classes = [Application::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
)
class MCPServerDisabledHttpIT : AbstractMCPHttpIT() {

    @Test
    fun `The MCP server is not found`() {
        assertEquals(404, client().post("initialize").statusCode())
    }

    @Test
    fun `The discovery metadata is not found`() {
        assertEquals(404, get("/.well-known/oauth-protected-resource").statusCode())
        assertEquals(404, get("/.well-known/oauth-protected-resource/mcp").statusCode())
    }

    @Test
    fun `The authorization server is not found`() {
        assertEquals(404, get("/.well-known/oauth-authorization-server").statusCode())
    }

    @Test
    fun `A 401 does not point at any metadata`() {
        val response = MCPHttpClient.anonymous(port).post("initialize")
        assertEquals(401, response.statusCode())
        val header = response.headers().firstValue("WWW-Authenticate").orElse("")
        assertFalse(header.contains("resource_metadata"), header)
    }
}
