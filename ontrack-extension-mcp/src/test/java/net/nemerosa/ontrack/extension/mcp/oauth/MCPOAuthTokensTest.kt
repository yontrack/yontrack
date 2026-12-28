package net.nemerosa.ontrack.extension.mcp.oauth

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class MCPOAuthTokensTest {

    @Test
    fun `A secret has its prefix and 256 bits of URL-safe base64`() {
        val token = MCPOAuthTokens.generate(MCPOAuthTokens.ACCESS_TOKEN_PREFIX)
        assertTrue(token.startsWith("ytat_"))
        val random = token.removePrefix("ytat_")
        assertEquals(43, random.length)
        assertTrue(random.all { it.isLetterOrDigit() || it == '-' || it == '_' }, random)
        assertNotEquals(token, MCPOAuthTokens.generate(MCPOAuthTokens.ACCESS_TOKEN_PREFIX))
    }

    @Test
    fun `The hash is the SHA-256 in hexadecimal`() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            MCPOAuthTokens.hash("abc"),
        )
    }

    @Test
    fun `S256 verification with the example of RFC 7636`() {
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val challenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
        assertEquals(challenge, MCPOAuthTokens.s256Challenge(verifier))
        assertTrue(MCPOAuthTokens.isS256Challenge(challenge))
        assertTrue(MCPOAuthTokens.verifyS256(verifier, challenge))
    }

    @Test
    fun `S256 verification refuses a wrong verifier`() {
        val challenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
        assertFalse(MCPOAuthTokens.verifyS256("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXX", challenge))
    }

    @Test
    fun `S256 verification refuses a verifier of the wrong syntax`() {
        // The plain method: the verifier given as its own challenge
        val short = "too-short"
        assertFalse(MCPOAuthTokens.verifyS256(short, MCPOAuthTokens.s256Challenge(short)))
        val invalid = "a".repeat(42) + "!"
        assertFalse(MCPOAuthTokens.verifyS256(invalid, MCPOAuthTokens.s256Challenge(invalid)))
    }

    @Test
    fun `A plain challenge is not an S256 one`() {
        assertFalse(MCPOAuthTokens.isS256Challenge("plain-challenge"))
        assertFalse(MCPOAuthTokens.isS256Challenge("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM="))
    }
}
