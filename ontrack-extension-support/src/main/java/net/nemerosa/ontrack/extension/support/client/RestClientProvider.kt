package net.nemerosa.ontrack.extension.support.client

import org.springframework.web.client.RestClient

/**
 * This service provides a `RestClient` for services to use.
 *
 * Going through it, rather than through [restClientBuilder] directly, lets the integration tests
 * mock the calls of the client (`MockRestClientProvider`).
 */
interface RestClientProvider {

    /**
     * Gets a REST client.
     *
     * @param rootUri Root of the relative paths
     * @param configuration Additional configuration of the builder (headers, authentication...)
     */
    fun createRestClient(
        rootUri: String,
        configuration: RestClient.Builder.() -> Unit,
    ): RestClient

}
