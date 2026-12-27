package net.nemerosa.ontrack.extension.mcp.modern

import io.modelcontextprotocol.modern.server.McpRequestContexts
import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.mcp.MCPTools
import net.nemerosa.ontrack.model.security.AbstractConfidentialStore
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The request state of the approval in the client (#2306): signed with a key of the confidential
 * store, shared by the replicas, bound to the account and to the tool, expiring with the actions.
 */
class MCPRequestStateCodecTest {

    private open class MemoryStore : AbstractConfidentialStore() {
        val keys = ConcurrentHashMap<String, ByteArray>()
        var stores = 0
        override fun store(key: String, payload: ByteArray) {
            stores++
            keys[key] = payload
        }

        override fun load(key: String): ByteArray? = keys[key]
    }

    /** A store which refuses writes, like the `secret` store */
    private class ReadOnlyStore : MemoryStore() {
        override fun store(key: String, payload: ByteArray) {
            throw IllegalStateException("Read-only store")
        }
    }

    private val config = AIConfigProperties().apply {
        agentActions.expiry = Duration.ofMinutes(10)
    }

    private fun ctx(account: Int = 1, tool: String = "promote_build") =
        McpRequestContexts.toolCall(tool, mapOf(MCPTools.CONTEXT_ACCOUNT_ID to account.toString()))

    @Test
    fun `The key is generated on first use and stored, and another codec on the same store opens the state`() {
        val store = MemoryStore()
        val codec = MCPRequestStateCodec(store, config)
        assertTrue(codec.available)
        assertEquals(1, store.stores)
        val sealed = codec.seal(ctx(), "action-id")
        // Another replica
        val other = MCPRequestStateCodec(store, config)
        assertEquals("action-id", other.open(ctx(), sealed))
        assertEquals(1, store.stores, "The key is not generated twice")
    }

    @Test
    fun `A state is bound to the account and to the tool`() {
        val codec = MCPRequestStateCodec(MemoryStore(), config)
        val sealed = codec.seal(ctx(), "action-id")
        assertNull(codec.open(ctx(account = 2), sealed))
        assertNull(codec.open(ctx(tool = "create_build"), sealed))
        assertNull(codec.open(ctx(), sealed.dropLast(2) + "xx"))
    }

    @Test
    fun `A state expires with the actions`() {
        val codec = MCPRequestStateCodec(MemoryStore(), config)
        val start = Instant.parse("2026-12-27T10:00:00Z")
        codec.clock = Clock.fixed(start, ZoneOffset.UTC)
        val sealed = codec.seal(ctx(), "action-id")
        codec.clock = Clock.fixed(start.plus(Duration.ofMinutes(9)), ZoneOffset.UTC)
        assertEquals("action-id", codec.open(ctx(), sealed))
        codec.clock = Clock.fixed(start.plus(Duration.ofMinutes(11)), ZoneOffset.UTC)
        assertNull(codec.open(ctx(), sealed))
    }

    @Test
    fun `A provisioned key is used as it is`() {
        val store = MemoryStore()
        store.keys[MCPRequestStateCodec.STORE_KEY] = ByteArray(32) { it.toByte() }
        val codec = MCPRequestStateCodec(store, config)
        assertTrue(codec.available)
        assertEquals(0, store.stores)
    }

    @Test
    fun `A read-only store without a key turns the approval in the client off`() {
        val codec = MCPRequestStateCodec(ReadOnlyStore(), config)
        assertFalse(codec.available)
        assertFailsWith<IllegalStateException> { codec.seal(ctx(), "action-id") }
        assertNull(codec.open(ctx(), "anything.at-all"))
    }

    @Test
    fun `A read-only store with a provisioned key is fine`() {
        val store = ReadOnlyStore()
        store.keys[MCPRequestStateCodec.STORE_KEY] = ByteArray(32) { it.toByte() }
        val codec = MCPRequestStateCodec(store, config)
        assertTrue(codec.available)
        assertEquals("action-id", codec.open(ctx(), codec.seal(ctx(), "action-id")))
    }
}
