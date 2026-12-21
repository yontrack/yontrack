package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.AIModelNotAllowedException
import net.nemerosa.ontrack.extension.ai.license.AILicensedFeatureProvider.Companion.FEATURE_AI
import net.nemerosa.ontrack.extension.ai.security.AIRoleContributor
import net.nemerosa.ontrack.extension.license.DevLicenseService
import net.nemerosa.ontrack.extension.license.control.LicenseFeatureException
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.it.waitUntil
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.ReadOnlyStatus
import net.nemerosa.ontrack.model.security.Roles
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.access.AccessDeniedException
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.JsonNode
import java.util.UUID
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

/**
 * Assistant sessions on the `mock` provider, whose two scripted replies are given to the first and
 * second turns of every session; a third turn exhausts the script and fails.
 *
 * The turns are processed synchronously, once the message is committed: the listeners of the queues
 * of the other test contexts, with other scripts, would otherwise take them. The order of the turns,
 * and the redelivery, do not depend on the queue: the processing is under a lock on the session, and
 * reads what is stored.
 *
 * Not transactional: the turns are processed once the message is committed.
 */
@TestPropertySource(
    properties = [
        "ontrack.config.extension.ai.enabled=true",
        "ontrack.config.extension.ai.provider=mock",
        "ontrack.config.extension.ai.models=mock-small,mock-large",
        "ontrack.config.extension.ai.default-model=mock-small",
        // One line: a property source is read as a properties file
        "ontrack.config.extension.ai.mock.script=" +
                """[{"text": "First answer.", "usage": {"inputTokens": 10, "outputTokens": 5}}, """ +
                """{"text": "Second answer.", "usage": {"inputTokens": 20, "outputTokens": 7}}]""",
        "ontrack.extension.queue.specific.ai-assistant-session.async=false",
        "ontrack.extension.queue.general.warn-if-sync=false",
    ]
)
@OptIn(ExperimentalTime::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AIAssistantSessionIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var sessionService: AIAssistantSessionService

    @Autowired
    private lateinit var repository: AIAssistantSessionRepository

    @Autowired
    private lateinit var queueProcessor: AIAssistantSessionQueueProcessor

    @Autowired
    private lateinit var testAssistant: TestAIAssistantDefinition

    @Autowired
    private lateinit var devLicenseService: DevLicenseService

    @Autowired
    private lateinit var retention: AIAssistantSessionRetention

    private fun assistantUser(): Account = asAdmin { doCreateAccountWithGlobalRole(AIRoleContributor.AI_ASSISTANT_USER) }

    private fun startSession(context: AIAssistantSessionContext? = null): AIAssistantSession =
        sessionService.startSession(TestAIAssistantDefinition.ID, context = context)

    /**
     * Waits for the session to be idle, its last turn being over.
     */
    private fun waitForIdle(sessionId: String): AIAssistantSession {
        var session: AIAssistantSession? = null
        waitUntil("Session $sessionId idle", interval = 200.milliseconds, timeout = 60.seconds) {
            session = sessionService.findSession(sessionId)
            session?.state == AIAssistantSessionState.IDLE
        }
        return session!!
    }

    private fun List<AIAssistantSessionStep>.summary() = map { "${it.turn} ${it.kind} ${it.text}" }

    @Test
    fun `GraphQL - a multi-turn conversation, run as the owner, read-only`() {
        val owner = assistantUser()
        asFixedAccount(owner) {
            val sessionId = run(
                """
                    mutation {
                        startAIAssistantSession(input: {assistant: "test", context: {type: "widget-definition-draft", id: "d-1"}}) {
                            errors { message }
                            session { id assistant model state totalTokens turns context { type id } steps { number } }
                        }
                    }
                """
            ).path("startAIAssistantSession").let { payload ->
                assertTrue(payload.path("errors").isNull || payload.path("errors").isEmpty, "No error")
                val session = payload.path("session")
                assertEquals("test", session.path("assistant").asString())
                assertEquals("mock-small", session.path("model").asString())
                assertEquals("IDLE", session.path("state").asString())
                assertEquals(0, session.path("totalTokens").asInt())
                assertEquals(0, session.path("turns").asInt(), "No turn yet")
                assertEquals("widget-definition-draft", session.path("context").path("type").asString())
                assertEquals("d-1", session.path("context").path("id").asString())
                assertEquals(0, session.path("steps").size())
                session.path("id").asString()
            }

            send(sessionId, "Hello")
            waitForIdle(sessionId)
            send(sessionId, "And then?")
            waitForIdle(sessionId)

            val session = run(
                """
                    query(${'$'}id: String!) {
                        aiAssistantSession(id: ${'$'}id) {
                            state inputTokens outputTokens totalTokens turns
                            steps { number turn kind text inputTokens outputTokens timestamp toolCalls { id } toolResults { toolCallId } }
                        }
                    }
                """,
                mapOf("id" to sessionId)
            ).path("aiAssistantSession")
            assertEquals("IDLE", session.path("state").asString())
            assertEquals(30, session.path("inputTokens").asInt())
            assertEquals(12, session.path("outputTokens").asInt())
            assertEquals(42, session.path("totalTokens").asInt())
            assertEquals(2, session.path("turns").asInt())
            val steps = session.path("steps").values().toList()
            assertEquals(
                listOf(
                    "1 1 USER_MESSAGE Hello",
                    "2 1 MODEL_REPLY First answer.",
                    "3 2 USER_MESSAGE And then?",
                    "4 2 MODEL_REPLY Second answer.",
                ),
                steps.map { step(it) }
            )
            assertEquals(10, steps[1].path("inputTokens").asInt())
            assertEquals(5, steps[1].path("outputTokens").asInt())
            assertEquals(0, steps[0].path("inputTokens").asInt())

            // Polling
            val since = run(
                """
                    query(${'$'}id: String!) {
                        aiAssistantSession(id: ${'$'}id) { steps(since: 2) { number } }
                    }
                """,
                mapOf("id" to sessionId)
            ).path("aiAssistantSession").path("steps").values().map { it.path("number").asInt() }
            assertEquals(listOf(3, 4), since)

            // Listing, filtered by context
            val listed = run(
                """{
                    all: aiAssistantSessions { id }
                    about: aiAssistantSessions(context: {type: "widget-definition-draft", id: "d-1"}) { id }
                    other: aiAssistantSessions(context: {type: "widget-definition-draft", id: "d-2"}) { id }
                }"""
            )
            assertEquals(listOf(sessionId), listed.path("all").values().map { it.path("id").asString() })
            assertEquals(listOf(sessionId), listed.path("about").values().map { it.path("id").asString() })
            assertEquals(0, listed.path("other").size())
        }
        // The turns ran as the owner, narrowed to read-only
        assertEquals(ReadOnlyStatus.NARROWED, testAssistant.turns[owner.id()])
    }

    private fun send(sessionId: String, text: String) {
        val payload = run(
            """
                mutation(${'$'}sessionId: String!, ${'$'}text: String!) {
                    sendAIAssistantMessage(input: {sessionId: ${'$'}sessionId, text: ${'$'}text}) {
                        errors { message }
                        session { id }
                    }
                }
            """,
            mapOf("sessionId" to sessionId, "text" to text)
        ).path("sendAIAssistantMessage")
        assertTrue(payload.path("errors").isNull || payload.path("errors").isEmpty, "No error: $payload")
        assertEquals(sessionId, payload.path("session").path("id").asString())
    }

    private fun step(node: JsonNode) =
        "${node.path("number").asInt()} ${node.path("turn").asInt()} ${node.path("kind").asString()} ${node.path("text").asString()}"

    @Test
    fun `Two messages sent at once are processed in order`() {
        val owner = assistantUser()
        val session = asFixedAccount(owner) { startSession() }
        val barrier = CyclicBarrier(2)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val futures = listOf("A", "B").map { text ->
                executor.submit {
                    asFixedAccount(owner) {
                        barrier.await(30, TimeUnit.SECONDS)
                        sessionService.sendMessage(session.id, text)
                    }
                }
            }
            futures.forEach { it.get(120, TimeUnit.SECONDS) }
        } finally {
            executor.shutdownNow()
        }
        asFixedAccount(owner) {
            val idle = waitForIdle(session.id)
            assertEquals(2, idle.lastTurn)
            assertEquals(2, idle.completedTurn)
            val steps = sessionService.getSteps(session.id)
            val first = steps.first { it.turn == 1 }.text
            val second = steps.first { it.turn == 2 }.text
            assertEquals(setOf("A", "B"), setOf(first, second))
            // Whatever the order of the messages, each turn gets the reply following the previous turns
            assertEquals(
                listOf(
                    "1 USER_MESSAGE $first",
                    "1 MODEL_REPLY First answer.",
                    "2 USER_MESSAGE $second",
                    "2 MODEL_REPLY Second answer.",
                ),
                steps.summary()
            )
            // Numbered in the order they were stored
            assertEquals(setOf(1, 2, 3, 4), steps.map { it.number }.toSet())
        }
    }

    @Test
    fun `A failing turn is stored as an error, and the session is idle again`() {
        val owner = assistantUser()
        asFixedAccount(owner) {
            val session = startSession()
            sessionService.sendMessage(session.id, "One")
            waitForIdle(session.id)
            sessionService.sendMessage(session.id, "Two")
            waitForIdle(session.id)
            sessionService.sendMessage(session.id, "Three")
            val idle = waitForIdle(session.id)
            assertEquals(42, idle.totalTokens, "An error uses no token")
            assertEquals(3, idle.completedTurn)
            val steps = sessionService.getSteps(session.id)
            assertEquals(
                listOf(
                    "1 USER_MESSAGE One",
                    "1 MODEL_REPLY First answer.",
                    "2 USER_MESSAGE Two",
                    "2 MODEL_REPLY Second answer.",
                    "3 USER_MESSAGE Three",
                    "3 ERROR The mock AI script has 2 replies, and the conversation asks for reply #3.",
                ),
                steps.summary()
            )
        }
    }

    @Test
    fun `A redelivered message does not duplicate the steps`() {
        val owner = assistantUser()
        asFixedAccount(owner) {
            val session = startSession()
            sessionService.sendMessage(session.id, "Hello")
            waitForIdle(session.id)
            val before = sessionService.getSteps(session.id)
            assertEquals(2, before.size)

            // Redelivery of the message once its turn is over
            queueProcessor.process(AIAssistantSessionQueuePayload(session.id), queueMetadata = null)
            assertEquals(before, sessionService.getSteps(session.id))
            assertEquals(15, sessionService.findSession(session.id)?.totalTokens)
        }
    }

    @Test
    fun `A turn interrupted before its reply is processed once by the redelivery`() {
        val owner = assistantUser()
        asFixedAccount(owner) {
            val session = startSession()
            // A message stored, whose processing was lost
            repository.addUserMessage(session.id, "Hello", Time.now())
            assertEquals(AIAssistantSessionState.RUNNING, sessionService.findSession(session.id)?.state)

            // Delivered twice
            queueProcessor.process(AIAssistantSessionQueuePayload(session.id), queueMetadata = null)
            queueProcessor.process(AIAssistantSessionQueuePayload(session.id), queueMetadata = null)

            assertEquals(
                listOf(
                    "1 USER_MESSAGE Hello",
                    "1 MODEL_REPLY First answer.",
                ),
                sessionService.getSteps(session.id).summary()
            )
            val idle = waitForIdle(session.id)
            assertEquals(15, idle.totalTokens)
        }
    }

    @Test
    fun `Another user cannot read, write nor delete the session`() {
        val owner = assistantUser()
        val session = asFixedAccount(owner) { startSession() }
        asFixedAccount(assistantUser()) {
            assertCannotAccess(session.id)
        }
        asFixedAccount(owner) {
            assertNotNull(sessionService.findSession(session.id), "Still there for its owner")
            assertTrue(sessionService.getSteps(session.id).isEmpty(), "No message was sent")
        }
    }

    @Test
    fun `An administrator cannot read, write nor delete the session`() {
        val owner = assistantUser()
        val session = asFixedAccount(owner) { startSession() }
        asFixedAccount(asAdmin { doCreateAccountWithGlobalRole(Roles.GLOBAL_ADMINISTRATOR) }) {
            assertCannotAccess(session.id)
        }
        asFixedAccount(owner) {
            assertNotNull(sessionService.findSession(session.id), "Still there for its owner")
        }
    }

    private fun assertCannotAccess(sessionId: String) {
        assertNull(sessionService.findSession(sessionId))
        assertTrue(sessionService.findSessions().none { it.id == sessionId })
        assertThrows<AIAssistantSessionNotFoundException> { sessionService.getSteps(sessionId) }
        assertThrows<AIAssistantSessionNotFoundException> { sessionService.sendMessage(sessionId, "Hi") }
        assertThrows<AIAssistantSessionNotFoundException> { sessionService.deleteSession(sessionId) }
        run(
            """
                query(${'$'}id: String!) { aiAssistantSession(id: ${'$'}id) { id } }
            """,
            mapOf("id" to sessionId)
        ) { data ->
            assertTrue(data.path("aiAssistantSession").isNull, "Not visible")
        }
        val deletion = run(
            """
                mutation(${'$'}id: String!) { deleteAIAssistantSession(input: {id: ${'$'}id}) { errors { message } } }
            """,
            mapOf("id" to sessionId)
        ).path("deleteAIAssistantSession")
        assertEquals(
            "No assistant session found with ID $sessionId.",
            deletion.path("errors").path(0).path("message").asString()
        )
    }

    @Test
    fun `The owner deletes the session, with its steps`() {
        val owner = assistantUser()
        asFixedAccount(owner) {
            val session = startSession()
            sessionService.sendMessage(session.id, "Hello")
            waitForIdle(session.id)
            sessionService.deleteSession(session.id)
            assertNull(sessionService.findSession(session.id))
            assertTrue(repository.findSteps(session.id).isEmpty(), "Steps deleted")
        }
    }

    @Test
    fun `The model is chosen among the allowed ones`() {
        asFixedAccount(assistantUser()) {
            assertEquals("mock-large", sessionService.startSession(TestAIAssistantDefinition.ID, model = "mock-large").model)
            assertEquals("mock-small", sessionService.startSession(TestAIAssistantDefinition.ID).model)
            assertThrows<AIModelNotAllowedException> {
                sessionService.startSession(TestAIAssistantDefinition.ID, model = "gpt-unknown")
            }
        }
    }

    @Test
    fun `An unknown assistant is refused`() {
        asFixedAccount(assistantUser()) {
            val ex = assertThrows<AIAssistantNotFoundException> { sessionService.startSession("unknown") }
            assertEquals("No AI assistant has the ID `unknown`.", ex.message)
        }
    }

    @Test
    fun `Entry points refused when the licence does not allow the assistant`() {
        val owner = assistantUser()
        val session = asFixedAccount(owner) { startSession() }
        devLicenseService.setFeatureEnabled(FEATURE_AI, false)
        try {
            asFixedAccount(owner) {
                assertEntryPointsRefused<LicenseFeatureException>(session.id)
            }
        } finally {
            devLicenseService.setFeatureEnabled(FEATURE_AI, true)
        }
    }

    @Test
    fun `Entry points refused to a user who may not use the assistant`() {
        val owner = assistantUser()
        val session = asFixedAccount(owner) { startSession() }
        asAccountWithGlobalRole(Roles.GLOBAL_PARTICIPANT) {
            assertEntryPointsRefused<AccessDeniedException>(session.id)
        }
    }

    private inline fun <reified E : Throwable> assertEntryPointsRefused(sessionId: String) {
        assertThrows<E> { startSession() }
        assertThrows<E> { sessionService.sendMessage(sessionId, "Hi") }
        assertThrows<E> { sessionService.findSession(sessionId) }
        assertThrows<E> { sessionService.getSteps(sessionId) }
        assertThrows<E> { sessionService.findSessions() }
        assertThrows<E> { sessionService.hasExpiredSession(AIAssistantSessionContext(type = "test-context", id = "x")) }
        assertThrows<E> { sessionService.deleteSession(sessionId) }
    }

    @Test
    fun `A turn fails when the owner may no longer use the assistant`() {
        val owner = assistantUser()
        asFixedAccount(owner) {
            val session = startSession()
            repository.addUserMessage(session.id, "Hello", Time.now())
            devLicenseService.setFeatureEnabled(FEATURE_AI, false)
            try {
                queueProcessor.process(AIAssistantSessionQueuePayload(session.id), queueMetadata = null)
            } finally {
                devLicenseService.setFeatureEnabled(FEATURE_AI, true)
            }
            val idle = waitForIdle(session.id)
            assertEquals(0, idle.totalTokens)
            assertEquals(
                listOf(
                    "1 USER_MESSAGE Hello",
                    "1 ERROR Feature not allowed by the license: extension.ai",
                ),
                sessionService.getSteps(session.id).summary()
            )
        }
    }

    private fun uniqueContext() = AIAssistantSessionContext(type = "test-context", id = UUID.randomUUID().toString())

    /**
     * A session idle for [idleDays], stored as it is - with a message when [withTurn].
     */
    private fun idleSession(owner: Account, context: AIAssistantSessionContext?, idleDays: Long = 31, withTurn: Boolean = true): AIAssistantSession {
        val time = Time.now().minusDays(idleDays)
        val session = AIAssistantSession(
            id = UUID.randomUUID().toString(),
            accountId = owner.id(),
            assistant = TestAIAssistantDefinition.ID,
            model = "mock-small",
            state = AIAssistantSessionState.IDLE,
            created = time,
            lastActivity = time,
            inputTokens = 0,
            outputTokens = 0,
            context = context,
            lastTurn = 0,
            completedTurn = 0,
            lastStep = 0,
        )
        repository.createSession(session)
        if (withTurn) {
            repository.addUserMessage(session.id, "Hello", time)
        }
        return session
    }

    @Test
    fun `The expiry of a session with a context and a turn is recorded for its owner, until a session starts on the context`() {
        val owner = assistantUser()
        val other = assistantUser()
        val expired = uniqueContext()
        val noTurn = uniqueContext()
        idleSession(owner, expired)
        idleSession(owner, noTurn, withTurn = false)
        idleSession(owner, context = null)

        retention.cleanup()

        asFixedAccount(owner) {
            assertTrue(sessionService.hasExpiredSession(expired), "Expiry recorded")
            assertFalse(sessionService.hasExpiredSession(noTurn), "No expiry recorded for a session with no turn")
        }
        asFixedAccount(other) {
            assertFalse(sessionService.hasExpiredSession(expired), "The expiry is recorded for the owner only")
        }
        asFixedAccount(owner) {
            startSession(expired)
            assertFalse(sessionService.hasExpiredSession(expired), "Expiry forgotten once a session starts")
        }
    }

    @Test
    fun `A session deleted by its owner or closed is not recorded as expired, and closing forgets an expiry`() {
        val owner = assistantUser()
        val deleted = uniqueContext()
        asFixedAccount(owner) {
            val session = startSession(deleted)
            sessionService.sendMessage(session.id, "Hello")
            waitForIdle(session.id)
            sessionService.deleteSession(session.id)
            assertFalse(sessionService.hasExpiredSession(deleted), "No expiry recorded on a deletion")
        }

        val closed = uniqueContext()
        idleSession(owner, closed)
        retention.cleanup()
        asFixedAccount(owner) {
            assertTrue(sessionService.hasExpiredSession(closed))
        }
        sessionService.closeSessions(closed)
        asFixedAccount(owner) {
            assertFalse(sessionService.hasExpiredSession(closed), "Expiry forgotten when the context is closed")
        }
    }

    @Test
    fun `The retention forgets the expiries older than the retention period`() {
        val owner = assistantUser()
        val old = uniqueContext()
        val recent = uniqueContext()
        val now = Time.now()
        repository.recordExpiredSession(owner.id(), old, now.minusDays(31))
        repository.recordExpiredSession(owner.id(), recent, now.minusDays(29))

        val cleanup = retention.cleanup(now)

        assertTrue(cleanup.expiredSessionRecords >= 1)
        asFixedAccount(owner) {
            assertFalse(sessionService.hasExpiredSession(old), "Old expiry forgotten")
            assertTrue(sessionService.hasExpiredSession(recent), "Recent expiry kept")
        }
    }

    @Test
    fun `GraphQL - whether a session about a context expired`() {
        val owner = assistantUser()
        val expired = uniqueContext()
        val other = uniqueContext()
        idleSession(owner, expired)
        retention.cleanup()
        asFixedAccount(owner) {
            fun query(context: AIAssistantSessionContext) = run(
                """
                    query(${'$'}type: String!, ${'$'}id: String!) {
                        aiAssistantExpiredSession(context: {type: ${'$'}type, id: ${'$'}id})
                    }
                """,
                mapOf("type" to context.type, "id" to context.id),
            ).path("aiAssistantExpiredSession").asBoolean()
            assertTrue(query(expired))
            assertFalse(query(other))
        }
    }
}
