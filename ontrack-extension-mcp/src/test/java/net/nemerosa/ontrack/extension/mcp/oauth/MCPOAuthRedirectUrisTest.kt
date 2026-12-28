package net.nemerosa.ontrack.extension.mcp.oauth

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MCPOAuthRedirectUrisTest {

    @Test
    fun `https and loopback http redirect URIs are accepted`() {
        listOf(
            "https://claude.ai/api/mcp/auth_callback",
            "http://localhost:33418/callback",
            "http://127.0.0.1:6274/oauth/callback",
            "http://[::1]:8080/cb",
            "cursor://anysphere.cursor-mcp/oauth/callback",
        ).forEach { assertNull(MCPOAuthRedirectUris.problem(it, emptyList()), it) }
    }

    @Test
    fun `Other redirect URIs are refused`() {
        listOf(
            "",
            "http://evil.example.com/callback",
            "https://claude.ai/callback#fragment",
            "/relative/callback",
            "javascript:alert(1)",
            "data:text/html,hello",
            "file:///etc/passwd",
            "https://" + "a".repeat(2000) + ".com/",
        ).forEach { assertNotNull(MCPOAuthRedirectUris.problem(it, emptyList()), it) }
    }

    @Test
    fun `The allow-list of hosts`() {
        val allowed = listOf("claude.ai", "LOCALHOST")
        assertNull(MCPOAuthRedirectUris.problem("https://claude.ai/cb", allowed))
        assertNull(MCPOAuthRedirectUris.problem("http://localhost:1234/cb", allowed))
        assertNotNull(MCPOAuthRedirectUris.problem("https://other.example.com/cb", allowed))
        assertNotNull(MCPOAuthRedirectUris.problem("http://127.0.0.1:1234/cb", allowed))
        assertTrue(MCPOAuthRedirectUris.isHostAllowed("https://any.example.com/cb", emptyList()))
        assertFalse(MCPOAuthRedirectUris.isHostAllowed("https://any.example.com/cb", allowed))
    }

    @Test
    fun `Matching is exact, but for the port of a loopback URI`() {
        val declared = listOf("https://claude.ai/cb", "http://127.0.0.1:1000/callback")
        assertTrue(MCPOAuthRedirectUris.matches(declared, "https://claude.ai/cb"))
        assertFalse(MCPOAuthRedirectUris.matches(declared, "https://claude.ai/cb/"))
        assertFalse(MCPOAuthRedirectUris.matches(declared, "https://claude.ai/other"))
        assertTrue(MCPOAuthRedirectUris.matches(declared, "http://127.0.0.1:2000/callback"))
        assertFalse(MCPOAuthRedirectUris.matches(declared, "http://127.0.0.1:2000/other"))
        assertFalse(MCPOAuthRedirectUris.matches(declared, "http://localhost:1000/callback"))
    }

    @Test
    fun `Parameters are appended to the query`() {
        assertEquals(
            "https://claude.ai/cb?code=ytac_x&state=a+b%26c",
            MCPOAuthRedirectUris.withParameters("https://claude.ai/cb", mapOf("code" to "ytac_x", "state" to "a b&c")),
        )
        assertEquals(
            "https://claude.ai/cb?x=1&code=c",
            MCPOAuthRedirectUris.withParameters("https://claude.ai/cb?x=1", mapOf("code" to "c", "state" to null)),
        )
    }

    @Test
    fun `Host of a redirect URI`() {
        assertEquals("claude.ai", MCPOAuthRedirectUris.hostOf("https://claude.ai/cb"))
        assertEquals("127.0.0.1", MCPOAuthRedirectUris.hostOf("http://127.0.0.1:1000/cb"))
    }
}
