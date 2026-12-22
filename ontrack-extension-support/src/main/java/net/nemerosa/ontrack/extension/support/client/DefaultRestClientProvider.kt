package net.nemerosa.ontrack.extension.support.client

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient

@Component
@ConditionalOnWebApplication
open class DefaultRestClientProvider : RestClientProvider {

    override fun createRestClient(
        rootUri: String,
        configuration: RestClient.Builder.() -> Unit
    ): RestClient =
        createRestClientBuilder(rootUri, configuration).build()

    /**
     * Configured builder, before it is built — the mock provider binds its server to it.
     */
    protected fun createRestClientBuilder(
        rootUri: String,
        configuration: RestClient.Builder.() -> Unit
    ): RestClient.Builder =
        restClientBuilder(baseUrl = rootUri).apply(configuration)

}
