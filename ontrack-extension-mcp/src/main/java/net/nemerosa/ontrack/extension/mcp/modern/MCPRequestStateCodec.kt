package net.nemerosa.ontrack.extension.mcp.modern

import io.modelcontextprotocol.modern.server.HmacRequestStateCodec
import io.modelcontextprotocol.modern.server.McpRequestContext
import io.modelcontextprotocol.modern.server.RequestStateCodec
import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.mcp.MCPJson
import net.nemerosa.ontrack.extension.mcp.MCPTools
import net.nemerosa.ontrack.model.security.ConfidentialStore
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration

/**
 * Seals the `requestState` of the approval in the client (#2306, ADR 0027) - the ID of the pending
 * agent action - with the SDK's [HmacRequestStateCodec]:
 *
 * - signed (not encrypted) with an HMAC key kept in the [ConfidentialStore], generated on first use,
 *   so that every replica opens what another sealed;
 * - bound to the account of the caller ([MCPTools.CONTEXT_ACCOUNT_ID] in the transport context), to
 *   the method and to the tool;
 * - expiring after `ontrack.config.extension.ai.agent-actions.expiry`, as the actions do.
 *
 * When the store has no key and refuses to store one - the read-only `secret` store - the approval in
 * the client is off ([available] is false): every client gets the `pending` response, and a warning
 * is logged once. The store is asked again after [retryInterval], as for the instance key of the
 * audit trail.
 *
 * The codec has no replay protection: an action is decided once by its conditional update (#2305).
 */
@Component
class MCPRequestStateCodec(
    private val confidentialStore: ConfidentialStore,
    private val config: AIConfigProperties,
) : RequestStateCodec {

    private val logger = LoggerFactory.getLogger(MCPRequestStateCodec::class.java)

    /**
     * Clock of the expiry - for the tests
     */
    internal var clock: Clock = Clock.systemUTC()

    /**
     * Time before the store is asked again for a key it could not give
     */
    internal var retryInterval: Duration = Duration.ofMinutes(1)

    @Volatile
    private var key: ByteArray? = null

    @Volatile
    private var failedAt: Long? = null

    @Volatile
    private var warned = false

    /**
     * Whether a key is there: the approval in the client is possible
     */
    val available: Boolean get() = obtainKey() != null

    override fun seal(ctx: McpRequestContext, state: String): String {
        val key = obtainKey() ?: throw IllegalStateException("No key to seal the request state of the MCP server")
        return codec(key).seal(ctx, state)
    }

    override fun open(ctx: McpRequestContext, sealed: String): String? =
        obtainKey()?.let { codec(it).open(ctx, sealed) }

    private fun codec(key: ByteArray): HmacRequestStateCodec =
        HmacRequestStateCodec.builder()
            .key(key)
            .ttl(config.agentActions.expiry)
            .principalExtractor { it.get(MCPTools.CONTEXT_ACCOUNT_ID) as? String }
            .clock(clock)
            .jsonMapper(MCPJson.mapper)
            .build()

    private fun obtainKey(): ByteArray? {
        key?.let { return it }
        synchronized(this) {
            key?.let { return it }
            val failedAt = this.failedAt
            if (failedAt != null && System.nanoTime() - failedAt < retryInterval.toNanos()) {
                return null
            }
            val obtained = try {
                confidentialStore.load(STORE_KEY) ?: generateKey()
            } catch (e: Exception) {
                warnOnce("the key cannot be read from the confidential store (${e.message})")
                null
            }
            if (obtained != null) {
                this.key = obtained
                this.failedAt = null
            } else {
                this.failedAt = System.nanoTime()
            }
            return obtained
        }
    }

    /**
     * Generates and stores a key, then reads it back: when several replicas generate one at the same
     * time, each uses the one which was stored last.
     */
    private fun generateKey(): ByteArray? {
        val generated = confidentialStore.randomBytes(KEY_SIZE)
        try {
            confidentialStore.store(STORE_KEY, generated)
        } catch (e: Exception) {
            warnOnce("no key is provisioned under $STORE_KEY and the confidential store refuses to store one (${e.message})")
            return null
        }
        logger.info("[mcp] Key of the request state generated")
        return confidentialStore.load(STORE_KEY) ?: generated
    }

    private fun warnOnce(reason: String) {
        if (!warned) {
            warned = true
            logger.warn("[mcp] The approval in the MCP client is off - every client approves on the page of the agent actions: $reason")
        }
    }

    companion object {
        /**
         * Key of the HMAC key in the confidential store
         */
        const val STORE_KEY = "mcp.request-state.hmac"

        private const val KEY_SIZE = 32
    }
}
