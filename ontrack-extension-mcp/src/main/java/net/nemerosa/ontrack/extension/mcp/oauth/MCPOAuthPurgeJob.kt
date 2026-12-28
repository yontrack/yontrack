package net.nemerosa.ontrack.extension.mcp.oauth

import net.nemerosa.ontrack.job.Job
import net.nemerosa.ontrack.job.JobCategory
import net.nemerosa.ontrack.job.JobKey
import net.nemerosa.ontrack.job.JobRegistration
import net.nemerosa.ontrack.job.JobRun
import net.nemerosa.ontrack.job.Schedule
import net.nemerosa.ontrack.model.support.JobProvider
import org.springframework.stereotype.Component

/**
 * Hourly job of the authorization server of the MCP clients (#2314), once in the cluster: deletes
 * the expired codes and tokens, the revoked and expired grants, the registrations which never
 * completed an authorization (`ontrack.config.extension.mcp.oauth.dcr.unused-retention`), and the
 * expired metadata documents no grant uses.
 */
@Component
class MCPOAuthPurgeJob(
    private val mcpOAuthService: MCPOAuthService,
) : JobProvider {

    override val startingJobs
        get() = listOf(
            JobRegistration(
                createJob(),
                Schedule.EVERY_HOUR,
            )
        )

    private fun createJob() = object : Job {

        override val key: JobKey get() = JOB_KEY

        override val task
            get() = JobRun { listener ->
                val count = mcpOAuthService.purge()
                listener.message("MCP OAuth rows deleted: $count")
            }

        override val description: String get() = "Purge of the MCP OAuth codes, tokens, grants and clients"

        override val isDisabled: Boolean get() = false
    }

    companion object {
        /** Key of the job */
        val JOB_KEY: JobKey = JobCategory("mcp", "MCP server")
            .getType("oauth-purge")
            .withName("Purge of the MCP OAuth codes, tokens, grants and clients")
            .getKey("main")
    }
}
