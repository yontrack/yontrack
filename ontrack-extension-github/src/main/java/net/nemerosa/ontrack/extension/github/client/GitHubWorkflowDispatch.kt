package net.nemerosa.ontrack.extension.github.client

/**
 * Outcome of the dispatch of a GitHub workflow.
 *
 * @property runId ID of the run, when GitHub returns it
 * @property id Unique `id` input sent to the workflow, to find its run when GitHub does not return it
 */
data class GitHubWorkflowDispatch(
    val runId: Long?,
    val id: String?,
)
