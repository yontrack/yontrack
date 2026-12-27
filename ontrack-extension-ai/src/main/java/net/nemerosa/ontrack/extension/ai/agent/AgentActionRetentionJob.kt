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
 * Daily job deleting the [agent actions][AgentAction] older than the retention period
 * (`ontrack.config.extension.ai.agent-actions.retention`), once in the cluster.
 */
@Component
class AgentActionRetentionJob(
    private val agentActionService: AgentActionService,
) : JobProvider {

    override val startingJobs
        get() = listOf(
            JobRegistration(
                createJob(),
                Schedule.EVERY_DAY,
            )
        )

    private fun createJob() = object : Job {

        override val key: JobKey get() = JOB_KEY

        override val task
            get() = JobRun { listener ->
                val count = agentActionService.purge()
                listener.message("Agent actions deleted: $count")
            }

        override val description: String get() = "Retention of the agent actions"

        override val isDisabled: Boolean get() = false
    }

    companion object {
        /** Key of the job */
        val JOB_KEY: JobKey = JobCategory("ai", "AI assistant")
            .getType("agent-action-retention")
            .withName("Retention of the agent actions")
            .getKey("main")
    }
}
