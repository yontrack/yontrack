package net.nemerosa.ontrack.extension.github.notifications

import tools.jackson.databind.JsonNode
import net.nemerosa.ontrack.common.api.APIDescription
import net.nemerosa.ontrack.extension.github.client.GitHubWorkflowRunNotFoundException
import net.nemerosa.ontrack.extension.github.client.OntrackGitHubClient
import net.nemerosa.ontrack.extension.github.client.OntrackGitHubClientFactory
import net.nemerosa.ontrack.extension.github.model.GitHubEngineConfiguration
import net.nemerosa.ontrack.extension.github.service.GitHubConfigurationService
import net.nemerosa.ontrack.extension.notifications.channels.AbstractNotificationChannel
import net.nemerosa.ontrack.extension.notifications.channels.NoTemplate
import net.nemerosa.ontrack.extension.notifications.channels.NotificationResult
import net.nemerosa.ontrack.extension.notifications.polling.NotificationPollingClock
import net.nemerosa.ontrack.extension.notifications.polling.NotificationPollingState
import net.nemerosa.ontrack.extension.notifications.polling.PollingNotificationChannel
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecord
import net.nemerosa.ontrack.extension.notifications.subscriptions.EventSubscriptionConfigException
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.json.patchEnum
import net.nemerosa.ontrack.json.patchInt
import net.nemerosa.ontrack.json.patchString
import net.nemerosa.ontrack.model.docs.Documentation
import net.nemerosa.ontrack.model.docs.DocumentationLink
import net.nemerosa.ontrack.model.events.Event
import net.nemerosa.ontrack.model.events.EventTemplatingService
import net.nemerosa.ontrack.model.events.PlainEventRenderer
import net.nemerosa.ontrack.model.utils.patchList
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpClientErrorException
import java.util.concurrent.TimeoutException

@APIDescription("This channel is used to trigger remote GItHub Actions workflows with some inputs.")
@Documentation(GitHubWorkflowNotificationChannelConfig::class)
@Documentation(GitHubWorkflowNotificationChannelOutput::class, section = "output")
@DocumentationLink(value = "integrations/notifications/github-workflow.md", name = "GitHub workflows")
@NoTemplate
@Component
class GitHubWorkflowNotificationChannel(
    private val gitHubConfigurationService: GitHubConfigurationService,
    private val ontrackGitHubClientFactory: OntrackGitHubClientFactory,
    private val eventTemplatingService: EventTemplatingService,
    private val clock: NotificationPollingClock,
) : AbstractNotificationChannel<GitHubWorkflowNotificationChannelConfig, GitHubWorkflowNotificationChannelOutput>(
    configClass = GitHubWorkflowNotificationChannelConfig::class,
), PollingNotificationChannel<GitHubWorkflowNotificationChannelConfig, GitHubWorkflowNotificationChannelOutput> {

    private val logger: Logger = LoggerFactory.getLogger(GitHubWorkflowNotificationChannel::class.java)

    override val type: String = "github-workflow"
    override val displayName: String = "GitHub Workflow"
    override val enabled: Boolean = true

    override fun validateParsedConfig(config: GitHubWorkflowNotificationChannelConfig) {
        if (config.config.isBlank()) {
            throw EventSubscriptionConfigException("GitHub workflow configuration name is required")
        } else {
            gitHubConfigurationService.findConfiguration(config.config)
                ?: throw EventSubscriptionConfigException("GitHub configuration ${config.config} could not be found")
        }
        if (config.owner.isBlank()) {
            throw EventSubscriptionConfigException("GitHub workflow owner is required")
        }
        if (config.repository.isBlank()) {
            throw EventSubscriptionConfigException("GitHub workflow repository is required")
        }
        if (config.reference.isBlank()) {
            throw EventSubscriptionConfigException("GitHub workflow reference is required")
        }
        if (config.workflowId.isBlank()) {
            throw EventSubscriptionConfigException("GitHub workflow ID is required")
        }
    }

    override fun toSearchCriteria(text: String): JsonNode =
        mapOf(
            GitHubWorkflowNotificationChannelConfig::config.name to text,
        ).asJson()

    override fun mergeConfig(
        a: GitHubWorkflowNotificationChannelConfig,
        changes: JsonNode
    ): GitHubWorkflowNotificationChannelConfig = GitHubWorkflowNotificationChannelConfig(
        config = patchString(changes, a::config),
        owner = patchString(changes, a::owner),
        repository = patchString(changes, a::repository),
        workflowId = patchString(changes, a::workflowId),
        reference = patchString(changes, a::reference),
        inputs = patchList(changes, a::inputs) { it.name },
        callMode = patchEnum(changes, a::callMode),
        timeoutSeconds = patchInt(changes, a::timeoutSeconds),
    )

    override fun publish(
        recordId: String,
        config: GitHubWorkflowNotificationChannelConfig,
        event: Event,
        context: Map<String, Any>,
        template: String?,
        outputProgressCallback: (current: GitHubWorkflowNotificationChannelOutput) -> GitHubWorkflowNotificationChannelOutput
    ): NotificationResult<GitHubWorkflowNotificationChannelOutput> {

        // Gets the GitHub configuration
        val gitHubConfig = gitHubConfigurationService.findConfiguration(config.config)
            ?: return NotificationResult.invalidConfiguration("GitHub configuration cannot be found: ${config.config}")

        // Gets the GitHub client
        val gitHubClient = createGitHubClient(gitHubConfig)

        // Rendering all configuration parameters using templates

        // Getting the job parameters
        val owner = eventTemplatingService.render(
            template = config.owner,
            event = event,
            context = context,
            renderer = PlainEventRenderer.INSTANCE,
        )
        val repository = eventTemplatingService.render(
            template = config.repository,
            event = event,
            context = context,
            renderer = PlainEventRenderer.INSTANCE,
        )
        val workflowId = eventTemplatingService.render(
            template = config.workflowId,
            event = event,
            context = context,
            renderer = PlainEventRenderer.INSTANCE,
        )
        val reference = eventTemplatingService.render(
            template = config.reference,
            event = event,
            context = context,
            renderer = PlainEventRenderer.INSTANCE,
        )
        val inputs = config.inputs.map {
            GitHubWorkflowNotificationChannelConfigInput(
                name = it.name,
                value = eventTemplatingService.render(
                    template = it.value,
                    event = event,
                    context = context,
                    renderer = PlainEventRenderer.INSTANCE
                )
            )
        }

        // Calling back the output with actual parameters
        var output = outputProgressCallback(
            GitHubWorkflowNotificationChannelOutput(
                url = gitHubConfig.url,
                owner = owner,
                repository = repository,
                workflowId = workflowId,
                reference = reference,
                inputs = inputs,
            )
        )

        // Passing the ID input or not
        val sendId = config.sendId ?: gitHubConfig.workflowSendId

        // Waiting for the run in the background
        if (config.callMode == GitHubWorkflowNotificationChannelConfigCallMode.SYNC) {
            return launchSync(
                gitHubClient = gitHubClient,
                config = config,
                output = output,
                sendId = sendId,
                outputProgressCallback = outputProgressCallback,
            )
        }

        // Running the job
        val (error, runId) = launchAsync(
            gitHubClient = gitHubClient,
            owner = owner,
            repository = repository,
            workflowId = workflowId,
            reference = reference,
            inputs = inputs,
            sendId = sendId,
        )
        // Output
        if (runId != null) {
            output = outputProgressCallback(
                output.withWorkflowRunId(runId)
            )
        }

        // In case of error
        return if (error != null) {
            NotificationResult.error(
                message = error,
                output = output,
            )
        }
        // OK
        else {
            NotificationResult.ok(output = output)
        }
    }

    /**
     * Launches the workflow once, its run being then waited for in the background by [poll] (#2157).
     */
    private fun launchSync(
        gitHubClient: OntrackGitHubClient,
        config: GitHubWorkflowNotificationChannelConfig,
        output: GitHubWorkflowNotificationChannelOutput,
        sendId: Boolean,
        outputProgressCallback: (current: GitHubWorkflowNotificationChannelOutput) -> GitHubWorkflowNotificationChannelOutput,
    ): NotificationResult<GitHubWorkflowNotificationChannelOutput> {
        // Launching the workflow, getting its run ID if GitHub returns it
        val dispatch = try {
            gitHubClient.dispatchWorkflowRun(
                repository = "${output.owner}/${output.repository}",
                workflow = output.workflowId,
                branch = output.reference,
                inputs = output.inputs.associate { it.name to it.value },
                sendId = sendId,
            )
        } catch (ex: Exception) {
            return NotificationResult.error(
                message = ex.message ?: ex::class.java.name,
                output = output,
            )
        }
        // Waiting in the background
        val pending = outputProgressCallback(
            output.copy(
                workflowRunId = dispatch.runId,
                workflowRunLookupId = dispatch.id,
                polling = NotificationPollingState.start(
                    now = clock.now(),
                    intervalSeconds = SYNC_INTERVAL_SECONDS,
                    timeoutSeconds = config.timeoutSeconds,
                ),
            )
        )
        return NotificationResult.async(pending)
    }

    /**
     * Polls the run of the workflow once.
     *
     * When the run is not known yet, it is looked for first, at most [MAX_RUN_LOOKUP_ATTEMPTS] times, as
     * before #2157, the lookups being counted in the output.
     *
     * A server or network error, or a rate limit (a 429, or a 403 carrying the rate limit headers of
     * GitHub), leaves the notification pending, so that it is polled again until its deadline, but any
     * other client error (4xx), which does not go away by waiting, ends it.
     */
    override fun poll(record: NotificationRecord): NotificationResult<GitHubWorkflowNotificationChannelOutput> {
        val config = record.channelConfig.parse<GitHubWorkflowNotificationChannelConfig>()
        val output = record.result.output?.parse<GitHubWorkflowNotificationChannelOutput>()
            ?: return NotificationResult.error("No output to poll the GitHub workflow run with.")

        val gitHubConfig = gitHubConfigurationService.findConfiguration(config.config)
            ?: return NotificationResult.error("GitHub configuration cannot be found: ${config.config}", output)
        val gitHubClient = createGitHubClient(gitHubConfig)
        val repository = "${output.owner}/${output.repository}"

        var current = output
        // Whether the last lookup of the run has been done
        var lastLookup = false
        return try {
            // Finding the run if not known yet
            val runId = output.workflowRunId ?: run {
                val lookupId = output.workflowRunLookupId
                    ?: return NotificationResult.error("GitHub workflow run cannot be found.", output)
                current = output.copy(workflowRunLookupAttempts = output.workflowRunLookupAttempts + 1)
                lastLookup = current.workflowRunLookupAttempts >= MAX_RUN_LOOKUP_ATTEMPTS
                gitHubClient.findWorkflowRun(
                    repository = repository,
                    workflow = output.workflowId,
                    branch = output.reference,
                    id = lookupId,
                )?.also {
                    current = current.withWorkflowRunId(it)
                    lastLookup = false
                } ?: return if (lastLookup) {
                    runNotFound(current)
                } else {
                    NotificationResult.async(current)
                }
            }
            // Status of the run
            val run = gitHubClient.getWorkflowRun(repository = repository, runId = runId)
            when (run.success) {
                null -> NotificationResult.async(current)
                true -> NotificationResult.ok(current)
                false -> NotificationResult.error("GitHub workflow run was not reported successful.", current)
            }
        } catch (ex: HttpClientErrorException) {
            if (isRateLimited(ex)) {
                pollAgain(record, current, lastLookup, ex)
            } else {
                NotificationResult.error(ex.message ?: ex::class.java.name, current)
            }
        } catch (ex: Exception) {
            pollAgain(record, current, lastLookup, ex)
        }
    }

    /**
     * A transient error: the notification stays pending, unless it was the last lookup of the run.
     */
    private fun pollAgain(
        record: NotificationRecord,
        current: GitHubWorkflowNotificationChannelOutput,
        lastLookup: Boolean,
        ex: Exception,
    ): NotificationResult<GitHubWorkflowNotificationChannelOutput> =
        if (lastLookup) {
            runNotFound(current)
        } else {
            logger.info("Polling the GitHub workflow run of record ${record.id} failed, polling again: ${ex.message ?: ex::class.java.name}")
            NotificationResult.async(current)
        }

    /**
     * Run still not found after the last lookup, with the same message as before #2157.
     */
    private fun runNotFound(
        output: GitHubWorkflowNotificationChannelOutput,
    ): NotificationResult<GitHubWorkflowNotificationChannelOutput> =
        NotificationResult.error(
            message = GitHubWorkflowRunNotFoundException(
                repository = "${output.owner}/${output.repository}",
                workflow = output.workflowId,
                branch = output.reference,
                cause = TimeoutException("Run not found after $MAX_RUN_LOOKUP_ATTEMPTS lookups"),
            ).message ?: "GitHub workflow run cannot be found.",
            output = output,
        )

    /**
     * A 429, or a 403 carrying the rate limit headers of GitHub, goes away by waiting.
     */
    private fun isRateLimited(ex: HttpClientErrorException): Boolean =
        ex.statusCode.value() == 429 ||
                (ex.statusCode.value() == 403 && ex.responseHeaders?.let { headers ->
                    headers.getFirst("x-ratelimit-remaining") == "0" || headers.getFirst("retry-after") != null
                } == true)

    private fun launchAsync(
        gitHubClient: OntrackGitHubClient,
        owner: String,
        repository: String,
        workflowId: String,
        reference: String,
        inputs: List<GitHubWorkflowNotificationChannelConfigInput>,
        sendId: Boolean,
    ): GitHubWorkflowRunResult {
        // Launching the workflow and getting the run id
        val runId = try {
            gitHubClient.launchWorkflowRun(
                repository = "$owner/$repository",
                workflow = workflowId,
                branch = reference,
                inputs = inputs.associate { it.name to it.value },
                sendId = sendId,
                retries = 10,
                retriesDelaySeconds = 10,
            )
        } catch (ex: Exception) {
            return GitHubWorkflowRunResult(
                error = ex.message,
                runId = null,
            )
        }
        // OK
        return GitHubWorkflowRunResult(
            error = null,
            runId = runId,
        )
    }

    private fun createGitHubClient(gitHubConfig: GitHubEngineConfiguration) =
        ontrackGitHubClientFactory.create(gitHubConfig)

    companion object {
        /**
         * Interval between two polls of the workflow run, in the SYNC call mode
         */
        const val SYNC_INTERVAL_SECONDS = 10

        /**
         * Number of lookups of the run of the workflow, when GitHub does not return it, as before #2157
         */
        const val MAX_RUN_LOOKUP_ATTEMPTS = 10
    }

}