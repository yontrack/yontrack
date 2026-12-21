package net.nemerosa.ontrack.extension.ai.session

import io.micrometer.core.instrument.MeterRegistry
import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.metrics.AIAssistantMetrics
import net.nemerosa.ontrack.extension.ai.security.AIRoleContributor
import net.nemerosa.ontrack.it.AbstractDSLTestSupport
import net.nemerosa.ontrack.job.JobRunListener
import net.nemerosa.ontrack.job.Schedule
import net.nemerosa.ontrack.model.security.Account
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import kotlin.test.assertEquals

/**
 * Recovery of the stale turns (#2266): a session left running, whose queue message was lost, goes
 * back to idle with an error step for each of its pending turns.
 *
 * On the `mock` provider, whose first scripted reply is given to the first turn of every session.
 * The turns are processed synchronously, once the message is committed.
 *
 * Not transactional: the recovery and the turns commit their steps.
 */
@TestPropertySource(
    properties = [
        "ontrack.config.extension.ai.enabled=true",
        "ontrack.config.extension.ai.provider=mock",
        "ontrack.config.extension.ai.models=mock-stale",
        "ontrack.config.extension.ai.default-model=mock-stale",
        // One line: a property source is read as a properties file
        "ontrack.config.extension.ai.mock.script=" +
                """[{"text": "First answer.", "usage": {"inputTokens": 10, "outputTokens": 5}}, """ +
                """{"text": "Second answer.", "usage": {"inputTokens": 20, "outputTokens": 7}}]""",
        "ontrack.extension.queue.specific.ai-assistant-session.async=false",
        "ontrack.extension.queue.general.warn-if-sync=false",
    ]
)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AIAssistantStaleTurnsIT : AbstractDSLTestSupport() {

    @Autowired
    private lateinit var sessionService: AIAssistantSessionService

    @Autowired
    private lateinit var repository: AIAssistantSessionRepository

    @Autowired
    private lateinit var staleTurns: AIAssistantStaleTurns

    @Autowired
    private lateinit var meterRegistry: MeterRegistry

    @Autowired
    private lateinit var staleTurnsJob: AIAssistantStaleTurnsJob

    @Autowired
    private lateinit var queueProcessor: AIAssistantSessionQueueProcessor

    private fun assistantUser(): Account = asAdmin { doCreateAccountWithGlobalRole(AIRoleContributor.AI_ASSISTANT_USER) }

    private fun startSession(): AIAssistantSession = sessionService.startSession(TestAIAssistantDefinition.ID)

    private val stale = "This turn was interrupted before it completed, and nothing more will come of it. Send your message again."

    private fun List<AIAssistantSessionStep>.summary() = map { "${it.turn} ${it.kind} ${it.text}" }

    private fun failures(): Double =
        meterRegistry.find(AIAssistantMetrics.failures)
            .tags(
                AIAssistantMetrics.Tags.ASSISTANT, TestAIAssistantDefinition.ID,
                AIAssistantMetrics.Tags.MODEL, "mock-stale",
            )
            .counter()?.count() ?: 0.0

    @Test
    fun `A session left running with no activity for the timeout is back to idle with an error`() {
        val owner = assistantUser()
        asFixedAccount(owner) {
            val now = Time.now()
            val session = startSession()
            // A message stored, whose queue message was never dispatched
            repository.addUserMessage(session.id, "Hello", now.minusMinutes(11))
            val failuresBefore = failures()

            staleTurns.recover(now)

            val recovered = sessionService.findSession(session.id)!!
            assertEquals(AIAssistantSessionState.IDLE, recovered.state)
            assertEquals(1, recovered.completedTurn)
            assertEquals(
                listOf(
                    "1 USER_MESSAGE Hello",
                    "1 ERROR $stale",
                ),
                sessionService.getSteps(session.id).summary()
            )
            assertEquals(failuresBefore + 1, failures())
        }
    }

    @Test
    fun `A running session with a recent activity is left alone`() {
        val owner = assistantUser()
        asFixedAccount(owner) {
            val now = Time.now()
            val session = startSession()
            repository.addUserMessage(session.id, "Hello", now.minusMinutes(9))

            staleTurns.recover(now)

            assertEquals(AIAssistantSessionState.RUNNING, sessionService.findSession(session.id)?.state)
            assertEquals(listOf("1 USER_MESSAGE Hello"), sessionService.getSteps(session.id).summary())
        }
    }

    @Test
    fun `A running session processed by a replica is left alone`() {
        val owner = assistantUser()
        asFixedAccount(owner) {
            val now = Time.now()
            val session = startSession()
            repository.addUserMessage(session.id, "Hello", now.minusMinutes(11))

            // A replica holds the lock on the turns of the session
            dataSource.connection.use { connection ->
                connection.autoCommit = false
                try {
                    connection.prepareStatement("SELECT pg_advisory_xact_lock(?, hashtext(?))").use { statement ->
                        statement.setInt(1, AIAssistantSessionEngine.LOCK_CLASS)
                        statement.setString(2, session.id)
                        statement.executeQuery().close()
                    }
                    staleTurns.recover(now)
                } finally {
                    connection.rollback()
                    connection.autoCommit = true
                }
            }

            assertEquals(AIAssistantSessionState.RUNNING, sessionService.findSession(session.id)?.state)
            assertEquals(listOf("1 USER_MESSAGE Hello"), sessionService.getSteps(session.id).summary())
        }
    }

    @Test
    fun `An idle session with an old activity is left alone`() {
        val owner = assistantUser()
        asFixedAccount(owner) {
            val session = startSession()
            sessionService.sendMessage(session.id, "Hello")
            assertEquals(AIAssistantSessionState.IDLE, sessionService.findSession(session.id)?.state)
            val before = sessionService.getSteps(session.id)

            staleTurns.recover(Time.now().plusHours(1))

            assertEquals(before, sessionService.getSteps(session.id))
        }
    }

    @Test
    fun `Every pending turn of a stale session is ended`() {
        val owner = assistantUser()
        asFixedAccount(owner) {
            val now = Time.now()
            val session = startSession()
            repository.addUserMessage(session.id, "One", now.minusMinutes(13))
            repository.addUserMessage(session.id, "Two", now.minusMinutes(12))

            assertEquals(2, staleTurns.recover(now))

            val recovered = sessionService.findSession(session.id)!!
            assertEquals(AIAssistantSessionState.IDLE, recovered.state)
            assertEquals(2, recovered.completedTurn)
            assertEquals(
                listOf(
                    "1 USER_MESSAGE One",
                    "1 ERROR $stale",
                    "2 USER_MESSAGE Two",
                    "2 ERROR $stale",
                ),
                sessionService.getSteps(session.id).summary()
            )
        }
    }

    @Test
    fun `A late delivery of the lost message stores nothing`() {
        val owner = assistantUser()
        asFixedAccount(owner) {
            val now = Time.now()
            val session = startSession()
            repository.addUserMessage(session.id, "Hello", now.minusMinutes(11))
            staleTurns.recover(now)
            val before = sessionService.getSteps(session.id)

            queueProcessor.process(AIAssistantSessionQueuePayload(session.id), queueMetadata = null)

            assertEquals(before, sessionService.getSteps(session.id))
            assertEquals(0, sessionService.findSession(session.id)?.totalTokens, "No call to the model")
        }
    }

    @Test
    fun `A message sent after the recovery runs its turn`() {
        val owner = assistantUser()
        asFixedAccount(owner) {
            val now = Time.now()
            val session = startSession()
            repository.addUserMessage(session.id, "Hello", now.minusMinutes(11))
            staleTurns.recover(now)

            sessionService.sendMessage(session.id, "Again")

            val idle = sessionService.findSession(session.id)!!
            assertEquals(AIAssistantSessionState.IDLE, idle.state)
            assertEquals(2, idle.completedTurn)
            assertEquals(
                listOf(
                    "1 USER_MESSAGE",
                    "1 ERROR",
                    "2 USER_MESSAGE",
                    "2 MODEL_REPLY",
                ),
                sessionService.getSteps(session.id).map { "${it.turn} ${it.kind}" }
            )
        }
    }

    @Test
    fun `The recovery runs as a job every 5 minutes`() {
        val owner = assistantUser()
        val session = asFixedAccount(owner) {
            startSession().also {
                repository.addUserMessage(it.id, "Hello", Time.now().minusMinutes(30))
            }
        }
        val registration = staleTurnsJob.startingJobs.single()
        assertEquals(AIAssistantStaleTurnsJob.JOB_KEY, registration.job.key)
        assertEquals(Schedule.everyMinutes(5), registration.schedule)
        asAdmin {
            registration.job.task.run(JobRunListener.out())
        }
        assertEquals(AIAssistantSessionState.IDLE, repository.findSessionById(session.id)?.state)
    }
}
