package net.nemerosa.ontrack.extension.jira.tx

import net.nemerosa.ontrack.extension.jira.JIRAConfiguration
import net.nemerosa.ontrack.extension.jira.client.JIRAClient
import net.nemerosa.ontrack.extension.jira.client.JIRAClient.Companion.PROPERTY_JIRA_CLIENT_TYPE
import net.nemerosa.ontrack.extension.jira.client.JIRAClient.Companion.PROPERTY_JIRA_CLIENT_TYPE_DEFAULT
import net.nemerosa.ontrack.extension.jira.client.JIRAClientImpl
import net.nemerosa.ontrack.extension.support.client.RestClientProvider
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.http.HttpHeaders
import org.springframework.stereotype.Component

@Component
@ConditionalOnProperty(
    name = [PROPERTY_JIRA_CLIENT_TYPE],
    havingValue = PROPERTY_JIRA_CLIENT_TYPE_DEFAULT,
    matchIfMissing = true,
)
class JIRASessionFactoryImpl(
    private val restClientProvider: RestClientProvider,
) : JIRASessionFactory {

    override fun create(configuration: JIRAConfiguration): JIRASession {

        // Creates an HTTP client
        val restClient = restClientProvider.createRestClient(
            rootUri = configuration.apiUrl
                ?.takeIf { it.isNotBlank() }
                ?: configuration.url
        ) {
            if (configuration.user.isNullOrBlank()) {
                if (!configuration.password.isNullOrBlank()) {
                    // Password as a token
                    this.defaultHeader(
                        HttpHeaders.AUTHORIZATION,
                        "Bearer ${configuration.password}"
                    )
                }
            } else {
                val user = requireNotNull(configuration.user) { "Username must not be null" }
                val password = requireNotNull(configuration.password) { "Password must not be null" }
                defaultHeaders { it.setBasicAuth(user, password) }
            }
        }

        // Creates the client
        val client: JIRAClient = JIRAClientImpl(restClient)

        // Creates the session
        return object : JIRASession {

            override fun getClient(): JIRAClient {
                return client
            }

            override fun close() {
                client.close()
            }
        }
    }
}
