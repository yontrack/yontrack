package net.nemerosa.ontrack.extension.gitlab.service

import net.nemerosa.ontrack.extension.gitlab.client.GitLabClientFactory
import net.nemerosa.ontrack.extension.gitlab.model.GitLabConfiguration
import net.nemerosa.ontrack.extension.support.AbstractConfigurationService
import net.nemerosa.ontrack.model.events.EventFactory
import net.nemerosa.ontrack.model.events.EventPostService
import net.nemerosa.ontrack.model.security.EncryptionService
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.support.ConfigurationRepository
import net.nemerosa.ontrack.model.support.ConnectionResult
import net.nemerosa.ontrack.model.support.OntrackConfigProperties
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class GitLabConfigurationServiceImpl(
    configurationRepository: ConfigurationRepository,
    securityService: SecurityService,
    encryptionService: EncryptionService,
    eventPostService: EventPostService,
    eventFactory: EventFactory,
    private val gitLabClientFactory: GitLabClientFactory,
    ontrackConfigProperties: OntrackConfigProperties,
) : AbstractConfigurationService<GitLabConfiguration>(
    GitLabConfiguration::class.java,
    configurationRepository,
    securityService,
    encryptionService,
    eventPostService,
    eventFactory,
    ontrackConfigProperties
), GitLabConfigurationService {

    private val logger: Logger = LoggerFactory.getLogger(GitLabConfigurationServiceImpl::class.java)

    override val type: String = "gitlab"

    override fun validate(configuration: GitLabConfiguration): ConnectionResult =
        try {
            // Checks the connection and the token
            gitLabClientFactory.create(configuration).validate()
            // OK
            ConnectionResult.ok()
        } catch (ex: Exception) {
            logger.error(
                String.format(
                    "Cannot validate GitLab configuration: remote: %s, name: %s",
                    configuration.url,
                    configuration.name
                ),
                ex
            )
            ConnectionResult.error(ex)
        }
}
