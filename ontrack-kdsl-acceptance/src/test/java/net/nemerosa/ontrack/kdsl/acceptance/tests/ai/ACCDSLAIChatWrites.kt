package net.nemerosa.ontrack.kdsl.acceptance.tests.ai

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.kdsl.acceptance.tests.mcp.ACCDSLMCPWriteModes
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.AIAssistantSessionStepKind
import net.nemerosa.ontrack.kdsl.spec.Ontrack
import net.nemerosa.ontrack.kdsl.spec.extension.ai.aiAssistant
import net.nemerosa.ontrack.kdsl.spec.settings.SettingsInterface
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The changes of the chat (#2311), through GraphQL: the user sets the write mode of the chat within
 * its ceiling, asks for a build, which waits as a pending action, approves it as its card does, and
 * the follow-up turn reacts to it. The script is `chat-write`, in `compose/ai/mock-scripts.json`.
 *
 * The acceptance tests do not depend on the extension: the IDs of the settings are spelled out here.
 */
class ACCDSLAIChatWrites : AbstractACCDSLAIAssistantTestSupport() {

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class AgentWriteModeSettings(
        val mcp: String = "READ_ONLY",
        val chat: String = "READ_ONLY",
    )

    private val ceiling: SettingsInterface<AgentWriteModeSettings>
        get() = SettingsInterface(
            connector = ontrack.connector,
            id = "agent-write-modes",
            type = AgentWriteModeSettings::class,
        )

    private fun Ontrack.graphql(query: String, variables: Map<String, Any?> = emptyMap()): JsonNode {
        val response = connector.post(
            "/graphql",
            headers = mapOf("Content-Type" to "application/json"),
            body = mapOf("query" to query, "variables" to variables).asJson().toString(),
        ).body.asJson()
        assertTrue(response.path("errors").isMissingNode || response.path("errors").isEmpty, response.toString())
        return response.path("data")
    }

    private fun Ontrack.setChatMode(mode: String): JsonNode =
        graphql(
            """
                mutation(${'$'}mode: AgentWriteMode!) {
                    setAgentWriteMode(input: { channel: CHAT, mode: ${'$'}mode }) {
                        errors { message }
                        writeMode { channel mode ceiling effectiveMode }
                    }
                }
            """.trimIndent(),
            mapOf("mode" to mode),
        ).path("setAgentWriteMode")

    @Test
    fun `The chat mode is set within its ceiling, and a change of the chat is approved through GraphQL`() {
        ceiling.with({ it.copy(chat = "CONFIRM") }) {
            val (_, user) = user(AI_ASSISTANT_USER, ACCDSLMCPWriteModes.AUTOMATION)
            // Above the ceiling
            assertEquals(
                "The write mode auto is above the ceiling of the CHAT channel (confirm), set by the administrators.",
                user.setChatMode("AUTO").path("errors").path(0).path("message").asString(),
            )
            val set = user.setChatMode("CONFIRM")
            assertEquals(0, set.path("errors").size(), set.toString())
            assertEquals("CONFIRM", set.path("writeMode").path("effectiveMode").asString())
            // Independent of the MCP mode
            val modes = user.graphql("{ agentWriteModes { channel effectiveMode } }").path("agentWriteModes")
                .values().associate { it.path("channel").asString() to it.path("effectiveMode").asString() }
            assertEquals(mapOf("MCP" to "READ_ONLY", "CHAT" to "CONFIRM"), modes)

            project {
                branch("main") {
                    val session = user.aiAssistant.startSession(CHAT)
                    val asked = session.sendAndWait("[mock:chat-write] ${project.name}")
                    assertEquals(AIAssistantSessionStepKind.PENDING_ACTION, asked.steps.last().kind, asked.summary())
                    assertEquals(null, ontrack.findBuildByName(project.name, name, "1.0"), "Nothing created yet")

                    val steps = user.graphql(
                        """{ aiAssistantSession(id: "${session.id}") { steps { kind actionId agentAction { id status channel tool summary } } } }"""
                    ).path("aiAssistantSession").path("steps")
                    val pending = steps.values().single { it.path("kind").asString() == "PENDING_ACTION" }
                    val id = pending.path("actionId").asString()
                    assertEquals("PENDING", pending.path("agentAction").path("status").asString())
                    assertEquals("CHAT", pending.path("agentAction").path("channel").asString())
                    assertEquals("create_build", pending.path("agentAction").path("tool").asString())
                    // On the page of the agent actions too
                    assertTrue(
                        user.graphql("{ pendingAgentActions { id channel } }").path("pendingAgentActions")
                            .values().any { it.path("id").asString() == id && it.path("channel").asString() == "CHAT" }
                    )

                    // Approved, as on the card
                    val approval = user.graphql(
                        """mutation { approveAgentAction(input: {id: "$id"}) { errors { message } action { status } } }"""
                    ).path("approveAgentAction")
                    assertEquals("EXECUTED", approval.path("action").path("status").asString(), approval.toString())
                    assertEquals("1.0", ontrack.findBuildByName(project.name, name, "1.0")?.name)

                    // The follow-up turn
                    val after = session.waitForIdle()
                    val turn = after.steps.filter { it.turn == 2 }
                    assertEquals(
                        listOf(AIAssistantSessionStepKind.ACTION_OUTCOME, AIAssistantSessionStepKind.MODEL_REPLY),
                        turn.map { it.kind },
                        after.summary(),
                    )
                    assertEquals("I have taken the outcome of the change into account.", turn.last().text)
                }
            }
        }
    }

    companion object {
        /** `ChatAIAssistantDefinition.ID` */
        const val CHAT = "chat"
    }
}
