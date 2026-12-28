package net.nemerosa.ontrack.kdsl.acceptance.tests.ai

import net.nemerosa.ontrack.kdsl.acceptance.tests.support.uid
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.AIAssistantSessionStepKind
import net.nemerosa.ontrack.kdsl.spec.extension.ai.AIAssistantSessionContext
import net.nemerosa.ontrack.kdsl.spec.extension.ai.aiAssistant
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The chat (#2309): the conversations of the current user, with their titles, their deletion, and
 * the page a message is sent about. The script is `chat`, in `compose/ai/mock-scripts.json`.
 */
class ACCDSLAIChat : AbstractACCDSLAIAssistantTestSupport() {

    @Test
    fun `The conversations of the current user only, by title, and their deletion`() {
        val (_, owner) = user()
        val (_, other) = user()
        val othersSession = other.aiAssistant.startSession(CHAT).also { it.sendAndWait("[mock:chat] other things") }

        val first = owner.aiAssistant.startSession(CHAT)
        val reply = first.sendAndWait("[mock:chat] this build")
        assertEquals(
            listOf(AIAssistantSessionStepKind.USER_MESSAGE, AIAssistantSessionStepKind.MODEL_REPLY),
            reply.steps.map { it.kind }
        )
        assertTrue("| unit-tests | PASSED |" in (reply.steps.last().text ?: ""), "A Markdown table")
        val second = owner.aiAssistant.startSession(CHAT)
        // Another assistant
        owner.designerSession()

        val sessions = owner.aiAssistant.sessions(assistant = CHAT)
        assertEquals(listOf(second.id, first.id), sessions.map { it.id })
        assertNull(sessions[0].title, "No message yet")
        assertEquals("[mock:chat] this build", sessions[1].title)
        assertTrue(othersSession.id !in sessions.map { it.id })

        // Somebody else's conversation can be neither read nor deleted
        assertNull(owner.aiAssistant.findSession(othersSession.id))
        assertFailsWith<Exception> { owner.aiAssistant.deleteSession(othersSession.id) }

        first.delete()
        assertEquals(listOf(second.id), owner.aiAssistant.sessions(assistant = CHAT).map { it.id })
        assertEquals(othersSession.id, other.aiAssistant.findSession(othersSession.id)?.id)
    }

    @Test
    fun `A message is sent with the page the user is on, and the conversation goes on without it`() {
        val project = ontrack.createProject(uid("p_"), "")
        cleanups += { project.delete() }
        val session = assistantUser().aiAssistant.startSession(CHAT)
        val context = AIAssistantSessionContext(type = "PROJECT", id = project.id.toString())
        session.sendAndWait("[mock:chat] this project", context = context)
        val after = session.sendAndWait("What's the weather in Paris?")
        val messages = after.steps.filter { it.kind == AIAssistantSessionStepKind.USER_MESSAGE }
        assertEquals(listOf(context, null), messages.map { it.context })
        assertEquals(
            "I can only help with Yontrack: projects, branches, builds, promotions and validations.",
            after.turn(2).last().text
        )
    }

    @Test
    fun `A message about something else than a page is refused`() {
        val session = assistantUser().aiAssistant.startSession(CHAT)
        assertFailsWith<Exception> {
            session.send("[mock:chat] hi", context = AIAssistantSessionContext(type = DRAFT_CONTEXT, id = "1"))
        }
        assertEquals(0, session.refresh()?.steps?.size)
    }

    companion object {
        /** `ChatAIAssistantDefinition.ID` */
        const val CHAT = "chat"
    }
}
