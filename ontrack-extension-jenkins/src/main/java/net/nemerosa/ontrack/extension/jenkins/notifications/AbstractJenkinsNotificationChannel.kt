package net.nemerosa.ontrack.extension.jenkins.notifications

import tools.jackson.databind.JsonNode
import net.nemerosa.ontrack.extension.jenkins.JenkinsConfiguration
import net.nemerosa.ontrack.extension.jenkins.JenkinsConfigurationService
import net.nemerosa.ontrack.extension.jenkins.client.JenkinsBuild
import net.nemerosa.ontrack.extension.jenkins.client.JenkinsClient
import net.nemerosa.ontrack.extension.jenkins.client.JenkinsQueueItem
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

/**
 * Triggering a Jenkins job.
 *
 * In `SYNC` call mode, the job is triggered once, and the end of its build is waited for in the
 * background, by [polling][poll] (#2157): first its queue item, until it becomes a build, then the build,
 * until it is no longer building.
 */
abstract class AbstractJenkinsNotificationChannel(
    private val jenkinsConfigurationService: JenkinsConfigurationService,
    private val eventTemplatingService: EventTemplatingService,
    private val notificationPollingClock: NotificationPollingClock,
) : AbstractNotificationChannel<JenkinsNotificationChannelConfig, JenkinsNotificationChannelOutput>(
    JenkinsNotificationChannelConfig::class
), PollingNotificationChannel<JenkinsNotificationChannelConfig, JenkinsNotificationChannelOutput> {

    private val logger: Logger = LoggerFactory.getLogger(AbstractJenkinsNotificationChannel::class.java)

    /**
     * Interval between two polls of a `SYNC` call, in seconds.
     */
    protected open val pollingIntervalSeconds: Int = DEFAULT_POLLING_INTERVAL_SECONDS

    override fun validateParsedConfig(config: JenkinsNotificationChannelConfig) {
        if (config.config.isBlank()) {
            throw EventSubscriptionConfigException("Jenkins configuration name is required")
        } else {
            findJenkinsConfiguration(config.config)
                ?: throw EventSubscriptionConfigException("Jenkins configuration ${config.config} could not be found")
        }
        if (config.job.isBlank()) {
            throw EventSubscriptionConfigException("Jenkins job is required")
        }
    }

    override fun mergeConfig(
        a: JenkinsNotificationChannelConfig,
        changes: JsonNode
    ) = JenkinsNotificationChannelConfig(
        config = patchString(changes, a::config),
        job = patchString(changes, a::job),
        parameters = patchList(changes, a::parameters) { it.name },
        callMode = patchEnum(changes, a::callMode),
        timeout = patchInt(changes, a::timeout),
    )

    override fun publish(
        recordId: String,
        config: JenkinsNotificationChannelConfig,
        event: Event,
        context: Map<String, Any>,
        template: String?,
        outputProgressCallback: (current: JenkinsNotificationChannelOutput) -> JenkinsNotificationChannelOutput
    ): NotificationResult<JenkinsNotificationChannelOutput> {
        // Gets the Jenkins configuration
        val jenkinsConfig = findJenkinsConfiguration(config.config)
            ?: return NotificationResult.invalidConfiguration("Jenkins configuration cannot be found: ${config.config}")
        // Gets the Jenkins client
        val jenkinsClient = createJenkinsClient(jenkinsConfig)
        // Getting the job parameters
        val job = eventTemplatingService.render(
            template = config.job,
            event = event,
            context = context,
            renderer = PlainEventRenderer.INSTANCE,
        )
        val parameters = config.parameters.associate {
            it.name to eventTemplatingService.render(
                template = it.value,
                event = event,
                context = context,
                renderer = PlainEventRenderer.INSTANCE
            )
        }
        // Filling the output
        val jobUrl = jenkinsClient.getJob(job).url
        val output = outputProgressCallback(
            JenkinsNotificationChannelOutput(
                jobUrl = jobUrl,
                job = job,
                buildUrl = null,
                parameters = parameters.map { (name, value) -> JenkinsNotificationChannelConfigParam(name, value) },
            )
        )
        // Triggering the job, once
        val queueURI = jenkinsClient.fireAndForgetJob(
            job = job,
            parameters = parameters,
        ) ?: return NotificationResult.error(
            message = "Could not find job at $job",
            output = output,
        )
        return when (config.callMode) {
            // Fire and forget
            JenkinsNotificationChannelConfigCallMode.ASYNC -> NotificationResult.ok(output = output)
            // Waiting for the build in the background
            JenkinsNotificationChannelConfigCallMode.SYNC -> NotificationResult.async(
                outputProgressCallback(
                    output.copy(
                        queueItemUrl = queueURI.toString(),
                        polling = NotificationPollingState.start(
                            now = notificationPollingClock.now(),
                            intervalSeconds = pollingIntervalSeconds,
                            timeoutSeconds = config.timeout,
                            // Like before #2157, the first check is done at once
                            firstPollDelaySeconds = 0,
                        ),
                    )
                )
            )
        }
    }

    /**
     * One poll of a `SYNC` call: the queue item until it becomes a build, then the build until it is no
     * longer building. A failing call to Jenkins leaves the notification pending, until the deadline.
     */
    override fun poll(record: NotificationRecord): NotificationResult<JenkinsNotificationChannelOutput> {
        val config = record.channelConfig.parse<JenkinsNotificationChannelConfig>()
        val output = record.result.output?.parse<JenkinsNotificationChannelOutput>()
            ?: return NotificationResult.error("No output to poll the Jenkins job from.")
        val jenkinsConfig = findJenkinsConfiguration(config.config)
            ?: return NotificationResult.error("Jenkins configuration cannot be found: ${config.config}", output)
        val jenkinsClient = createJenkinsClient(jenkinsConfig)
        val job = output.job
            ?: return NotificationResult.error("No job to poll the Jenkins build from.", output)
        // Build already known
        val buildNumber = output.buildNumber
        return if (buildNumber != null) {
            pollBuild(jenkinsClient, output, job, buildNumber)
        }
        // Still in the queue
        else {
            val queueItemUrl = output.queueItemUrl
                ?: return NotificationResult.error("No queue item to poll the Jenkins job from.", output)
            val queueItem: JenkinsQueueItem = jenkinsCall(record, "queue item at $queueItemUrl") {
                jenkinsClient.getQueueItem(queueItemUrl)
            } ?: return NotificationResult.async(output)
            val executable = queueItem.executable
            when {
                queueItem.cancelled == true -> NotificationResult.error(
                    message = "Jenkins job at $queueItemUrl has been cancelled.",
                    output = output,
                )
                // Not scheduled yet
                executable == null -> NotificationResult.async(output)
                // Scheduled: the build is checked at once
                else -> {
                    // The URL is for display only, the build being polled through the configured URL
                    val scheduledBuildUrl = executable.url ?: executable.url(output.jobUrl)
                    pollBuild(
                        jenkinsClient,
                        output.withBuild(executable.number, scheduledBuildUrl),
                        job,
                        executable.number
                    )
                }
            }
        }
    }

    private fun pollBuild(
        jenkinsClient: JenkinsClient,
        output: JenkinsNotificationChannelOutput,
        job: String,
        buildNumber: Int,
    ): NotificationResult<JenkinsNotificationChannelOutput> {
        val build: JenkinsBuild = jenkinsCall(null, "build $buildNumber of $job") {
            jenkinsClient.getBuild(job, buildNumber)
        } ?: return NotificationResult.async(output)
        val current = output.withBuildUrl(build.url)
        return when {
            build.building -> NotificationResult.async(current)
            build.successful -> NotificationResult.ok(current)
            else -> NotificationResult.error(
                message = "Jenkins build at ${build.url} was not reported successful.",
                output = current,
            )
        }
    }

    /**
     * Calls Jenkins, a failure being taken as "not available yet", like before #2157.
     */
    private fun <T> jenkinsCall(record: NotificationRecord?, what: String, code: () -> T?): T? =
        try {
            code()
        } catch (any: Exception) {
            logger.warn("Cannot get the Jenkins $what${record?.let { " (record ${it.id})" } ?: ""}: ${any.message}")
            null
        }

    /**
     * The Jenkins configuration a channel configuration names, `null` when there is none.
     */
    protected open fun findJenkinsConfiguration(name: String): JenkinsConfiguration? =
        jenkinsConfigurationService.findConfiguration(name)

    protected abstract fun createJenkinsClient(config: JenkinsConfiguration): JenkinsClient

    override fun toSearchCriteria(text: String): JsonNode =
        mapOf(
            JenkinsNotificationChannelConfig::config.name to text,
        ).asJson()

    override val enabled: Boolean = true

    companion object {
        /**
         * Interval between two polls of a `SYNC` call, in seconds, as before #2157.
         */
        const val DEFAULT_POLLING_INTERVAL_SECONDS = 30
    }

}
