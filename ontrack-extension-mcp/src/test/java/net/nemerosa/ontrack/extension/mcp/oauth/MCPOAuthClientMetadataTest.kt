package net.nemerosa.ontrack.extension.mcp.oauth

import net.nemerosa.ontrack.json.parseAsJson
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MCPOAuthClientMetadataTest {

    private val url = "https://client.example.com/oauth/metadata.json"

    @Test
    fun `A valid metadata document`() {
        val metadata = MCPOAuthClientMetadata.parseDocument(
            url,
            """
                {
                    "client_id": "$url",
                    "client_name": "Example",
                    "client_uri": "https://client.example.com",
                    "redirect_uris": ["https://client.example.com/callback"],
                    "token_endpoint_auth_method": "none",
                    "grant_types": ["authorization_code", "refresh_token"],
                    "response_types": ["code"]
                }
            """.parseAsJson(),
            emptyList(),
        )
        assertEquals("Example", metadata.clientName)
        assertEquals("https://client.example.com", metadata.clientUri)
        assertNull(metadata.logoUri)
        assertEquals(listOf("https://client.example.com/callback"), metadata.redirectUris)
    }

    @Test
    fun `The client_id of a document must be its URL`() {
        val error = assertThrows<MCPOAuthException> {
            MCPOAuthClientMetadata.parseDocument(
                url,
                """{"client_id": "https://other.example.com/metadata.json", "redirect_uris": ["https://client.example.com/cb"]}""".parseAsJson(),
                emptyList(),
            )
        }
        assertEquals(MCPOAuthErrors.INVALID_CLIENT, error.error)
    }

    @Test
    fun `Redirect URIs are required and validated`() {
        assertEquals(
            MCPOAuthErrors.INVALID_REDIRECT_URI,
            assertThrows<MCPOAuthException> {
                MCPOAuthClientMetadata.parse("""{"client_name": "x"}""".parseAsJson(), emptyList())
            }.error,
        )
        assertEquals(
            MCPOAuthErrors.INVALID_REDIRECT_URI,
            assertThrows<MCPOAuthException> {
                MCPOAuthClientMetadata.parse("""{"redirect_uris": ["http://evil.example.com/cb"]}""".parseAsJson(), emptyList())
            }.error,
        )
        assertEquals(
            MCPOAuthErrors.INVALID_REDIRECT_URI,
            assertThrows<MCPOAuthException> {
                MCPOAuthClientMetadata.parse("""{"redirect_uris": ["https://evil.example.com/cb"]}""".parseAsJson(), listOf("claude.ai"))
            }.error,
        )
    }

    @Test
    fun `Only public clients`() {
        listOf(
            """{"redirect_uris": ["https://c.example.com/cb"], "token_endpoint_auth_method": "client_secret_basic"}""",
            """{"redirect_uris": ["https://c.example.com/cb"], "client_secret": "s"}""",
            """{"redirect_uris": ["https://c.example.com/cb"], "grant_types": ["client_credentials"]}""",
            """{"redirect_uris": ["https://c.example.com/cb"], "grant_types": ["refresh_token"]}""",
            """{"redirect_uris": ["https://c.example.com/cb"], "response_types": ["token"]}""",
        ).forEach { json ->
            assertEquals(
                MCPOAuthErrors.INVALID_CLIENT_METADATA,
                assertThrows<MCPOAuthException> { MCPOAuthClientMetadata.parse(json.parseAsJson(), emptyList()) }.error,
                json,
            )
        }
    }

    @Test
    fun `Grant and response types the server does not support are ignored, when the code flow is among them (#2315)`() {
        // The metadata document of claude.ai, as of 2026-12-29
        val metadata = MCPOAuthClientMetadata.parseDocument(
            "https://claude.ai/oauth/mcp-oauth-client-metadata",
            """
                {
                    "client_id": "https://claude.ai/oauth/mcp-oauth-client-metadata",
                    "client_name": "Claude",
                    "client_uri": "https://claude.ai",
                    "redirect_uris": ["https://claude.ai/api/mcp/auth_callback"],
                    "grant_types": ["authorization_code", "refresh_token", "urn:ietf:params:oauth:grant-type:jwt-bearer"],
                    "response_types": ["code"],
                    "token_endpoint_auth_method": "none"
                }
            """.trimIndent().parseAsJson(),
            emptyList(),
        )
        assertEquals("Claude", metadata.clientName)
        assertEquals(listOf("https://claude.ai/api/mcp/auth_callback"), metadata.redirectUris)
        MCPOAuthClientMetadata.parse(
            """{"redirect_uris": ["https://c.example.com/cb"], "response_types": ["code", "code id_token"]}""".parseAsJson(),
            emptyList(),
        )
    }

    @Test
    fun `Document URLs`() {
        assertTrue(MCPOAuthClientMetadata.isDocumentUrl(url, allowHttp = false))
        assertFalse(MCPOAuthClientMetadata.isDocumentUrl("https://client.example.com", allowHttp = false))
        assertFalse(MCPOAuthClientMetadata.isDocumentUrl("https://client.example.com/", allowHttp = false))
        assertFalse(MCPOAuthClientMetadata.isDocumentUrl("https://client.example.com/a#b", allowHttp = false))
        assertFalse(MCPOAuthClientMetadata.isDocumentUrl("https://u:p@client.example.com/a", allowHttp = false))
        assertFalse(MCPOAuthClientMetadata.isDocumentUrl("https://client.example.com/a/../b", allowHttp = false))
        assertFalse(MCPOAuthClientMetadata.isDocumentUrl("http://client.example.com/metadata.json", allowHttp = false))
        assertTrue(MCPOAuthClientMetadata.isDocumentUrl("http://client.example.com/metadata.json", allowHttp = true))
        assertFalse(MCPOAuthClientMetadata.isDocumentUrl("Tk3kFuK2Bq8rl-HbSFwxHg", allowHttp = true))
    }

    @Test
    fun `Cache duration from the Cache-Control header, bounded by the maximum`() {
        val max = Duration.ofHours(24)
        assertEquals(max, MCPOAuthClientMetadata.cacheDuration(null, max))
        assertEquals(Duration.ofSeconds(3600), MCPOAuthClientMetadata.cacheDuration("public, max-age=3600", max))
        assertEquals(max, MCPOAuthClientMetadata.cacheDuration("max-age=999999", max))
        assertEquals(Duration.ZERO, MCPOAuthClientMetadata.cacheDuration("no-store", max))
        assertEquals(Duration.ZERO, MCPOAuthClientMetadata.cacheDuration("no-cache, max-age=60", max))
        assertEquals(max, MCPOAuthClientMetadata.cacheDuration("public", max))
    }
}
