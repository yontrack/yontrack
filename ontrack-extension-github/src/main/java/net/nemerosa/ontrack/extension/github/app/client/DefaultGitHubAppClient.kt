package net.nemerosa.ontrack.extension.github.app.client

import tools.jackson.databind.JsonNode
import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.extension.support.client.restClientBuilder
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.body

/**
 * REST client to GitHub.
 *
 * See https://docs.github.com/en/rest/reference/apps
 */
@Component
class DefaultGitHubAppClient : GitHubAppClient {

    override fun getAppInstallations(jwt: String): List<GitHubAppInstallation> =
        client(jwt).get().uri("/app/installations").retrieve().body<JsonNode>()
            ?.values()?.map {
                it.parse()
            }
            ?: emptyList()

    override fun generateInstallationToken(jwt: String, appInstallationId: String): GitHubAppInstallationToken =
        client(jwt).post()
            .uri("/app/installations/$appInstallationId/access_tokens")
            .retrieve()
            .body<GitHubAppInstallationToken>()
            ?: throw GitHubAppClientCannotGetInstallationTokenException(appInstallationId)

    private fun client(jwt: String): RestClient = restClientBuilder(baseUrl = "https://api.github.com")
        .defaultHeader("Authorization", "Bearer $jwt")
        .build()

}