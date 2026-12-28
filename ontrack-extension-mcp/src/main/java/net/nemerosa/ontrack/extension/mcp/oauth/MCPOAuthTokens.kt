package net.nemerosa.ontrack.extension.mcp.oauth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.*

/**
 * The opaque secrets of the authorization server (#2314): access and refresh tokens, authorization
 * codes - random, 256 bits, URL-safe base64, behind a prefix saying what they are - and their
 * SHA-256 hashes, the only form ever stored. Also the PKCE `S256` verification (RFC 7636).
 */
object MCPOAuthTokens {

    /** Prefix of an access token */
    const val ACCESS_TOKEN_PREFIX = "ytat_"

    /** Prefix of a refresh token */
    const val REFRESH_TOKEN_PREFIX = "ytrt_"

    /** Prefix of an authorization code */
    const val CODE_PREFIX = "ytac_"

    /** The only PKCE method accepted */
    const val S256 = "S256"

    private val random = SecureRandom()

    private val encoder = Base64.getUrlEncoder().withoutPadding()

    /**
     * Random secret of 256 bits, URL-safe base64, behind [prefix]
     */
    fun generate(prefix: String): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return prefix + encoder.encodeToString(bytes)
    }

    /**
     * Random identifier, URL-safe base64 of [bytes] random bytes - the client ID of a registration
     */
    fun randomId(bytes: Int = 16): String {
        val buffer = ByteArray(bytes)
        random.nextBytes(buffer)
        return encoder.encodeToString(buffer)
    }

    /**
     * SHA-256 of a secret, in lower-case hexadecimal - the form under which it is stored
     */
    fun hash(secret: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(secret.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /**
     * Verifier syntax of RFC 7636 §4.1: 43 to 128 characters among `[A-Za-z0-9-._~]`
     */
    private val VERIFIER = Regex("^[A-Za-z0-9._~-]{43,128}$")

    /**
     * Challenge syntax for `S256`: the URL-safe base64 of a SHA-256, without padding - 43 characters
     */
    private val S256_CHALLENGE = Regex("^[A-Za-z0-9_-]{43}$")

    /**
     * Whether a code challenge has the form of an `S256` one
     */
    fun isS256Challenge(challenge: String): Boolean = S256_CHALLENGE.matches(challenge)

    /**
     * Whether a code verifier matches an `S256` challenge: `BASE64URL(SHA256(ASCII(verifier)))`,
     * compared in constant time
     */
    fun verifyS256(verifier: String, challenge: String): Boolean {
        if (!VERIFIER.matches(verifier)) return false
        val computed = encoder.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        )
        return MessageDigest.isEqual(
            computed.toByteArray(Charsets.US_ASCII),
            challenge.toByteArray(Charsets.US_ASCII),
        )
    }

    /**
     * `S256` challenge of a verifier - for the clients of the tests
     */
    fun s256Challenge(verifier: String): String =
        encoder.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
}
