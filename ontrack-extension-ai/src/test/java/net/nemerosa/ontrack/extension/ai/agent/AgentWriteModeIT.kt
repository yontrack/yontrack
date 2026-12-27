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
}
