package net.nemerosa.ontrack.extension.notifications.http.channel

import net.nemerosa.ontrack.extension.notifications.channels.NotificationResult
import net.nemerosa.ontrack.extension.notifications.http.config.HttpConfiguration
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import java.net.URI

/**
 * Decisions of the `http` channel on its responses, with no I/O: what one poll of a status URL leads to
 * (decisions 17 and 18), as well as the messages of the channel.
 */
object HttpCallPolls {

    /**
     * Number of consecutive transport errors, 5xx or 429 tolerated while polling: one more is an error.
     */
    const val MAX_CONSECUTIVE_POLL_ERRORS = 3

    /**
     * Outcome of one poll.
     *
     * @param output Output before the poll, as recorded after the previous one
     * @param pollUri URL which was polled
     * @param polled Response of the poll, or the transport error which prevented any
     * @param conditions Conditions of the call
     * @param configuration HTTP configuration of the call
     * @return Still pending ([asynchronous][NotificationResult.async], to be polled again), or a final `OK` or
     * `ERROR`, with the output updated by the poll
     */
    fun afterPoll(
        output: HttpNotificationChannelOutput,
        pollUri: URI,
        polled: Result<HttpCallResponse>,
        conditions: HttpCallConditions,
        configuration: HttpConfiguration,
    ): NotificationResult<HttpNotificationChannelOutput> {
        val attempt = output.attempts + 1
        val response = polled.getOrElse { error ->
            val consecutiveErrors = output.consecutiveErrors + 1
            val updated = output.copy(
                status = null,
                headers = emptyMap(),
                body = null,
                truncated = false,
                attempts = attempt,
                condition = null,
                consecutiveErrors = consecutiveErrors,
            )
            return if (consecutiveErrors > MAX_CONSECUTIVE_POLL_ERRORS) {
                NotificationResult.error(
                    message = "GET $pollUri failed $consecutiveErrors times in a row: ${error.message}",
                    output = updated,
                )
            } else {
                NotificationResult.async(updated)
            }
        }

        val received = output.withResponse(response, configuration, attempts = attempt).copy(condition = null)
        val status = response.status
        return when {
            status in 200..299 -> {
                val reset = received.copy(consecutiveErrors = 0)
                val outcome = try {
                    conditions.evaluate(HttpCallCelContext.of(response, configuration, attempt))
                } catch (ex: HttpCallCelEvaluationException) {
                    return NotificationResult.error(message = "GET $pollUri: ${ex.message}", output = reset)
                }
                val evaluated = reset.copy(condition = outcome)
                when (outcome) {
                    HttpCallConditionOutcome.SUCCESS -> NotificationResult.ok(evaluated)
                    HttpCallConditionOutcome.FAILURE -> NotificationResult.error(
                        message = failureMessage(HttpCallMethod.GET, pollUri, conditions),
                        output = evaluated,
                    )

                    HttpCallConditionOutcome.PENDING -> NotificationResult.async(evaluated)
                }
            }

            status >= 500 || status == HttpStatus.TOO_MANY_REQUESTS.value() -> {
                val consecutiveErrors = output.consecutiveErrors + 1
                val counted = received.copy(consecutiveErrors = consecutiveErrors)
                if (consecutiveErrors > MAX_CONSECUTIVE_POLL_ERRORS) {
                    NotificationResult.error(
                        message = "GET $pollUri failed with ${statusText(status)} $consecutiveErrors times in a row.",
                        output = counted,
                    )
                } else {
                    NotificationResult.async(counted)
                }
            }

            else -> NotificationResult.error(
                message = unexpectedStatusMessage(HttpCallMethod.GET, pollUri, response),
                output = received,
            )
        }
    }

    /**
     * Output updated with a response.
     */
    fun HttpNotificationChannelOutput.withResponse(
        response: HttpCallResponse,
        configuration: HttpConfiguration,
        attempts: Int,
    ) = copy(
        status = response.status,
        headers = response.outputHeaders(configuration),
        body = response.bodyAsJson(),
        truncated = response.truncated,
        attempts = attempts,
    )

    fun statusText(status: Int) =
        listOfNotNull(status, HttpStatus.resolve(status)?.reasonPhrase).joinToString(" ")

    fun unexpectedStatusMessage(method: HttpCallMethod, uri: URI, response: HttpCallResponse): String {
        val statusText = statusText(response.status)
        return if (response.status in 300..399) {
            "$method $uri was redirected ($statusText) to ${response.headers.getFirst(HttpHeaders.LOCATION)}, which is not followed."
        } else {
            "$method $uri failed with $statusText."
        }
    }

    fun failureMessage(method: HttpCallMethod, uri: URI, conditions: HttpCallConditions) =
        "$method $uri: the failure condition `${conditions.failure?.expression}` holds."
}
