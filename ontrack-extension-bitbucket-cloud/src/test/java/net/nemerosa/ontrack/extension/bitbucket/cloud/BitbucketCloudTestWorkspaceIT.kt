package net.nemerosa.ontrack.extension.bitbucket.cloud

import tools.jackson.databind.JsonNode
import net.nemerosa.ontrack.extension.support.client.restClientBuilder
import org.springframework.web.client.RestClient
import org.springframework.web.client.body
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Checks the test workspace itself: the secrets behind the real tests, and the fixture repository.
 */
class BitbucketCloudTestWorkspaceIT {

    private val env: BitbucketCloudTestEnv get() = bitbucketCloudTestEnv

    private fun basic(identity: BitbucketCloudTestIdentity): RestClient =
        restClientBuilder(baseUrl = BitbucketCloudTestRestApi.ROOT)
            .defaultHeaders { it.setBasicAuth(identity.email, identity.token) }
            .build()

    private fun bearer(token: String): RestClient =
        restClientBuilder(baseUrl = BitbucketCloudTestRestApi.ROOT)
            .defaultHeader("Authorization", "Bearer $token")
            .build()

    private fun assertReadsRepository(template: RestClient) {
        val repository = template.get()
            .uri("/2.0/repositories/{workspace}/{repository}", env.workspace, env.repository)
            .retrieve()
            .body<JsonNode>()
        assertNotNull(repository, "Repository is readable") {
            assertEquals(env.project, it.path("project").path("key").asText(), "Repository project")
        }
    }

    @TestOnBitbucketCloud
    fun `The tokens are not about to expire`() {
        val days = env.daysBeforeTokensExpire()
        assertTrue(
            days >= 14,
            "The Bitbucket Cloud test tokens expire on ${env.tokensExpiry} ($days day(s) left). " +
                    "Renew them with ontrack-extension-bitbucket-cloud/scripts/bitbucket-cloud-test-workspace.sh."
        )
    }

    @TestOnBitbucketCloud
    fun `The bot reads the fixture repository`() {
        assertReadsRepository(basic(env.bot))
    }

    @TestOnBitbucketCloud
    fun `The approver reads the fixture repository`() {
        assertReadsRepository(basic(env.approver))
    }

    @TestOnBitbucketCloud
    fun `The access token reads the fixture repository`() {
        assertReadsRepository(bearer(env.accessToken))
    }

    @TestOnBitbucketCloud
    fun `The fixture repository holds the fixture pipelines`() {
        val expected = BitbucketCloudTestFixture::class.java
            .getResourceAsStream("${BitbucketCloudTestFixture.RESOURCE_DIR}/${BitbucketCloudTestFixture.PIPELINES_FILE}")
            ?.use { it.reader().readText() }
        val actual = basic(env.bot).get()
            .uri(
                "/2.0/repositories/{workspace}/{repository}/src/{branch}/{path}",
                env.workspace,
                env.repository,
                BitbucketCloudTestFixture.MAIN_BRANCH,
                BitbucketCloudTestFixture.PIPELINES_FILE,
            )
            .retrieve()
            .body<String>()
        assertEquals(
            expected?.trimEnd(),
            actual?.trimEnd(),
            "The fixture pipelines are out of date: re-run the fixture stage of the wizard."
        )
    }

}
