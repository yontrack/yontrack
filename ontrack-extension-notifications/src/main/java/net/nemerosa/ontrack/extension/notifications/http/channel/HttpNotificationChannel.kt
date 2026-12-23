package net.nemerosa.ontrack.extension.notifications.http.channel

import net.nemerosa.ontrack.common.api.APIDescription
import net.nemerosa.ontrack.extension.notifications.channels.AbstractNotificationChannel
import net.nemerosa.ontrack.extension.notifications.channels.NoTemplate
import net.nemerosa.ontrack.extension.notifications.channels.NotificationResult
import net.nemerosa.ontrack.extension.notifications.http.channel.HttpCallPolls.failureMessage
import net.nemerosa.ontrack.extension.notifications.http.channel.HttpCallPolls.unexpectedStatusMessage
import net.nemerosa.ontrack.extension.notifications.http.channel.HttpCallPolls.withResponse
import net.nemerosa.ontrack.extension.notifications.http.config.HttpConfiguration
import net.nemerosa.ontrack.extension.notifications.http.config.HttpConfigurationService
import net.nemerosa.ontrack.extension.notifications.http.settings.HttpNotificationSettings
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
import net.nemerosa.ontrack.model.docs.Documentation
import net.nemerosa.ontrack.model.docs.DocumentationExampleCode
import net.nemerosa.ontrack.model.docs.DocumentationLink
import net.nemerosa.ontrack.model.events.Event
import net.nemerosa.ontrack.model.events.EventTemplatingService
import net.nemerosa.ontrack.model.events.PlainEventRenderer
import net.nemerosa.ontrack.model.settings.CachedSettingsService
import net.nemerosa.ontrack.model.utils.patchList
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import java.net.URI
import java.time.Duration

/**
 * The `http` channel: one `GET`, `POST` or `PUT` under an [HTTP configuration][net.nemerosa.ontrack.extension.notifications.http.config.HttpConfiguration].
 *
 * The call is always awaited: a 2xx is a success, anything else (a redirect included, since redirects
 * are not followed) or a transport error is an error.
 *
 * With a success condition, the call goes on waiting (decisions 13 to 19): the conditions are evaluated
 * on every response, and the call is polled while neither holds. The wait runs in the background (#2157):
 * [publish] sends the initial request once and returns an asynchronous result holding the polling state,
 * then each [poll] sends one `GET` on the status URL.
 */
@Component
@APIDescription(
    """Calls an HTTP API under an HTTP configuration: one GET, POST or PUT, with a templated path, templated headers and a templated JSON body.
The call is always awaited: a 2xx response is a success, any other status (a redirect included, since redirects are never followed) or a transport error is an error.
With a success condition (CEL), the call goes on waiting: a GET is polled on its own URL, a POST or PUT on its status URL, until the success or the failure condition holds, or the timeout expires."""
)
@Documentation(HttpNotificationChannelConfig::class)
@Documentation(HttpNotificationChannelOutput::class, section = "output")
@DocumentationLink(value = "integrations/notifications/http.md", name = "HTTP call")
@DocumentationExampleCode(
    $$"""
        channel: http
        channelConfig:
          config: deployments
          method: POST
          path: /deployments?project=${project}
          headers:
            - name: X-Request-Id
              value: "${build}"
          body:
            version: "${build}"
            environment: production
            replicas: 3
          successCondition: "response.body.status == 'SUCCEEDED'"
          failureCondition: "response.body.status == 'FAILED'"
          statusUrl: "response.headers['location']"
          intervalSeconds: 10
          timeoutSeconds: 600
    """
)
@NoTemplate
class HttpNotificationChannel(
    private val httpConfigurationService: HttpConfigurationService,
    private val eventTemplatingService: EventTemplatingService,
    private val cachedSettingsService: CachedSettingsService,
    private val pollingClock: NotificationPollingClock,
) : AbstractNotificationChannel<HttpNotificationChannelConfig, HttpNotificationChannelOutput>(
    HttpNotificationChannelConfig::class
), PollingNotificationChannel<HttpNotificationChannelConfig, HttpNotificationChannelOutput> {

    override val type: String = "http"

    override val displayName: String = "HTTP call"

    override val enabled: Boolean = true

    override fun validateParsedConfig(config: HttpNotificationChannelConfig) {
        if (config.config.isBlank()) {
            throw EventSubscriptionConfigException("HTTP configuration name is required")
        }
        val configuration = httpConfigurationService.findConfiguration(config.config)
            ?: throw EventSubscriptionConfigException("HTTP configuration ${config.config} could not be found")
        try {
            checkHttpCallBody(config)
            checkHttpCallHeaders(config.headers, configuration)
            HttpCallConditions.compile(config)
        } catch (ex: HttpCallConfigException) {
            throw EventSubscriptionConfigException(ex.message ?: "Invalid HTTP call")
        }
    }

    override fun mergeConfig(
        a: HttpNotificationChannelConfig,
        changes: JsonNode
    ) = HttpNotificationChannelConfig(
        config = patchString(changes, a::config),
        method = patchEnum(changes, a::method),
        path = patchString(changes, a::path),
        headers = patchList(changes, a::headers) { it.name },
        body = if (changes.has(HttpNotificationChannelConfig::body.name)) {
            changes.get(HttpNotificationChannelConfig::body.name)
        } else {
            a.body
        },
        successCondition = patchNullableString(changes, a::successCondition),
        failureCondition = patchNullableString(changes, a::failureCondition),
        statusUrl = patchNullableString(changes, a::statusUrl),
        intervalSeconds = patchInt(changes, a::intervalSeconds),
        timeoutSeconds = patchInt(changes, a::timeoutSeconds),
    )

    override fun toSearchCriteria(text: String): JsonNode =
        mapOf(HttpNotificationChannelConfig::config.name to text).asJson()

    override fun publish(
        recordId: String,
        config: HttpNotificationChannelConfig,
        event: Event,
        context: Map<String, Any>,
        template: String?,
        outputProgressCallback: (current: HttpNotificationChannelOutput) -> HttpNotificationChannelOutput
    ): NotificationResult<HttpNotificationChannelOutput> {
        val configuration = httpConfigurationService.findConfiguration(config.config)
            ?: return NotificationResult.invalidConfiguration("HTTP configuration cannot be found: ${config.config}")

        // The configuration may have changed since the subscription was saved
        val (call, uri, conditions) = try {
            checkHttpCallBody(config)
            checkHttpCallHeaders(config.headers, configuration)
            val conditions = HttpCallConditions.compile(config)
            val rendered = config.renderHttpCallRequest { text ->
                eventTemplatingService.render(
                    template = text,
                    event = event,
                    context = context,
                    renderer = PlainEventRenderer.INSTANCE,
                )
            }
            // Checked after templating
            Triple(rendered, resolveHttpCallUrl(configuration.url, rendered.path), conditions)
        } catch (ex: HttpCallConfigException) {
            return NotificationResult.invalidConfiguration(ex.message)
        }

        var output = outputProgressCallback(
            HttpNotificationChannelOutput(
                method = call.method,
                url = uri.toString(),
            )
        )

        val settings = cachedSettingsService.getCachedSettings(HttpNotificationSettings::class.java)

        // The initial request, sent once
        val response = try {
            send(configuration, settings, call.method, uri, call.headers, call.body)
        } catch (any: Exception) {
            return NotificationResult.error(
                message = "${call.method} $uri failed: ${any.message}",
                output = outputProgressCallback(output.copy(attempts = 1)),
            )
        }

        output = output.withResponse(response, configuration, attempts = 1)

        val status = response.status
        if (status !in 200..299) {
            output = outputProgressCallback(output)
            return NotificationResult.error(
                message = unexpectedStatusMessage(call.method, uri, response),
                output = output,
            )
        }

        // No condition: any 2xx is a success
        if (conditions == null) {
            return NotificationResult.ok(outputProgressCallback(output))
        }

        // Conditions on the initial response
        val initialOutcome = try {
            conditions.evaluate(HttpCallCelContext.of(response, configuration, attempt = 1))
        } catch (ex: HttpCallCelEvaluationException) {
            return NotificationResult.error(
                message = "${call.method} $uri: ${ex.message}",
                output = outputProgressCallback(output),
            )
        }
        output = output.copy(condition = initialOutcome)
        when (initialOutcome) {
            HttpCallConditionOutcome.SUCCESS -> return NotificationResult.ok(outputProgressCallback(output))
            HttpCallConditionOutcome.FAILURE -> return NotificationResult.error(
                message = failureMessage(call.method, uri, conditions),
                output = outputProgressCallback(output),
            )

            HttpCallConditionOutcome.PENDING -> {}
        }

        // What to poll
        val pollUri = if (call.method == HttpCallMethod.GET) {
            uri
        } else if (conditions.statusUrl != null) {
            try {
                val path = conditions.statusUrl.evaluate(HttpCallCelContext.of(response, configuration, attempt = 1))
                resolveHttpCallStatusUrl(configuration.url, path)
            } catch (ex: HttpCallCelEvaluationException) {
                return NotificationResult.error(
                    message = "${call.method} $uri: ${ex.message}",
                    output = outputProgressCallback(output),
                )
            } catch (ex: HttpCallUrlException) {
                return NotificationResult.error(
                    message = "${call.method} $uri: the status URL cannot be polled. ${ex.message}",
                    output = outputProgressCallback(output),
                )
            }
        } else {
            return NotificationResult.error(
                message = "${call.method} $uri: the success condition `${conditions.success.expression}` does not hold on the response, and there is no status URL to poll.",
                output = outputProgressCallback(output),
            )
        }

        // Polled in the background, the first poll after one interval
        return NotificationResult.async(
            outputProgressCallback(
                output.copy(
                    statusUrl = pollUri.toString(),
                    pollHeaders = call.headers.map { (name, value) -> HttpNotificationChannelConfigHeader(name, value) },
                    polling = NotificationPollingState.start(
                        now = pollingClock.now(),
                        intervalSeconds = config.intervalSeconds,
                        timeoutSeconds = config.effectiveTimeoutSeconds(settings),
                    ),
                )
            )
        )
    }

    /**
     * One `GET` on the status URL of the call. The deadline and the scheduling of the next poll are
     * handled by the caller.
     */
    override fun poll(record: NotificationRecord): NotificationResult<HttpNotificationChannelOutput> {
        val output = record.result.output?.parse<HttpNotificationChannelOutput>()
            ?: return NotificationResult.error("No output to poll from.")
        val pollUri = output.statusUrl?.let { URI(it) }
            ?: return NotificationResult.error("No status URL to poll.", output)

        // The subscription is the one of the initial request, but its configuration may have changed since
        val validated = validate(record.channelConfig)
        val config = validated.config
            ?: return NotificationResult.error(
                "GET $pollUri cannot be polled: ${validated.message ?: "invalid configuration"}",
                output,
            )
        val configuration = httpConfigurationService.findConfiguration(config.config)
            ?: return NotificationResult.error("HTTP configuration cannot be found: ${config.config}", output)
        val conditions = HttpCallConditions.compile(config)
            ?: return NotificationResult.error(
                "GET $pollUri cannot be polled: there is no success condition.",
                output,
            )

        val settings = cachedSettingsService.getCachedSettings(HttpNotificationSettings::class.java)
        val polled = try {
            Result.success(
                send(
                    configuration = configuration,
                    settings = settings,
                    method = HttpCallMethod.GET,
                    uri = pollUri,
                    headers = output.pollHeaders.map { it.name to it.value },
                    body = null,
                )
            )
        } catch (any: Exception) {
            Result.failure(any)
        }

        return HttpCallPolls.afterPoll(
            output = output,
            pollUri = pollUri,
            polled = polled,
            conditions = conditions,
            configuration = configuration,
        )
    }

    private fun send(
        configuration: HttpConfiguration,
        settings: HttpNotificationSettings,
        method: HttpCallMethod,
        uri: URI,
        headers: List<Pair<String, String>>,
        body: JsonNode?,
    ) = executeHttpCall(
        configuration = configuration,
        method = method,
        uri = uri,
        headers = headers,
        body = body,
        requestTimeout = Duration.ofSeconds(settings.requestTimeoutSeconds.toLong()),
        maxResponseBytes = settings.maxResponseBytes,
    )

    companion object {
        /**
         * Number of consecutive transport errors, 5xx or 429 tolerated while polling: one more is an error.
         */
        const val MAX_CONSECUTIVE_POLL_ERRORS = HttpCallPolls.MAX_CONSECUTIVE_POLL_ERRORS
    }
}
