package net.nemerosa.ontrack.extension.mcp

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The `Origin` check of the MCP server (#2306): no `Origin` is accepted, a present one only when it
 * is one of the allowed origins, compared on scheme, host and port.
 */
class MCPOriginsTest {

    private val origins = MCPOrigins(
        listOf(
            "https://yontrack.example.com/",
            "https://Inspector.Example.com:8443/some/path",
            " http://localhost:6274 ",
            "",
        )
    )

    @Test
    fun `Normalisation keeps the scheme, the host and a non-default port`() {
        assertEquals("https://yontrack.example.com", MCPOrigins.normalise("https://yontrack.example.com"))
        assertEquals("https://yontrack.example.com", MCPOrigins.normalise("https://yontrack.example.com/"))
        assertEquals("https://yontrack.example.com", MCPOrigins.normalise("HTTPS://YonTrack.Example.COM"))
        assertEquals("https://yontrack.example.com", MCPOrigins.normalise("https://yontrack.example.com:443"))
        assertEquals("http://yontrack.example.com", MCPOrigins.normalise("http://yontrack.example.com:80/"))
        assertEquals("http://yontrack.example.com:8080", MCPOrigins.normalise("http://yontrack.example.com:8080"))
        assertEquals("https://yontrack.example.com", MCPOrigins.normalise("https://yontrack.example.com/ui/?x=1#y"))
        assertEquals("http://[::1]:3000", MCPOrigins.normalise("http://[::1]:3000"))
    }

    @Test
    fun `Normalisation of what is no origin`() {
        assertNull(MCPOrigins.normalise(""))
        assertNull(MCPOrigins.normalise("   "))
        assertNull(MCPOrigins.normalise("null"))
        assertNull(MCPOrigins.normalise("yontrack.example.com"))
        assertNull(MCPOrigins.normalise("http://"))
        assertNull(MCPOrigins.normalise("not a URL at all"))
    }

    @Test
    fun `No Origin is accepted`() {
        assertTrue(origins.isAllowed(null))
        assertTrue(MCPOrigins(emptyList()).isAllowed(null))
    }

    @Test
    fun `An allowed origin is accepted, whatever its spelling`() {
        assertTrue(origins.isAllowed("https://yontrack.example.com"))
        assertTrue(origins.isAllowed("https://YONTRACK.example.com:443"))
        assertTrue(origins.isAllowed("https://inspector.example.com:8443"))
        assertTrue(origins.isAllowed("http://localhost:6274"))
    }

    @Test
    fun `Any other origin is refused`() {
        assertFalse(origins.isAllowed("https://evil.example.com"))
        // Another scheme or another port is another origin
        assertFalse(origins.isAllowed("http://yontrack.example.com"))
        assertFalse(origins.isAllowed("https://yontrack.example.com:8443"))
        assertFalse(origins.isAllowed("https://inspector.example.com"))
        // A suffix is not a match
        assertFalse(origins.isAllowed("https://yontrack.example.com.evil.example.com"))
        // The opaque origin of a sandboxed frame or a file
        assertFalse(origins.isAllowed("null"))
        assertFalse(origins.isAllowed(""))
        // Nothing allowed: any present origin is refused
        assertFalse(MCPOrigins(emptyList()).isAllowed("https://yontrack.example.com"))
    }
}
