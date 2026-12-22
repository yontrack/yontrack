package net.nemerosa.ontrack.extension.jenkins.client

import net.nemerosa.ontrack.common.RunProfile
import net.nemerosa.ontrack.extension.jenkins.JenkinsConfiguration
import net.nemerosa.ontrack.extension.jenkins.JenkinsConfigurationProperties
import net.nemerosa.ontrack.extension.support.client.restClientBuilder
import org.springframework.boot.http.client.HttpClientSettings
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import java.time.Duration

@Component
@Profile("!${RunProfile.DEV}")
class DefaultJenkinsClientFactory(
    private val jenkinsConfigurationProperties: JenkinsConfigurationProperties,
) : JenkinsClientFactory {

    override fun getClient(configuration: JenkinsConfiguration): JenkinsClient {
        val user = requireNotNull(configuration.user) { "Username must not be null" }
        val password = requireNotNull(configuration.password) { "Password must not be null" }
        return DefaultJenkinsClient(
            url = configuration.url,
            client = restClientBuilder(
                baseUrl = configuration.url,
                settings = HttpClientSettings.defaults()
                    .withReadTimeout(Duration.ofSeconds(jenkinsConfigurationProperties.timeout.toLong())),
            )
                .defaultHeaders { it.setBasicAuth(user, password) }
                .build()
        )
    }

}
