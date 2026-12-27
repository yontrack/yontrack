package net.nemerosa.ontrack.extension.ai.agent

import net.nemerosa.ontrack.job.Job
import net.nemerosa.ontrack.job.JobCategory
import net.nemerosa.ontrack.job.JobKey
import net.nemerosa.ontrack.job.JobRegistration
import net.nemerosa.ontrack.job.JobRun
import net.nemerosa.ontrack.job.Schedule
import net.nemerosa.ontrack.model.support.JobProvider
import org.springframework.stereotype.Component

/**
 * Job marking `EXPIRED` the pending [agent actions][AgentAction] past their expiry
 * (`ontrack.config.extension.ai.agent-actions.expiry`), every minute, once in the cluster (#2305).
 *
 * An approval after the expiry is refused even before this job runs: the job only records the
 * expiry, and posts its event.
 */
@Component
class AgentActionExpiryJob(
    private val agentActionService: AgentActionService,
) : JobProvider {

    override val startingJobs
        get() = listOf(
            JobRegistration(
                createJob(),
                Schedule.EVERY_MINUTE,
            )
        )

    private fun createJob() = object : Job {

        override val key: JobKey get() = JOB_KEY

        override val task
            get() = JobRun { listener ->
                val count = agentActionService.expire()
                listener.message("Agent actions expired: $count")
            }

        override val description: String get() = "Expiry of the pending agent actions"

        override val isDisabled: Boolean get() = false
    }

    companion object {
        /** Key of the job */
        val JOB_KEY: JobKey = JobCategory("ai", "AI assistant")
            .getType("agent-action-expiry")
            .withName("Expiry of the pending agent actions")
            .getKey("main")
    }
}
