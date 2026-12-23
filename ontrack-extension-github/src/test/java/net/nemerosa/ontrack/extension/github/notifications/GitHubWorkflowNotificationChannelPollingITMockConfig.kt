package net.nemerosa.ontrack.extension.github.notifications

import io.mockk.every
import io.mockk.mockk
import net.nemerosa.ontrack.extension.github.client.OntrackGitHubClient
import net.nemerosa.ontrack.extension.github.client.OntrackGitHubClientFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary

/**
 * GitHub client mocked for [GitHubWorkflowNotificationChannelPollingIT].
 */
class GitHubWorkflowNotificationChannelPollingITMockConfig {

    @Bean
    @Primary
    fun mockOntrackGitHubClientFactory(): OntrackGitHubClientFactory {
        val factory: OntrackGitHubClientFactory = mockk()
        every { factory.create(any()) } returns client
        return factory
    }

    companion object {
        /**
         * Client returned for any GitHub configuration
         */
        val client: OntrackGitHubClient = mockk()
    }

}
