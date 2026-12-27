package net.nemerosa.ontrack.extension.mcp.modern

import io.modelcontextprotocol.modern.server.McpRequestContexts
import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.mcp.MCPTools
import net.nemerosa.ontrack.it.AbstractDSLTestSupport
import net.nemerosa.ontrack.model.security.ConfidentialStore
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The request state of the approval in the client (#2306) with the confidential store of the
 * instance: a state sealed by the bean is opened by a codec built afresh on the same store -
 * standing for another replica.
 */
class MCPRequestStateCodecIT : AbstractDSLTestSupport() {

    @Autowired
    private lateinit var codec: MCPRequestStateCodec

    @Autowired
    private lateinit var confidentialStore: ConfidentialStore

    @Autowired
    private lateinit var aiConfigProperties: AIConfigProperties

    @Test
    fun `A state sealed by one server is opened by another, the key read from the confidential store`() {
        val ctx = McpRequestContexts.toolCall("promote_build", mapOf(MCPTools.CONTEXT_ACCOUNT_ID to "42"))
        assertTrue(codec.available)
        val sealed = codec.seal(ctx, "action-id")
        assertNotNull(confidentialStore.load(MCPRequestStateCodec.STORE_KEY), "The key is in the store")
        val replica = MCPRequestStateCodec(confidentialStore, aiConfigProperties)
        assertEquals("action-id", replica.open(ctx, sealed))
    }
}
