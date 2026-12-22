package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.job.Job
import net.nemerosa.ontrack.job.JobCategory
import net.nemerosa.ontrack.job.JobKey
import net.nemerosa.ontrack.job.JobRegistration
import net.nemerosa.ontrack.job.JobRun
import net.nemerosa.ontrack.job.Schedule
import net.nemerosa.ontrack.model.support.JobProvider
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDateTime

/**
 * What a run of the [retention][AIAssistantSessionRetention] removed.
 *
 * @property expiredSessions Number of sessions deleted, idle for the retention period
 * @property usageRecords Number of usage records deleted, older than the budget windows
 * @property expiredSessionRecords Number of records of expired sessions deleted, older than the
 * retention period
 */
data class AIAssistantSessionCleanup(
    val expiredSessions: Int,
    val usageRecords: Int,
    val expiredSessionRecords: Int,
)

/**
 * Retention of the assistant sessions: deletes the sessions with no activity - no message, no step -
 * for [AIConfigProperties.sessionRetention], each one with its end recorded in the events
 * (`EXPIRED`), the usage records no budget window needs any longer, and the records of the expired
 * sessions older than the retention period (#2265).
 *
 * Runs whether the assistant is enabled or not: the sessions stored while it was are deleted all
 * the same.
 */
@Component
class AIAssistantSessionRetention(
    private val config: AIConfigProperties,
    private val repository: AIAssistantSessionRepository,
    private val ending: AIAssistantSessionEnding,
    transactionManager: PlatformTransactionManager,
) {

    private val transaction = TransactionTemplate(transactionManager)

    /**
     * Runs the retention.
     *
     * @param now Current time
     */
    fun cleanup(now: LocalDateTime = Time.now()): AIAssistantSessionCleanup {
        val before = now.minus(config.sessionRetention)
        val ids = repository.findIdleSessionIds(before = before)
        // One transaction per session: a failure does not keep the others
        val expired = ids.count { id ->
            transaction.execute {
                ending.deleteSessionById(id, AIAssistantSessionEndReason.EXPIRED, now)
            } == true
        }
        // The current window of the budget, and the previous one, are kept
        val usageRecords = transaction.execute {
            repository.deleteUsageBefore(AIAssistantDailyBudget.windowStart(now).minusDays(1))
        } ?: 0
        val expiredSessionRecords = transaction.execute {
            repository.deleteExpiredSessionsBefore(before)
        } ?: 0
        return AIAssistantSessionCleanup(
            expiredSessions = expired,
            usageRecords = usageRecords,
            expiredSessionRecords = expiredSessionRecords,
        )
    }
}

/**
 * Daily job of the [retention of the sessions][AIAssistantSessionRetention], once in the cluster.
 */
@Component
class AIAssistantSessionRetentionJob(
    private val retention: AIAssistantSessionRetention,
) : JobProvider {

    override val startingJobs get() = listOf(
        JobRegistration(
            createJob(),
            Schedule.EVERY_DAY,
        )
    )

    private fun createJob() = object : Job {

        override val key: JobKey get() = JOB_KEY

        override val task get() = JobRun { listener ->
            val cleanup = retention.cleanup()
            listener.message("Expired assistant sessions deleted: ${cleanup.expiredSessions}")
            listener.message("Assistant usage records deleted: ${cleanup.usageRecords}")
            listener.message("Records of expired assistant sessions deleted: ${cleanup.expiredSessionRecords}")
        }

        override val description: String get() = "Retention of the AI assistant sessions"

        override val isDisabled: Boolean get() = false
    }

    companion object {
        /** Key of the job */
        val JOB_KEY: JobKey = JobCategory("ai", "AI assistant")
            .getType("session-retention")
            .withName("Retention of the assistant sessions")
            .getKey("main")
    }
}
