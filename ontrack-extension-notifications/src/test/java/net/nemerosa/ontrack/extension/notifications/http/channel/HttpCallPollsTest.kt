package net.nemerosa.ontrack.extension.notifications.http.channel

import net.nemerosa.ontrack.extension.notifications.channels.NotificationResultType
import net.nemerosa.ontrack.extension.notifications.http.config.HttpConfiguration
import net.nemerosa.ontrack.extension.notifications.polling.NotificationPollingState
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.http.HttpHeaders
import java.io.IOException
import java.net.URI
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class HttpCallPollsTest {

    private val configuration = HttpConfiguration(name = "deployments", url = "https://deploy.example.com/api")

    private val pollUri = URI("https://deploy.example.com/api/deployments/d-1")

    private val succeeded = "response.body.status == 'SUCCEEDED'"
    private val failed = "response.body.status == 'FAILED'"

    private val conditions = assertNotNull(
        HttpCallConditions.compile(
            HttpNotificationChannelConfig(
                config = "deployments",
                successCondition = succeeded,
                failureCondition = failed,
            )
        )
    )

    private val polling = NotificationPollingState.start(
        now = LocalDateTime.of(2026, 12, 23, 10, 0),
        intervalSeconds = 10,
        timeoutSeconds = 300,
    )

    private fun output(attempts: Int = 1, consecutiveErrors: Int = 0) = HttpNotificationChannelOutput(
        method = HttpCallMethod.GET,
        url = pollUri.toString(),
        status = 200,
        attempts = attempts,
        statusUrl = pollUri.toString(),
        condition = HttpCallConditionOutcome.PENDING,
        consecutiveErrors = consecutiveErrors,
        polling = polling,
    )

    private fun response(status: Int, body: String? = null, contentType: String = "application/json") =
        Result.success(
            HttpCallResponse(
                status = status,
                headers = HttpHeaders().apply { if (body != null) set(HttpHeaders.CONTENT_TYPE, contentType) },
                body = body?.toByteArray() ?: ByteArray(0),
                truncated = false,
            )
        )

    private fun deployment(status: String) = response(200, """{"id":"d-1","status":"$status"}""")

    private fun poll(
        polled: Result<HttpCallResponse>,
        output: HttpNotificationChannelOutput = output(),
    ) = HttpCallPolls.afterPoll(
        output = output,
        pollUri = pollUri,
        polled = polled,
        conditions = conditions,
        configuration = configuration,
    )

    @Test
    fun `Still pending`() {
        val result = poll(deployment("RUNNING"), output(attempts = 2))
        assertEquals(NotificationResultType.ASYNC, result.type)
        val output = assertNotNull(result.output)
        assertEquals(3, output.attempts)
        assertEquals(HttpCallConditionOutcome.PENDING, output.condition)
        assertEquals("RUNNING", output.body?.path("status")?.asString())
        assertEquals(polling, output.polling, "The polling state is kept")
        assertEquals(pollUri.toString(), output.statusUrl)
    }

    @Test
    fun `Success`() {
        val result = poll(deployment("SUCCEEDED"))
        assertEquals(NotificationResultType.OK, result.type)
        assertEquals(HttpCallConditionOutcome.SUCCESS, result.output?.condition)
        assertEquals(2, result.output?.attempts)
    }

    @Test
    fun `Failure`() {
        val result = poll(deployment("FAILED"))
        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals("GET $pollUri: the failure condition `$failed` holds.", result.message)
        assertEquals(HttpCallConditionOutcome.FAILURE, result.output?.condition)
    }

    @Test
    fun `A 2xx resets the consecutive errors`() {
        val result = poll(deployment("RUNNING"), output(consecutiveErrors = 3))
        assertEquals(NotificationResultType.ASYNC, result.type)
        assertEquals(0, result.output?.consecutiveErrors)
    }

    @ParameterizedTest
    @ValueSource(ints = [429, 500, 502, 503, 504])
    fun `A 5xx or a 429 is tolerated up to 3 times in a row`(status: Int) {
        val result = poll(response(status, """{"error":"busy"}"""), output(consecutiveErrors = 2))
        assertEquals(NotificationResultType.ASYNC, result.type, result.message)
        val output = assertNotNull(result.output)
        assertEquals(3, output.consecutiveErrors)
        assertEquals(status, output.status)
        assertNull(output.condition)
    }

    @Test
    fun `A 4th 5xx in a row is an error`() {
        val result = poll(response(503, """{"error":"busy"}"""), output(consecutiveErrors = 3))
        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals("GET $pollUri failed with 503 Service Unavailable 4 times in a row.", result.message)
        assertEquals(4, result.output?.consecutiveErrors)
    }

    @Test
    fun `A transport error is tolerated up to 3 times in a row`() {
        val result = poll(Result.failure(IOException("Connection reset")), output(attempts = 4, consecutiveErrors = 2))
        assertEquals(NotificationResultType.ASYNC, result.type)
        val output = assertNotNull(result.output)
        assertEquals(3, output.consecutiveErrors)
        assertEquals(5, output.attempts)
        assertNull(output.status)
        assertNull(output.body)
        assertNull(output.condition)
        assertEquals(emptyMap(), output.headers)
    }

    @Test
    fun `A 4th transport error in a row is an error`() {
        val result = poll(Result.failure(IOException("Connection reset")), output(consecutiveErrors = 3))
        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals("GET $pollUri failed 4 times in a row: Connection reset", result.message)
    }

    @ParameterizedTest
    @ValueSource(ints = [400, 401, 403, 404, 410])
    fun `A 4xx is an error at once`(status: Int) {
        val result = poll(response(status, """{"error":"no"}"""))
        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals(true, result.message?.startsWith("GET $pollUri failed with $status"), result.message)
        assertEquals(status, result.output?.status)
    }

    @Test
    fun `A redirect is an error at once`() {
        val result = poll(
            Result.success(
                HttpCallResponse(
                    status = 302,
                    headers = HttpHeaders().apply { set(HttpHeaders.LOCATION, "https://elsewhere.example.com") },
                    body = ByteArray(0),
                    truncated = false,
                )
            )
        )
        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals(
            "GET $pollUri was redirected (302 Found) to https://elsewhere.example.com, which is not followed.",
            result.message
        )
    }

    @Test
    fun `A non-JSON body is an error`() {
        val result = poll(response(200, "<html/>", "text/html"))
        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals(
            "GET $pollUri: The response body is not JSON (text/html), conditions cannot be evaluated.",
            result.message
        )
    }

    @Test
    fun `The attempt is available to the conditions`() {
        val byAttempt = assertNotNull(
            HttpCallConditions.compile(
                HttpNotificationChannelConfig(config = "deployments", successCondition = "attempt == 3")
            )
        )
        val pending = HttpCallPolls.afterPoll(output(attempts = 1), pollUri, deployment("RUNNING"), byAttempt, configuration)
        assertEquals(NotificationResultType.ASYNC, pending.type)
        val done = HttpCallPolls.afterPoll(assertNotNull(pending.output), pollUri, deployment("RUNNING"), byAttempt, configuration)
        assertEquals(NotificationResultType.OK, done.type)
        assertEquals(3, done.output?.attempts)
    }
}
