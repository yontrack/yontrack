package net.nemerosa.ontrack.extension.ai.agent

import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.it.AgentTestSupport
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.Roles
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.JsonNode
import kotlin.test.assertEquals

/**
 * The write modes through GraphQL (#2304): the ceiling, the mode of an account, the mode of an
 * agent set by its owner.
 */
class AgentWriteModeIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var agentTestSupport: AgentTestSupport

    @Autowired
    private lateinit var agentWriteModeService: AgentWriteModeService

    private fun withCeiling(ceiling: AgentWriteMode, code: () -> Unit) {
        withSettings<AgentWriteModeSettings> {
            asAdmin { settingsManagerService.saveSettings(AgentWriteModeSettings(mcp = ceiling)) }
            code()
        }
    }

    private fun account(): Account = asAdmin { doCreateAccountWithGlobalRole(Roles.GLOBAL_AUTOMATION) }

    private fun modes(agentId: Int? = null): JsonNode =
        run(
            """
                query(${'$'}agentId: Int) {
                    agentWriteModes(agentId: ${'$'}agentId) { channel mode ceiling effectiveMode }
                }
            """,
            mapOf("agentId" to agentId),
        ).path("agentWriteModes").path(0)

    private fun setMode(mode: AgentWriteMode, agentId: Int? = null): JsonNode =
        run(
            """
                mutation(${'$'}mode: AgentWriteMode!, ${'$'}agentId: Int) {
                    setAgentWriteMode(input: { channel: MCP, mode: ${'$'}mode, agentId: ${'$'}agentId }) {
                        errors { message }
                        writeMode { channel mode ceiling effectiveMode }
                    }
                }
            """,
            mapOf("mode" to mode.name, "agentId" to agentId),
        ).path("setAgentWriteMode")

    private fun JsonNode.assertModes(mode: String, ceiling: String, effective: String) {
        assertEquals("MCP", path("channel").asString())
        assertEquals(mode, path("mode").asString(), "mode")
        assertEquals(ceiling, path("ceiling").asString(), "ceiling")
        assertEquals(effective, path("effectiveMode").asString(), "effective mode")
    }

    @Test
    fun `By default, read-only under a read-only ceiling`() {
        withCleanSettings<AgentWriteModeSettings> {
            asFixedAccount(account()).call {
                modes().assertModes("READ_ONLY", "READ_ONLY", "READ_ONLY")
            }
        }
    }

    @Test
    fun `A user sets its mode within the ceiling, and lowering the ceiling lowers the effective mode at once`() {
        val account = account()
        withCeiling(AgentWriteMode.AUTO) {
            asFixedAccount(account).call {
                val payload = setMode(AgentWriteMode.AUTO)
                assertEquals(0, payload.path("errors").size())
                payload.path("writeMode").assertModes("AUTO", "AUTO", "AUTO")
                modes().assertModes("AUTO", "AUTO", "AUTO")
            }
            asAdmin { settingsManagerService.saveSettings(AgentWriteModeSettings(mcp = AgentWriteMode.CONFIRM)) }
            asFixedAccount(account).call {
                // The stored mode is kept, the effective one follows the ceiling
                modes().assertModes("AUTO", "CONFIRM", "CONFIRM")
                assertEquals(AgentWriteMode.CONFIRM, agentWriteModeService.getEffectiveMode(AgentChannel.MCP))
            }
        }
    }

    @Test
    fun `A mode above the ceiling is refused`() {
        withCeiling(AgentWriteMode.CONFIRM) {
            asFixedAccount(account()).call {
                val payload = setMode(AgentWriteMode.AUTO)
                assertEquals(
                    "The write mode auto is above the ceiling of the MCP channel (confirm), set by the administrators.",
                    payload.path("errors").path(0).path("message").asString(),
                )
                modes().assertModes("READ_ONLY", "CONFIRM", "READ_ONLY")
            }
        }
    }

    @Test
    fun `A read-only caller is always read-only`() {
        val account = account()
        withCeiling(AgentWriteMode.AUTO) {
            asFixedAccount(account).call {
                agentWriteModeService.setWriteMode(AgentChannel.MCP, AgentWriteMode.AUTO)
                assertEquals(AgentWriteMode.AUTO, agentWriteModeService.getEffectiveMode(AgentChannel.MCP))
                assertEquals(
                    AgentWriteMode.READ_ONLY,
                    securityService.asReadOnly { agentWriteModeService.getEffectiveMode(AgentChannel.MCP) },
                )
            }
        }
    }

    @Test
    fun `The owner sets the mode of its agent, another user cannot, and the agent cannot set its own`() {
        val owner = account()
        val agent = agentTestSupport.registerAgent(owner)
        val other = account()
        withCeiling(AgentWriteMode.AUTO) {
            asFixedAccount(owner).call {
                val payload = setMode(AgentWriteMode.AUTO, agentId = agent.account.id())
                assertEquals(0, payload.path("errors").size())
                payload.path("writeMode").assertModes("AUTO", "AUTO", "AUTO")
                modes(agentId = agent.account.id()).assertModes("AUTO", "AUTO", "AUTO")
                // Its own mode is unchanged
                modes().assertModes("READ_ONLY", "AUTO", "READ_ONLY")
            }
            asFixedAccount(other).call {
                val payload = setMode(AgentWriteMode.READ_ONLY, agentId = agent.account.id())
                assertEquals(
                    "Agent not found or not yours: ${agent.account.id()}",
                    payload.path("errors").path(0).path("message").asString(),
                )
            }
            agentTestSupport.withToken(agent.token) {
                val payload = setMode(AgentWriteMode.READ_ONLY)
                assertEquals(
                    "An agent does not set its own write mode: its owner does, on the page of the agent.",
                    payload.path("errors").path(0).path("message").asString(),
                )
                // The agent reads its own mode, set by its owner
                assertEquals(AgentWriteMode.AUTO, agentWriteModeService.getEffectiveMode(AgentChannel.MCP))
            }
            // Unchanged
            asFixedAccount(owner).call {
                modes(agentId = agent.account.id()).assertModes("AUTO", "AUTO", "AUTO")
            }
        }
    }

    @Test
    fun `An administrator sets the mode of any agent`() {
        val agent = agentTestSupport.registerAgent(account())
        withCeiling(AgentWriteMode.AUTO) {
            asAdmin {
                val payload = setMode(AgentWriteMode.CONFIRM, agentId = agent.account.id())
                assertEquals(0, payload.path("errors").size())
                payload.path("writeMode").assertModes("CONFIRM", "AUTO", "CONFIRM")
            }
        }
    }

    private fun allModes(agentId: Int? = null): Map<String, JsonNode> =
        run(
            """
                query(${'$'}agentId: Int) {
                    agentWriteModes(agentId: ${'$'}agentId) { channel mode ceiling effectiveMode }
                }
            """,
            mapOf("agentId" to agentId),
        ).path("agentWriteModes").values().associateBy { it.path("channel").asString() }

    private fun setChannelMode(channel: AgentChannel, mode: AgentWriteMode, agentId: Int? = null): JsonNode =
        run(
            """
                mutation(${'$'}channel: AgentChannel!, ${'$'}mode: AgentWriteMode!, ${'$'}agentId: Int) {
                    setAgentWriteMode(input: { channel: ${'$'}channel, mode: ${'$'}mode, agentId: ${'$'}agentId }) {
                        errors { message }
                        writeMode { channel mode ceiling effectiveMode }
                    }
                }
            """,
            mapOf("channel" to channel.name, "mode" to mode.name, "agentId" to agentId),
        ).path("setAgentWriteMode")

    @Test
    fun `The chat has its own mode and ceiling, independent of the MCP ones`() {
        withSettings<AgentWriteModeSettings> {
            asAdmin {
                settingsManagerService.saveSettings(
                    AgentWriteModeSettings(mcp = AgentWriteMode.AUTO, chat = AgentWriteMode.CONFIRM)
                )
            }
            asFixedAccount(account()).call {
                assertEquals(listOf("MCP", "CHAT"), allModes().keys.toList())
                // AUTO in the MCP client, CONFIRM in the UI
                assertEquals(0, setChannelMode(AgentChannel.MCP, AgentWriteMode.AUTO).path("errors").size())
                val chat = setChannelMode(AgentChannel.CHAT, AgentWriteMode.CONFIRM)
                assertEquals(0, chat.path("errors").size())
                assertEquals("CHAT", chat.path("writeMode").path("channel").asString())
                assertEquals(AgentWriteMode.AUTO, agentWriteModeService.getEffectiveMode(AgentChannel.MCP))
                assertEquals(AgentWriteMode.CONFIRM, agentWriteModeService.getEffectiveMode(AgentChannel.CHAT))
                // Above the ceiling of the chat, which is not the one of the MCP server
                assertEquals(
                    "The write mode auto is above the ceiling of the CHAT channel (confirm), set by the administrators.",
                    setChannelMode(AgentChannel.CHAT, AgentWriteMode.AUTO).path("errors").path(0).path("message").asString(),
                )
                val modes = allModes()
                assertEquals("AUTO", modes.getValue("MCP").path("effectiveMode").asString())
                assertEquals("CONFIRM", modes.getValue("CHAT").path("effectiveMode").asString())
                assertEquals("CONFIRM", modes.getValue("CHAT").path("ceiling").asString())
            }
        }
    }

    @Test
    fun `An agent has no mode for the chat, which it does not use`() {
        val owner = account()
        val agent = agentTestSupport.registerAgent(owner)
        withSettings<AgentWriteModeSettings> {
            asAdmin {
                settingsManagerService.saveSettings(
                    AgentWriteModeSettings(mcp = AgentWriteMode.AUTO, chat = AgentWriteMode.AUTO)
                )
            }
            asFixedAccount(owner).call {
                assertEquals(listOf("MCP"), allModes(agentId = agent.account.id()).keys.toList())
                assertEquals(
                    "An agent does not use the CHAT channel: it has no write mode for it.",
                    setChannelMode(AgentChannel.CHAT, AgentWriteMode.AUTO, agentId = agent.account.id())
                        .path("errors").path(0).path("message").asString(),
                )
            }
            agentTestSupport.withToken(agent.token) {
                assertEquals(listOf("MCP"), allModes().keys.toList())
                assertEquals(AgentWriteMode.READ_ONLY, agentWriteModeService.getEffectiveMode(AgentChannel.CHAT))
            }
        }
    }
}
