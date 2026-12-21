package net.nemerosa.ontrack.kdsl.acceptance.tests.ai

import net.nemerosa.ontrack.kdsl.acceptance.tests.support.uid
import net.nemerosa.ontrack.kdsl.acceptance.tests.support.waitUntil
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.AIAssistantSessionStepKind
import net.nemerosa.ontrack.kdsl.spec.Ontrack
import net.nemerosa.ontrack.kdsl.spec.admin.agents
import net.nemerosa.ontrack.kdsl.spec.extension.ai.AIAssistantSession
import net.nemerosa.ontrack.kdsl.spec.extension.ai.aiAssistant
import net.nemerosa.ontrack.kdsl.spec.extension.license.devLicense
import net.nemerosa.ontrack.kdsl.spec.generateToken
import net.nemerosa.ontrack.kdsl.spec.jobs.jobs
import net.nemerosa.ontrack.kdsl.spec.withToken
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Who may use the assistant, who sees a session, and what is left of it once it ends (#2255).
 *
 * The assistant disabled by the configuration is not tested here, the test stack enabling it: see
 * `AIDisabledIT`.
 */
class ACCDSLAIAssistantAccess : AbstractACCDSLAIAssistantTestSupport() {

    /**
     * The assistant is unavailable to this client, and every use of it is refused.
     *
     * @param session A session of somebody, which the client cannot reach either
     * @param reason Part of the message of the refusals
     */
    private fun Ontrack.assertRefused(session: AIAssistantSession, reason: String) {
        val availability = aiAssistant.availability()
        assertFalse(availability.available, "Not available")
        assertEquals(emptyList(), availability.models)
        listOf(
            { aiAssistant.startSession(WIDGET_DESIGNER) },
            { aiAssistant.dailyBudget() },
            { aiAssistant.sessions() },
            { aiAssistant.findSession(session.id) },
        ).forEach { call ->
            val ex = assertFailsWith<Exception> { call() }
            assertTrue(reason in (ex.message ?: ""), "Refused because of $reason: ${ex.message}")
        }
    }

    @Test
    fun `Without the licence, the assistant is refused to everybody`() {
        val user = assistantUser()
        val session = user.designerSession()
        ontrack.devLicense.withoutFeature(FEATURE_AI) {
            user.assertRefused(session, "Feature not allowed by the license: $FEATURE_AI")
            ontrack.assertRefused(session, "Feature not allowed by the license: $FEATURE_AI")
            assertFailsWith<Exception> { session.send("[mock:hello]") }
        }
        // Back with the licence
        assertTrue(user.aiAssistant.availability().available)
        assertEquals("Hello.", session.sendAndWait("[mock:hello]").steps.last().text)
    }

    @Test
    fun `Refused to a user without the role`() {
        val session = assistantUser().designerSession()
        val (_, participant) = user(GLOBAL_PARTICIPANT)
        participant.assertRefused(session, "AssistantUse")
    }

    @Test
    fun `Allowed to the administrator and to the holders of the role`() {
        listOf(ontrack, assistantUser()).forEach { client ->
            val availability = client.aiAssistant.availability()
            assertTrue(availability.available)
            assertEquals(listOf("mock-small", "mock-large"), availability.models)
            assertEquals("mock-small", availability.defaultModel)
        }
        // The model is chosen at the start of the session
        assertEquals("mock-large", assistantUser().designerSession(model = "mock-large").model)
    }

    @Test
    fun `Refused to an agent, even of an administrator`() {
        val session = assistantUser().designerSession()
        val agent = ontrack.agents.register(slug = uid("ai-").lowercase())
        val asAgent = ontrack.withToken(agent.generateToken("ai"))
        asAgent.assertRefused(session, "agent policy")
    }

    @Test
    fun `Refused to a read-only token of a user holding the role`() {
        val session = assistantUser().designerSession()
        val user = assistantUser()
        assertTrue(user.aiAssistant.availability().available, "Available with a full token")
        val readOnly = ontrack.withToken(user.generateToken(uid("ro-"), readOnly = true))
        readOnly.assertRefused(session, "read-only")
    }

    @Test
    fun `A session is invisible to another user and to an administrator`() {
        val owner = assistantUser()
        val draft = owner.draft()
        val session = owner.designerSession(draft).sendAndWait("[mock:hello] Hi")

        val other = assistantUser()
        listOf(other, ontrack).forEach { client ->
            assertNull(client.aiAssistant.findSession(session.id), "Not found")
            assertFalse(session.id in client.aiAssistant.sessions().map { it.id }, "Not listed")
            assertFailsWith<Exception>("No message sent to the session of somebody else") {
                client.aiAssistant.sendMessage(session.id, "Hello")
            }
            runCatching { client.aiAssistant.deleteSession(session.id) }
        }
        // ... and still there for its owner, untouched
        val seen = assertNotNull(owner.aiAssistant.findSession(session.id))
        assertEquals(session.steps, seen.steps)
        assertEquals(listOf(session.id), owner.aiAssistant.sessions().map { it.id })
    }

    @Test
    fun `The end of a session is recorded, without any content`() {
        val (account, user) = user()
        val session = user.designerSession().sendAndWait("[mock:hello] A secret message")
        session.delete()
        assertNull(user.aiAssistant.findSession(session.id), "Gone")

        val event = sessionEndEvent(session.id)
        assertEquals(account.email, event.user, "Deleted by its owner")
        assertEquals(
            mapOf(
                "SESSION" to session.id,
                "OWNER" to account.email,
                "ASSISTANT" to WIDGET_DESIGNER,
                "MODEL" to "mock-small",
                "TURNS" to "1",
                "INPUT_TOKENS" to "10",
                "OUTPUT_TOKENS" to "5",
                "END" to "DELETED",
            ),
            event.values,
        )
        listOf("A secret message", "Hello.", "widget-definition-draft").forEach { content ->
            assertFalse(content in event.message, "No content in the message: ${event.message}")
            assertFalse(event.values.values.any { content in it }, "No content in the values: ${event.values}")
        }
    }

    /**
     * The expiry itself is in `AIAssistantCapsIT`: the retention is at least one day, which no
     * acceptance test waits for.
     */
    @Test
    fun `The retention job runs, and keeps the active sessions`() {
        val user = assistantUser()
        val session = user.designerSession().sendAndWait("[mock:hello]")

        val job = assertNotNull(
            ontrack.jobs.status(category = "ai", type = "session-retention", id = "main"),
            "The retention job"
        )
        ontrack.jobs.runNow(job.id)
        waitUntil(timeout = 30_000, interval = 500, task = "Run of the retention job") {
            ontrack.jobs.status(job.id)?.let { it.runCount > job.runCount && !it.running } == true
        }
        assertNull(ontrack.jobs.status(job.id)?.lastError, "The run did not fail")
        assertNotNull(user.aiAssistant.findSession(session.id), "An active session is kept")
    }

    companion object {
        /** `Roles.GLOBAL_PARTICIPANT` */
        private const val GLOBAL_PARTICIPANT = "PARTICIPANT"

    }
}
