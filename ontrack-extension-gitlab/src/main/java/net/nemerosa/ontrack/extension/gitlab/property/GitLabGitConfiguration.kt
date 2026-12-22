package net.nemerosa.ontrack.extension.gitlab.property

import net.nemerosa.ontrack.extension.git.model.GitConfiguration
import net.nemerosa.ontrack.extension.issues.model.ConfiguredIssueService
import net.nemerosa.ontrack.git.GitRepositoryAuthenticator
import net.nemerosa.ontrack.git.UsernamePasswordGitRepositoryAuthenticator

class GitLabGitConfiguration(
    val property: GitLabProjectConfigurationProperty,
    override val configuredIssueService: ConfiguredIssueService?,
) : GitConfiguration {

    companion object {

        const val CONFIGURATION_REPOSITORY_SEPARATOR = ":"

        /**
         * User name used for HTTPS Git authentication.
         *
         * GitLab accepts any user name beside a personal access token, and the configuration therefore holds
         * none: `oauth2` is the name GitLab's own documentation uses.
         */
        const val GIT_USER = "oauth2"
    }

    override val type: String = "gitlab"

    override val name: String
        get() = property.configuration.name

    override val remote: String
        get() = String.format(
            "%s/%s.git",
            property.configuration.url,
            property.repository
        )

    /**
     * `null` when the configuration holds no token.
     */
    override val authenticator: GitRepositoryAuthenticator?
        get() = property.configuration.token?.let { token ->
            UsernamePasswordGitRepositoryAuthenticator(
                GIT_USER,
                token
            )
        }

    override val commitLink: String
        get() = String.format(
            // `/-/` is GitLab's canonical form; the legacy one without it only redirects, and a change
            // log must not render two link shapes for the same project.
            "%s/%s/-/commit/{commit}",
            property.configuration.url,
            property.repository
        )

    override val fileAtCommitLink: String
        get() = String.format(
            "%s/%s/-/blob/{commit}/{path}",
            property.configuration.url,
            property.repository
        )

    override val indexationInterval: Int
        get() = property.indexationInterval
}
