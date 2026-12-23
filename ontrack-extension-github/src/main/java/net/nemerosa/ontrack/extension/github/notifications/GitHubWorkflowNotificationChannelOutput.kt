package net.nemerosa.ontrack.extension.github.notifications

import net.nemerosa.ontrack.model.docs.DocumentationField
import net.nemerosa.ontrack.common.api.APIDescription
import net.nemerosa.ontrack.extension.notifications.polling.NotificationPollingState
import net.nemerosa.ontrack.model.annotations.APILabel
import net.nemerosa.ontrack.model.docs.DocumentationList

data class GitHubWorkflowNotificationChannelOutput(
    @APIDescription("URL of the GitHub instance")
    @APILabel("GitHub URL")
    val url: String,
    @APIDescription("Repository owner for the workflow")
    @APILabel("Owner")
    val owner: String,
    @APIDescription("Repository name for the workflow")
    @APILabel("Repository")
    val repository: String,
    @APIDescription("Workflow ID (like main.yml)")
    @APILabel("Workflow ID")
    val workflowId: String,
    @APIDescription("Git reference (branch, tag or commit SHA) for the workflow")
    @APILabel("Reference")
    val reference: String,
    @APIDescription("Inputs to send to to the workflow dispatch")
    @APILabel("Inputs")
    @DocumentationList
    val inputs: List<GitHubWorkflowNotificationChannelConfigInput> = emptyList(),
    @APIDescription("Workflow run ID, will be filled in only if the workflow is actually launched")
    @APILabel("Workflow run ID")
    val workflowRunId: Long? = null,
    @APIDescription("Unique ID sent to the workflow, to find its run when GitHub does not return it")
    @APILabel("Workflow run lookup ID")
    val workflowRunLookupId: String? = null,
    @APIDescription("Number of times the run of the workflow has been looked for, when GitHub did not return it. The notification ends in error when it is still not found after 10 lookups.")
    @APILabel("Workflow run lookup attempts")
    val workflowRunLookupAttempts: Int = 0,
    @APIDescription("Wait for the completion of the workflow run, in the SYNC call mode")
    @APILabel("Polling")
    @DocumentationField
    val polling: NotificationPollingState? = null,
) {
    fun withWorkflowRunId(workflowRunId: Long) = copy(workflowRunId = workflowRunId)
}
