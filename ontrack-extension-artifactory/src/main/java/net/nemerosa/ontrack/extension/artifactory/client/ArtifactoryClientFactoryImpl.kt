package net.nemerosa.ontrack.extension.artifactory.client

import net.nemerosa.ontrack.extension.artifactory.configuration.ArtifactoryConfiguration
import net.nemerosa.ontrack.extension.support.client.restClientBuilder
import org.springframework.stereotype.Component

@Component
class ArtifactoryClientFactoryImpl() :
    ArtifactoryClientFactory {

    override fun getClient(configuration: ArtifactoryConfiguration): ArtifactoryClient {
        val user = requireNotNull(configuration.user) { "Username must not be null" }
        val password = requireNotNull(configuration.password) { "Password must not be null" }
        val restClient = restClientBuilder(baseUrl = configuration.url)
            .defaultHeaders { it.setBasicAuth(user, password) }
            .build()
        return ArtifactoryClientImpl(restClient)
    }
}
