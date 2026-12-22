package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.metrics.AIAssistantMeters
import net.nemerosa.ontrack.extension.ai.metrics.AIAssistantMetricsSource
import net.nemerosa.ontrack.job.Job
import net.nemerosa.ontrack.job.JobCategory
import net.nemerosa.ontrack.job.JobKey
import net.nemerosa.ontrack.job.JobRegistration
import net.nemerosa.ontrack.job.JobRun
import net.nemerosa.ontrack.job.Schedule
import net.nemerosa.ontrack.model.support.JobProvider
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDateTime

/**
 * Recovery of the stale turns (#2266): a session left running, with no activity for
 * [AIConfigProperties.turnTimeout], has its pending turns ended with an
 * [ERROR][AIAssistantSessionStepKind.ERROR] step each, so that it is idle again and its user can send
 * a message. Its queue message was lost - never dispatched, or acked without the turn being over.
 *
 * A session whose turns a replica is processing - it holds the advisory lock of the turns
 * ([AIAssistantSessionEngine.LOCK_CLASS]) - is left alone, however long its turn: a turn hung on a
 * tool call is not recovered (#2276).
 *
 * Checked every 5 minutes by [AIAssistantStaleTurnsJob], whether the assistant is enabled or not.
 *
 * The message is not dispatched again: when the turn could not end, it would fail the same way. A
 * late delivery of the lost message finds the turns over, and stores nothing.
 */
@Component
class AIAssistantStaleTurns(
    private val config: AIConfigProperties,
    private val repository: AIAssistantSessionRepository,
    private val meters: AIAssistantMeters,
    transactionManager: PlatformTransactionManager,
) {

    private val logger = LoggerFactory.getLogger(AIAssistantStaleTurns::class.java)

    private val transaction = TransactionTemplate(transactionManager)

    /**
     * Ends the pending turns of the stale sessions.
     *
     * @param now Current time
     * @return Number of turns ended
     */
    fun recover(now: LocalDateTime = Time.now()): Int {
        val before = now.minus(config.turnTimeout)
        // One transaction per session: a failure does not keep the others
        return repository.findStaleSessionIds(before).sumOf { id ->
            try {
                val recovered = transaction.execute { recoverSession(id, before) }
                // Counted once committed only
                recovered?.let { (session, ended) ->
                    val source = AIAssistantMetricsSource.of(session, config.provider)
                    repeat(ended) {
                        meters.failure(source)
                        meters.turn(source)
                    }
                    logger.warn("Assistant session $id left running since ${session.lastActivity}: $ended turn(s) ended")
                    ended
                } ?: 0
            } catch (any: Exception) {
                logger.error("Stale turns of the assistant session $id could not be ended", any)
                0
            }
        }
    }

    /**
     * Ends the pending turns of a stale session.
     *
     * @return The session, as it was, and the number of turns ended - null when it is not stale
     * any longer, or when a replica is processing it
     */
    private fun recoverSession(id: String, before: LocalDateTime): Pair<AIAssistantSession, Int>? {
        // A replica processing the turns of the session holds this lock: the turn is alive.
        // Held until the end of the recovery, so that no processing starts meanwhile.
        if (!repository.tryLockTurns(id)) {
            return null
        }
        // Read again under the lock of its row: a message may have come in the meantime
        val session = repository.lockSessionById(id) ?: return null
        if (session.state != AIAssistantSessionState.RUNNING || !session.lastActivity.isBefore(before)) {
            return null
        }
        val ended = ((session.completedTurn + 1)..session.lastTurn).count { turn ->
            repository.addTurnStep(
                sessionId = id,
                turn = turn,
                kind = AIAssistantSessionStepKind.ERROR,
                time = Time.now(),
                text = MESSAGE,
                completes = true,
            )
        }
        return (session to ended).takeIf { ended > 0 }
    }

    companion object {
        /** Text of the error step ending a stale turn, for the user */
        const val MESSAGE =
            "This turn was interrupted before it completed, and nothing more will come of it. Send your message again."
    }
}

/**
 * Job of the [recovery of the stale turns][AIAssistantStaleTurns], every 5 minutes, once in the
 * cluster.
 */
@Component
class AIAssistantStaleTurnsJob(
    private val staleTurns: AIAssistantStaleTurns,
) : JobProvider {

    override val startingJobs get() = listOf(
        JobRegistration(
            createJob(),
            Schedule.everyMinutes(5),
        )
    )

    private fun createJob() = object : Job {

        override val key: JobKey get() = JOB_KEY

        override val task get() = JobRun { listener ->
            val ended = staleTurns.recover()
            listener.message("Stale assistant turns ended: $ended")
        }

        override val description: String get() = "Recovery of the stale turns of the AI assistant sessions"

        override val isDisabled: Boolean get() = false
    }

    companion object {
        /** Key of the job */
        val JOB_KEY: JobKey = JobCategory("ai", "AI assistant")
            .getType("stale-turns")
            .withName("Recovery of the stale assistant turns")
            .getKey("main")
    }
}
