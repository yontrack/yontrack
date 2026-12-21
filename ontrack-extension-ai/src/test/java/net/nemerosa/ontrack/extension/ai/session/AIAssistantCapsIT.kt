package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.events.AIAssistantEvents
import net.nemerosa.ontrack.extension.ai.metrics.AIAssistantMetrics
import net.nemerosa.ontrack.extension.ai.provider.AITokenUsage
import net.nemerosa.ontrack.extension.ai.security.AIRoleContributor
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.it.waitUntil
import net.nemerosa.ontrack.job.JobRunListener
import net.nemerosa.ontrack.model.events.Event
import net.nemerosa.ontrack.model.events.EventFilter
import net.nemerosa.ontrack.model.events.EventQueryService
import net.nemerosa.ontrack.model.security.Account
import io.micrometer.core.instrument.MeterRegistry
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.util.*
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

/**
 * Caps, daily budget, audit event and retention of the sessions, on the `mock` provider and the
 * tools of [TestAIToolsAssistantDefinition].
 *
 * The script, the same for every session - the reply to a call being given by the number of model
 * replies already in the conversation:
 *
 * - 0: three calls to `test_echo` at once, 50 tokens;
 * - 1: one more call to `test_echo`, 50 tokens;
 * - 2: a final answer, 10 tokens;
 * - 3 and after: final answers, 10 tokens.
 *
 * Each test sets the caps it checks on the configuration, which is restored after it. The turns are
 * processed synchronously, as in [AIAssistantSessionIT]. Not transactional.
 */
@TestPropertySource(
    properties = [
        "ontrack.config.extension.ai.enabled=true",
        "ontrack.config.extension.ai.provider=mock",
        "ontrack.config.extension.ai.models=mock-caps",
        // One line: a property source is read as a properties file
        "ontrack.config.extension.ai.mock.script=[" +
                """{"toolCalls": [""" +
                """{"id": "c1", "name": "test_echo", "arguments": {"text": "one"}}, """ +
                """{"id": "c2", "name": "test_echo", "arguments": {"text": "two"}}, """ +
                """{"id": "c3", "name": "test_echo", "arguments": {"text": "three"}}""" +
                """], "usage": {"inputTokens": 40, "outputTokens": 10}}, """ +
                """{"toolCalls": [{"id": "c4", "name": "test_echo", "arguments": {"text": "four"}}], "usage": {"inputTokens": 40, "outputTokens": 10}}, """ +
                """{"text": "The secret answer.", "usage": {"inputTokens": 5, "outputTokens": 5}}, """ +
                """{"text": "Again.", "usage": {"inputTokens": 5, "outputTokens": 5}}, """ +
                """{"text": "Again.", "usage": {"inputTokens": 5, "outputTokens": 5}}""" +
                "]",
        "ontrack.extension.queue.specific.ai-assistant-session.async=false",
        "ontrack.extension.queue.general.warn-if-sync=false",
    ]
)
@OptIn(ExperimentalTime::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AIAssistantCapsIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var config: AIConfigProperties

    @Autowired
    private lateinit var sessionService: AIAssistantSessionService

    @Autowired
    private lateinit var repository: AIAssistantSessionRepository

    @Autowired
    private lateinit var retention: AIAssistantSessionRetention

    @Autowired
    private lateinit var retentionJob: AIAssistantSessionRetentionJob

    @Autowired
    private lateinit var eventQueryService: EventQueryService

    @Autowired
    private lateinit var meterRegistry: MeterRegistry

    private val defaults = AIConfigProperties()

    @BeforeEach
    @AfterEach
    fun defaultCaps() {
        config.maxTurnsPerSession = defaults.maxTurnsPerSession
        config.maxToolCallsPerTurn = defaults.maxToolCallsPerTurn
        config.maxTokensPerTurn = defaults.maxTokensPerTurn
        config.dailyTokenBudget = defaults.dailyTokenBudget
        config.sessionRetention = defaults.sessionRetention
    }

    private fun assistantUser(): Account = asAdmin { doCreateAccountWithGlobalRole(AIRoleContributor.AI_ASSISTANT_USER) }

    private fun startSession(context: AIAssistantSessionContext? = null): AIAssistantSession =
        sessionService.startSession(TestAIToolsAssistantDefinition.ID, context = context)

    private fun waitForIdle(sessionId: String): AIAssistantSession {
        var session: AIAssistantSession? = null
        waitUntil("Session $sessionId idle", interval = 200.milliseconds, timeout = 120.seconds) {
            session = sessionService.findSession(sessionId)
            session?.state == AIAssistantSessionState.IDLE
        }
        return session!!
    }

    /**
     * Sends a message and returns the steps of its turn, once it is over.
     */
    private fun turn(sessionId: String, text: String): List<AIAssistantSessionStep> {
        val turn = sessionService.sendMessage(sessionId, text).lastTurn
        waitForIdle(sessionId)
        return sessionService.getSteps(sessionId).filter { it.turn == turn }
    }

    private fun List<AIAssistantSessionStep>.kinds() = map { it.kind.name }

    private fun capsReached(cap: AIAssistantCap): Double =
        meterRegistry.find(AIAssistantMetrics.capsReached)
            .tags(
                AIAssistantMetrics.Tags.ASSISTANT, TestAIToolsAssistantDefinition.ID,
                AIAssistantMetrics.Tags.PROVIDER, "mock",
                AIAssistantMetrics.Tags.MODEL, "mock-caps",
                AIAssistantMetrics.Tags.CAP, cap.name,
            )
            .counter()?.count() ?: 0.0

    @Test
    fun `The cap on the tool calls of a turn stops it before the next call`() {
        config.maxToolCallsPerTurn = 2
        val before = capsReached(AIAssistantCap.TOOL_CALLS_PER_TURN)
        asFixedAccount(assistantUser()) {
            val session = startSession()
            val steps = turn(session.id, "Hello")
            assertEquals(
                listOf("USER_MESSAGE", "MODEL_REPLY", "TOOL_RESULTS", "TOOL_RESULTS", "CAP_REACHED"),
                steps.kinds()
            )
            val cap = steps.last()
            assertEquals(AIAssistantCap.TOOL_CALLS_PER_TURN, cap.cap)
            assertEquals(
                "This answer was stopped: it reached the limit of 2 tool calls in one turn. Send a message to go on.",
                cap.text
            )
            // The session stays readable, and usable
            assertEquals(1, sessionService.findSession(session.id)?.completedTurn)
        }
        assertEquals(before + 1, capsReached(AIAssistantCap.TOOL_CALLS_PER_TURN))
    }

    @Test
    fun `The cap on the tokens of a turn stops it before the next call to the model`() {
        config.maxTokensPerTurn = 100
        asFixedAccount(assistantUser()) {
            val session = startSession()
            val steps = turn(session.id, "Hello")
            assertEquals(
                listOf(
                    "USER_MESSAGE",
                    "MODEL_REPLY", "TOOL_RESULTS", "TOOL_RESULTS", "TOOL_RESULTS",
                    "MODEL_REPLY", "TOOL_RESULTS",
                    "CAP_REACHED",
                ),
                steps.kinds()
            )
            assertEquals(AIAssistantCap.TOKENS_PER_TURN, steps.last().cap)
            assertEquals(
                "This answer was stopped: it reached the limit of 100 tokens in one turn. Send a message to go on.",
                steps.last().text
            )
            assertEquals(100, sessionService.findSession(session.id)?.totalTokens)
        }
    }

    @Test
    fun `The cap on the turns of a session answers the next message without calling the model`() {
        config.maxTurnsPerSession = 1
        asFixedAccount(assistantUser()) {
            val session = startSession()
            assertEquals("The secret answer.", turn(session.id, "Hello").last().text)
            val steps = turn(session.id, "Again")
            assertEquals(listOf("USER_MESSAGE", "CAP_REACHED"), steps.kinds())
            assertEquals(AIAssistantCap.TURNS_PER_SESSION, steps.last().cap)
            assertEquals(
                "This conversation has reached its limit of 1 turns. Start a new conversation to go on - your draft is kept.",
                steps.last().text
            )
            // Readable, all of it
            assertEquals(10, sessionService.getSteps(session.id).size)
            assertEquals(110, sessionService.findSession(session.id)?.totalTokens, "No call in the second turn")
        }
    }

    @Test
    fun `The daily budget stops the turns, and deleting a session does not restore it`() {
        config.dailyTokenBudget = 100
        asFixedAccount(assistantUser()) {
            assertEquals(100, sessionService.getDailyBudget().remaining)
            val first = startSession()
            val steps = turn(first.id, "Hello")
            assertEquals(
                listOf(
                    "USER_MESSAGE",
                    "MODEL_REPLY", "TOOL_RESULTS", "TOOL_RESULTS", "TOOL_RESULTS",
                    "MODEL_REPLY", "TOOL_RESULTS",
                    "CAP_REACHED",
                ),
                steps.kinds()
            )
            assertEquals(AIAssistantCap.DAILY_BUDGET, steps.last().cap)
            assertEquals(
                "Your daily budget of 100 tokens is used up. It is renewed at midnight UTC.",
                steps.last().text
            )
            sessionService.getDailyBudget().let { budget ->
                assertEquals(100, budget.used)
                assertEquals(0, budget.remaining)
                assertTrue(budget.exhausted)
            }

            // Deleting the session does not give the tokens back
            sessionService.deleteSession(first.id)
            assertEquals(100, sessionService.getDailyBudget().used)
            val second = startSession()
            val again = turn(second.id, "Hello again")
            assertEquals(listOf("USER_MESSAGE", "CAP_REACHED"), again.kinds())
            assertEquals(AIAssistantCap.DAILY_BUDGET, again.last().cap)
        }
    }

    @Test
    fun `The daily budget is per user`() {
        config.dailyTokenBudget = 100
        asFixedAccount(assistantUser()) {
            turn(startSession().id, "Hello")
            assertEquals(0, sessionService.getDailyBudget().remaining)
        }
        asFixedAccount(assistantUser()) {
            assertEquals(100, sessionService.getDailyBudget().remaining)
        }
    }

    @Test
    fun `GraphQL - the remaining daily budget of the current user`() {
        config.dailyTokenBudget = 1000
        asFixedAccount(assistantUser()) {
            turn(startSession().id, "Hello")
            run(
                """
                    {
                        aiAssistantDailyBudget { budget used remaining exhausted resetsAt }
                    }
                """
            ).path("aiAssistantDailyBudget").let { budget ->
                assertEquals(1000, budget.path("budget").asInt())
                assertEquals(110, budget.path("used").asInt())
                assertEquals(890, budget.path("remaining").asInt())
                assertFalse(budget.path("exhausted").asBoolean())
                assertEquals(
                    Time.now().toLocalDate().plusDays(1).atStartOfDay().toString(),
                    budget.path("resetsAt").asString().removeSuffix(":00"),
                )
            }
        }
    }

    private fun sessionEndEvents(sessionId: String): List<Event> = asAdmin {
        eventQueryService.findEvents(
            EventFilter(eventTypes = listOf(AIAssistantEvents.AI_ASSISTANT_SESSION_END.id)),
            0,
            100,
        ).pageItems.filter { it.values[AIAssistantEvents.EVENT_SESSION]?.value == sessionId }
    }

    @Test
    fun `Deleting a session records its end in the events audit, with no content`() {
        val owner = assistantUser()
        val session = asFixedAccount(owner) {
            val session = startSession(AIAssistantSessionContext("test-draft", "secret-draft"))
            turn(session.id, "My secret message")
            sessionService.deleteSession(session.id)
            session
        }
        val event = sessionEndEvents(session.id).single()
        assertEquals(owner.email, event.signature?.user?.name, "Deleted by its owner")
        assertEquals(
            mapOf(
                AIAssistantEvents.EVENT_SESSION to session.id,
                AIAssistantEvents.EVENT_OWNER to owner.email,
                AIAssistantEvents.EVENT_ASSISTANT to TestAIToolsAssistantDefinition.ID,
                AIAssistantEvents.EVENT_MODEL to "mock-caps",
                AIAssistantEvents.EVENT_TURNS to "1",
                AIAssistantEvents.EVENT_INPUT_TOKENS to "85",
                AIAssistantEvents.EVENT_OUTPUT_TOKENS to "25",
                AIAssistantEvents.EVENT_END to "DELETED",
            ),
            event.values.mapValues { it.value.value },
            "Who, which assistant, which model, the tokens and the turns - nothing else"
        )
        assertTrue(event.entities.isEmpty(), "About no entity")
        // No content: neither the message, nor the reply, nor the tools, nor the context
        val everything = event.values.values.joinToString(" ") { "${it.name} ${it.value}" }
        listOf("secret", "one", "test_echo", "test-draft").forEach {
            assertFalse(everything.contains(it), "No '$it' in the event")
        }
    }

    @Test
    fun `A session ends once`() {
        asFixedAccount(assistantUser()) {
            val session = startSession()
            sessionService.deleteSession(session.id)
            assertNull(sessionService.findSession(session.id))
        }
    }

    @Test
    fun `The feature owning a context closes its sessions, whoever owns them`() {
        val context = AIAssistantSessionContext("test-draft", UUID.randomUUID().toString())
        val first = asFixedAccount(assistantUser()) { startSession(context) }
        val second = asFixedAccount(assistantUser()) { startSession(context) }
        val other = asFixedAccount(assistantUser()) { startSession(AIAssistantSessionContext("test-draft", "other")) }

        assertEquals(2, asUser { sessionService.closeSessions(context) })

        listOf(first, second).forEach { session ->
            assertNull(repository.findSessionById(session.id))
            assertEquals("CLOSED", sessionEndEvents(session.id).single().getValue(AIAssistantEvents.EVENT_END))
        }
        assertNotNull(repository.findSessionById(other.id))
    }

    @Test
    fun `The retention deletes the idle sessions, records their expiry, and purges the old usage`() {
        val owner = assistantUser()
        val now = Time.now()
        fun session(idleDays: Long): AIAssistantSession {
            val time = now.minusDays(idleDays)
            val session = AIAssistantSession(
                id = UUID.randomUUID().toString(),
                accountId = owner.id(),
                assistant = TestAIToolsAssistantDefinition.ID,
                model = "mock-caps",
                state = AIAssistantSessionState.IDLE,
                created = time,
                lastActivity = time,
                inputTokens = 0,
                outputTokens = 0,
                context = null,
                lastTurn = 0,
                completedTurn = 0,
                lastStep = 0,
            )
            repository.createSession(session)
            return session
        }
        val expired = session(idleDays = 31)
        val kept = session(idleDays = 29)
        // Usage of three days ago, and of today
        listOf(now.minusDays(3) to 1000L, now to 7L).forEach { (time, tokens) ->
            repository.addTurnStep(
                sessionId = kept.id,
                turn = 1,
                kind = AIAssistantSessionStepKind.MODEL_REPLY,
                time = time,
                text = null,
                usage = AITokenUsage(inputTokens = tokens),
                usageRecord = AIAssistantUsageRecord(owner.id(), kept.id, "test", "mock", "mock-caps"),
                completes = true,
            )
        }
        assertEquals(1007, repository.getUsedTokens(owner.id(), now.minusDays(10)))

        val cleanup = retention.cleanup(now)

        assertTrue(cleanup.expiredSessions >= 1)
        assertTrue(cleanup.usageRecords >= 1)
        assertNull(repository.findSessionById(expired.id))
        assertNotNull(repository.findSessionById(kept.id))
        val event = sessionEndEvents(expired.id).single()
        assertEquals("EXPIRED", event.getValue(AIAssistantEvents.EVENT_END))
        assertEquals(owner.email, event.getValue(AIAssistantEvents.EVENT_OWNER))
        assertEquals(7, repository.getUsedTokens(owner.id(), now.minusDays(10)), "Old usage purged")
    }

    @Test
    fun `The retention period is the configured one`() {
        config.sessionRetention = java.time.Duration.ofDays(2)
        val owner = assistantUser()
        val session = asFixedAccount(owner) { startSession() }
        retention.cleanup(Time.now().plusDays(1))
        assertNotNull(repository.findSessionById(session.id))
        retention.cleanup(Time.now().plusDays(3))
        assertNull(repository.findSessionById(session.id))
    }

    @Test
    fun `The retention runs as a daily job`() {
        val owner = assistantUser()
        val time = Time.now().minusDays(40)
        val session = AIAssistantSession(
            id = UUID.randomUUID().toString(),
            accountId = owner.id(),
            assistant = TestAIToolsAssistantDefinition.ID,
            model = "mock-caps",
            state = AIAssistantSessionState.IDLE,
            created = time,
            lastActivity = time,
            inputTokens = 0,
            outputTokens = 0,
            context = null,
            lastTurn = 0,
            completedTurn = 0,
            lastStep = 0,
        )
        repository.createSession(session)
        val registration = retentionJob.startingJobs.single()
        assertEquals(AIAssistantSessionRetentionJob.JOB_KEY, registration.job.key)
        asAdmin {
            registration.job.task.run(JobRunListener.out())
        }
        assertNull(repository.findSessionById(session.id))
    }
}
