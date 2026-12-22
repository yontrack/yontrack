package net.nemerosa.ontrack.extension.support.client

import org.springframework.boot.autoconfigure.condition.ConditionalOnNotWebApplication
import org.springframework.http.HttpMethod
import org.springframework.stereotype.Component
import org.springframework.test.web.client.ExpectedCount
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.*
import org.springframework.web.client.RestClient
import org.springframework.web.util.UriComponentsBuilder
import java.net.URLEncoder

@Component
@ConditionalOnNotWebApplication
class MockRestClientProvider : DefaultRestClientProvider() {

    private var context: MockRestClientProviderContext? = null

    override fun createRestClient(
        rootUri: String,
        configuration: RestClient.Builder.() -> Unit
    ): RestClient {
        val builder = createRestClientBuilder(rootUri, configuration)
        context?.start(builder)
        return builder.build()
    }

    fun createSession(): MockRestClientContext {
        val context = MockRestClientProviderContext()
        this.context = context
        return context
    }

    private inner class MockRestClientProviderContext : MockRestClientContext {

        private val actions = mutableListOf<MockRestClientAction>()
        private var mockServer: MockRestServiceServer? = null

        override fun onPostJson(uri: String, body: Any, outcome: MockRestClientOutcome) {
            actions += MockRestClientPostJsonAction(
                path = uri,
                body = body,
                outcome = outcome
            )
        }

        override fun onGetJson(
            uri: String,
            parameters: Map<String, String>,
            outcome: MockRestClientOutcome,
            expectedHeaders: Map<String, String>,
        ) {
            actions += MockRestClientGetJsonAction(
                path = uri,
                parameters = parameters,
                outcome = outcome,
                expectedHeaders = expectedHeaders,
            )
        }

        fun start(builder: RestClient.Builder) {
            mockServer = MockRestServiceServer.bindTo(builder).build()
            mockServer?.let {
                actions.forEach { action ->
                    action.register(it)
                }
            }
        }

        override fun verify() {
            mockServer?.verify()
        }

        override fun close() {
            mockServer?.reset()
        }

    }

    private interface MockRestClientAction {
        fun register(mockServer: MockRestServiceServer)
    }

    private class MockRestClientPostJsonAction(
        private val path: String,
        private val body: Any,
        private val outcome: MockRestClientOutcome
    ) : MockRestClientAction {

        override fun register(mockServer: MockRestServiceServer) {
            mockServer
                .expect(ExpectedCount.once(), requestTo(path))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(JsonBodyMatcher(body)))
                .andRespond(outcome.responseCreator)
        }

    }

    private class MockRestClientGetJsonAction(
        private val path: String,
        private val parameters: Map<String, String>,
        private val outcome: MockRestClientOutcome,
        private val expectedHeaders: Map<String, String> = emptyMap(),
    ) : MockRestClientAction {

        override fun register(mockServer: MockRestServiceServer) {
            @Suppress("VulnerableCodeUsages")
            val completePath = UriComponentsBuilder.fromUriString(path)
                .apply {
                    parameters.forEach { (name, value) ->
                        queryParam(
                            name, URLEncoder.encode(value, Charsets.UTF_8)
                                .replace("+", "%20")
                        )
                    }
                }
                .build()
                .toUriString()
            mockServer
                .expect(ExpectedCount.once(), requestTo(completePath))
                .andExpect(method(HttpMethod.GET))
                .andExpect { request ->
                    expectedHeaders.forEach { (name, expectedValue) ->
                        val actualValue = request.headers.getFirst(name)
                        require(actualValue == expectedValue) {
                            "Expected header '$name' to be '$expectedValue', but was '$actualValue'"
                        }
                    }
                }
                .andRespond(outcome.responseCreator)
        }

    }

}