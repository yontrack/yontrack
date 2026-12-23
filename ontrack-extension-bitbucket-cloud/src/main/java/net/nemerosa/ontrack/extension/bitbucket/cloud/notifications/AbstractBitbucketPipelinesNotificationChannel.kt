package net.nemerosa.ontrack.extension.bitbucket.cloud.notifications

import tools.jackson.databind.JsonNode
import net.nemerosa.ontrack.extension.bitbucket.cloud.configuration.BitbucketCloudConfigurationService
import net.nemerosa.ontrack.extension.bitbucket.cloud.pipelines.BitbucketPipelineCompletion
import net.nemerosa.ontrack.extension.bitbucket.cloud.pipelines.BitbucketPipelinesService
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
import net.nemerosa.ontrack.json.patchNullableString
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
 * Triggers a Bitbucket pipeline, and waits for it in `SYNC` mode.
 *
 * The wait is performed in the background (#2157): in `SYNC` mode, [publish] triggers the pipeline once
 * and returns an asynchronous result, whose pipeline is then [polled][poll] until it completes or the
 * timeout is reached.
 *
 * The actual calls go through a [BitbucketPipelinesService], which the mock channel replaces.
 */
abstract class AbstractBitbucketPipelinesNotificationChannel(
    private val bitbucketCloudConfigurationService: BitbucketCloudConfigurationService,
    private val eventTemplatingService: EventTemplatingService,
    private val bitbucketPipelinesService: BitbucketPipelinesService,
    private val clock: NotificationPollingClock,
) : AbstractNotificationChannel<BitbucketPipelinesNotificationChannelConfig, BitbucketPipelinesNotificationChannelOutput>(
    configClass = BitbucketPipelinesNotificationChannelConfig::class,
), PollingNotificationChannel<BitbucketPipelinesNotificationChannelConfig, BitbucketPipelinesNotificationChannelOutput> {

    private val logger: Logger = LoggerFactory.getLogger(AbstractBitbucketPipelinesNotificationChannel::class.java)

    override val enabled: Boolean = true

    override fun validateParsedConfig(config: BitbucketPipelinesNotificationChannelConfig) {
        if (config.config.isBlank()) {
            throw EventSubscriptionConfigException("Bitbucket Cloud configuration name is required")
        } else {
            bitbucketCloudConfigurationService.findConfiguration(config.config)
                ?: throw EventSubscriptionConfigException("Bitbucket Cloud configuration ${config.config} could not be found")
        }
        if (config.workspace.isBlank()) {
            throw EventSubscriptionConfigException("Bitbucket pipeline workspace is required")
        }
        if (config.repository.isBlank()) {
            throw EventSubscriptionConfigException("Bitbucket pipeline repository is required")
        }
        if (config.branch.isBlank()) {
            throw EventSubscriptionConfigException("Bitbucket pipeline branch is required")
        }
        if (config.variables.any { it.name.isBlank() }) {
            throw EventSubscriptionConfigException("Bitbucket pipeline variable names are required")
        }
    }

    override fun toSearchCriteria(text: String): JsonNode =
        mapOf(
            BitbucketPipelinesNotificationChannelConfig::config.name to text,
        ).asJson()

    override fun mergeConfig(
        a: BitbucketPipelinesNotificationChannelConfig,
        changes: JsonNode
    ) = BitbucketPipelinesNotificationChannelConfig(
        config = patchString(changes, a::config),
        workspace = patchString(changes, a::workspace),
        repository = patchString(changes, a::repository),
        branch = patchString(changes, a::branch),
        pipeline = patchNullableString(changes, a::pipeline),
        variables = patchList(changes, a::variables) { it.name },
        callMode = patchEnum(changes, a::callMode),
        timeoutSeconds = patchInt(changes, a::timeoutSeconds),
    )

    override fun publish(
        recordId: String,
        config: BitbucketPipelinesNotificationChannelConfig,
        event: Event,
        context: Map<String, Any>,
        template: String?,
        outputProgressCallback: (current: BitbucketPipelinesNotificationChannelOutput) -> BitbucketPipelinesNotificationChannelOutput
    ): NotificationResult<BitbucketPipelinesNotificationChannelOutput> {

        val configuration = bitbucketCloudConfigurationService.findConfiguration(config.config)
            ?: return NotificationResult.invalidConfiguration("Bitbucket Cloud configuration cannot be found: ${config.config}")

        fun render(value: String) = eventTemplatingService.render(
            template = value,
            event = event,
            context = context,
            renderer = PlainEventRenderer.INSTANCE,
        )

        val workspace = render(config.workspace)
        val repository = render(config.repository)
        val branch = render(config.branch)
        val pipeline = config.pipeline?.takeIf { it.isNotBlank() }?.let { render(it) }
        val variables = config.variables.map {
            BitbucketPipelinesNotificationChannelConfigVariable(name = it.name, value = render(it.value))
        }

        var output = outputProgressCallback(
            BitbucketPipelinesNotificationChannelOutput(
                workspace = workspace,
                repository = repository,
                branch = branch,
                pipeline = pipeline,
                variables = variables,
            )
        )

        // Triggering
        val trigger = try {
            bitbucketPipelinesService.trigger(
                configuration = configuration,
                workspace = workspace,
                repository = repository,
                branch = branch,
                pipeline = pipeline,
                variables = variables.associate { it.name to it.value },
            )
        } catch (any: Exception) {
            return NotificationResult.error(
                message = "Bitbucket pipeline could not be triggered: ${any.message}",
                output = output,
            )
        }
        output = outputProgressCallback(
            output.copy(
                uuid = trigger.uuid,
                buildNumber = trigger.buildNumber,
                url = trigger.url,
            )
        )

        if (config.callMode == BitbucketPipelinesNotificationChannelConfigCallMode.ASYNC) {
            return NotificationResult.ok(output)
        }

        // Waiting in the background, the first poll being immediate
        return NotificationResult.async(
            outputProgressCallback(
                output.copy(
                    polling = NotificationPollingState.start(
                        now = clock.now(),
                        intervalSeconds = BitbucketPipelinesService.MIN_INTERVAL.seconds.toInt(),
                        timeoutSeconds = config.timeoutSeconds,
                        firstPollDelaySeconds = 0,
                    )
                )
            )
        )
    }

    /**
     * Gets the status of the pipeline once: still running, or completed successfully or not.
     *
     * An error which goes away by waiting (see [isTransient]) keeps the notification pending, until its deadline.
     */
    override fun poll(record: NotificationRecord): NotificationResult<BitbucketPipelinesNotificationChannelOutput> {
        val config = record.channelConfig.parse<BitbucketPipelinesNotificationChannelConfig>()
        val output = record.result.output?.parse<BitbucketPipelinesNotificationChannelOutput>()
            ?: return NotificationResult.error("Bitbucket pipeline cannot be followed: no output")
        val uuid = output.uuid
            ?: return NotificationResult.error("Bitbucket pipeline cannot be followed: it was not triggered", output)
        val configuration = bitbucketCloudConfigurationService.findConfiguration(config.config)
            ?: return NotificationResult.error("Bitbucket Cloud configuration cannot be found: ${config.config}", output)

        val status = try {
            bitbucketPipelinesService.getStatus(
                configuration = configuration,
                workspace = output.workspace,
                repository = output.repository,
                uuid = uuid,
            )
        } catch (any: Exception) {
            return if (isTransient(any)) {
                logger.info("Getting the Bitbucket pipeline ${output.url} of record ${record.id} failed, polling again: ${any.message}")
                NotificationResult.async(output)
            } else {
                NotificationResult.error(
                    message = "Bitbucket pipeline ${output.url} could not be followed: ${any.message}",
                    output = output,
                )
            }
        }
        val current = output.copy(state = status.state)

        return when {
            !status.completed -> NotificationResult.async(current)

            status.state != BitbucketPipelineCompletion.STATE_SUCCESSFUL -> NotificationResult.error(
                message = "Bitbucket pipeline ${output.url} completed with state ${status.state}.",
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
