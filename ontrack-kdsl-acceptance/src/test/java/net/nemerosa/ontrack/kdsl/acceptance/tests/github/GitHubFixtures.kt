package net.nemerosa.ontrack.kdsl.acceptance.tests.github

import net.nemerosa.ontrack.kdsl.acceptance.tests.ACCProperties
import net.nemerosa.ontrack.kdsl.connector.support.restClientBuilder
import org.springframework.http.HttpHeaders
import org.springframework.web.client.RestClient

/**
 * Playground client
 */

val gitHubClient: RestClient by lazy {
    restClientBuilder(baseUrl = "https://api.github.com")
        .defaultHeader(
            HttpHeaders.AUTHORIZATION,
            "Bearer ${ACCProperties.GitHub.token}"
        )
        .build()
}
