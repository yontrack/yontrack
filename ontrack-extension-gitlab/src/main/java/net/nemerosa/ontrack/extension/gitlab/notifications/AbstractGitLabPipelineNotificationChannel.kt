package net.nemerosa.ontrack.extension.gitlab.notifications

import tools.jackson.databind.JsonNode
import net.nemerosa.ontrack.extension.gitlab.model.GitLabPipelineStatuses
import net.nemerosa.ontrack.extension.gitlab.pipelines.GitLabPipelinesService
import net.nemerosa.ontrack.extension.gitlab.service.GitLabConfigurationService
import net.nemerosa.ontrack.extension.notifications.channels.AbstractNotificationChannel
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
import net.nemerosa.ontrack.model.events.Event
import net.nemerosa.ontrack.model.events.EventTemplatingService
import net.nemerosa.ontrack.model.events.PlainEventRenderer
import net.nemerosa.ontrack.model.utils.patchList
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClientResponseException

/**
 * Triggers a GitLab pipeline, and waits for it in `SYNC` mode.
 *
 * The wait is performed in the background (#2157): in `SYNC` mode, [publish] triggers the pipeline once
 * and returns an asynchronous result, whose pipeline is then [polled][poll] until it completes or the
 * timeout is reached.
 *
 * The actual calls go through a [GitLabPipelinesService], which the mock channel replaces.
 */
abstract class AbstractGitLabPipelineNotificationChannel(
    private val gitLabConfigurationService: GitLabConfigurationService,
    private val eventTemplatingService: EventTemplatingService,
    private val gitLabPipelinesService: GitLabPipelinesService,
    private val clock: NotificationPollingClock,
) : AbstractNotificationChannel<GitLabPipelineNotificationChannelConfig, GitLabPipelineNotificationChannelOutput>(
    configClass = GitLabPipelineNotificationChannelConfig::class,
), PollingNotificationChannel<GitLabPipelineNotificationChannelConfig, GitLabPipelineNotificationChannelOutput> {

    private val logger: Logger = LoggerFactory.getLogger(AbstractGitLabPipelineNotificationChannel::class.java)

    override val enabled: Boolean = true

    override fun validateParsedConfig(config: GitLabPipelineNotificationChannelConfig) {
        if (config.config.isBlank()) {
            throw EventSubscriptionConfigException("GitLab configuration name is required")
        } else {
            gitLabConfigurationService.findConfiguration(config.config)
                ?: throw EventSubscriptionConfigException("GitLab configuration ${config.config} could not be found")
        }
        if (config.project.isBlank()) {
            throw EventSubscriptionConfigException("GitLab project is required")
        }
        if (config.ref.isBlank()) {
            throw EventSubscriptionConfigException("GitLab pipeline ref is required")
        }
        if (config.variables.any { it.name.isBlank() }) {
            throw EventSubscriptionConfigException("GitLab pipeline variable names are required")
        }
    }

    override fun toSearchCriteria(text: String): JsonNode =
        mapOf(
            GitLabPipelineNotificationChannelConfig::config.name to text,
        ).asJson()

    override fun mergeConfig(
        a: GitLabPipelineNotificationChannelConfig,
        changes: JsonNode
    ) = GitLabPipelineNotificationChannelConfig(
        config = patchString(changes, a::config),
        project = patchString(changes, a::project),
        ref = patchString(changes, a::ref),
        variables = patchList(changes, a::variables) { it.name },
        callMode = patchEnum(changes, a::callMode),
        timeoutSeconds = patchInt(changes, a::timeoutSeconds),
    )

    override fun publish(
        recordId: String,
        config: GitLabPipelineNotificationChannelConfig,
        event: Event,
        context: Map<String, Any>,
        template: String?,
        outputProgressCallback: (current: GitLabPipelineNotificationChannelOutput) -> GitLabPipelineNotificationChannelOutput
    ): NotificationResult<GitLabPipelineNotificationChannelOutput> {

        val configuration = gitLabConfigurationService.findConfiguration(config.config)
            ?: return NotificationResult.invalidConfiguration("GitLab configuration cannot be found: ${config.config}")

        fun render(value: String) = eventTemplatingService.render(
            template = value,
            event = event,
            context = context,
            renderer = PlainEventRenderer.INSTANCE,
        )

        val project = render(config.project)
        val ref = render(config.ref)
        val variables = config.variables.map {
            GitLabPipelineNotificationChannelConfigVariable(name = it.name, value = render(it.value))
        }

        var output = outputProgressCallback(
            GitLabPipelineNotificationChannelOutput(
                project = project,
                ref = ref,
                variables = variables,
            )
        )

        // Triggering
        val trigger = try {
            gitLabPipelinesService.trigger(
                configuration = configuration,
                project = project,
                ref = ref,
                variables = variables.associate { it.name to it.value },
            )
        } catch (any: Exception) {
            return NotificationResult.error(
                message = "GitLab pipeline could not be triggered: ${any.message}",
                output = output,
            )
        }
        output = outputProgressCallback(
            output.copy(
                id = trigger.id,
                iid = trigger.iid,
                url = trigger.url,
                status = trigger.status,
            )
        )

        if (config.callMode == GitLabPipelineNotificationChannelConfigCallMode.ASYNC) {
            return NotificationResult.ok(output)
        }

        // Waiting in the background, the first poll being immediate
        return NotificationResult.async(
            outputProgressCallback(
                output.copy(
                    polling = NotificationPollingState.start(
                        now = clock.now(),
                        intervalSeconds = GitLabPipelinesService.MIN_INTERVAL.seconds.toInt(),
                        timeoutSeconds = config.timeoutSeconds,
                        firstPollDelaySeconds = 0,
                    )
                )
            )
        )
    }

    /**
     * Gets the status of the pipeline once: still running, or completed with success or not.
     *
     * An error which goes away by waiting (see [isTransient]) keeps the notification pending, until its deadline.
     */
    override fun poll(record: NotificationRecord): NotificationResult<GitLabPipelineNotificationChannelOutput> {
        val config = record.channelConfig.parse<GitLabPipelineNotificationChannelConfig>()
        val output = record.result.output?.parse<GitLabPipelineNotificationChannelOutput>()
            ?: return NotificationResult.error("GitLab pipeline cannot be followed: no output")
        val pipelineId = output.id
            ?: return NotificationResult.error("GitLab pipeline cannot be followed: it was not triggered", output)
        val configuration = gitLabConfigurationService.findConfiguration(config.config)
            ?: return NotificationResult.error("GitLab configuration cannot be found: ${config.config}", output)

        val status = try {
            gitLabPipelinesService.getStatus(
                configuration = configuration,
                project = output.project,
                pipelineId = pipelineId,
            )
        } catch (any: Exception) {
            return if (isTransient(any)) {
                logger.info("Getting the GitLab pipeline ${output.url} of record ${record.id} failed, polling again: ${any.message}")
                NotificationResult.async(output)
            } else {
                NotificationResult.error(
                    message = "GitLab pipeline ${output.url} could not be followed: ${any.message}",
                    output = output,
                )
            }
        }
        val current = output.copy(status = status.status)

        return when {
            !status.completed -> NotificationResult.async(current)

            !GitLabPipelineStatuses.isSuccessful(status.status) -> NotificationResult.error(
                message = "GitLab pipeline ${output.url} completed with status ${status.status}.",
                output = current,
            )

            else -> NotificationResult.ok(current)
        }
    }

    /**
     * Whether an error when getting the status of the pipeline goes away by waiting: a transport error,
     * a server error (5xx) or a rate limit (429). Any other error, like a 4xx or a pipeline not found,
     * ends the notification.
     */
    private fun isTransient(any: Exception): Boolean = when (any) {
        is ResourceAccessException -> true
        is RestClientResponseException -> any.statusCode.is5xxServerError || any.statusCode.value() == 429
        else -> false
    }
}
