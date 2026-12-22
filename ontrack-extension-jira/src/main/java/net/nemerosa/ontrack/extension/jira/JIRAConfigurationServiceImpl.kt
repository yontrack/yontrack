package net.nemerosa.ontrack.extension.jira

import net.nemerosa.ontrack.extension.jira.tx.JIRASessionFactory
import net.nemerosa.ontrack.extension.support.AbstractConfigurationService
import net.nemerosa.ontrack.model.events.EventFactory
import net.nemerosa.ontrack.model.events.EventPostService
import net.nemerosa.ontrack.model.security.EncryptionService
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.support.ConfigurationRepository
import net.nemerosa.ontrack.model.support.ConnectionResult
import net.nemerosa.ontrack.model.support.OntrackConfigProperties
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class JIRAConfigurationServiceImpl(
    configurationRepository: ConfigurationRepository,
    securityService: SecurityService,
    encryptionService: EncryptionService,
    eventPostService: EventPostService,
    eventFactory: EventFactory,
    private val jiraSessionFactory: JIRASessionFactory,
    ontrackConfigProperties: OntrackConfigProperties,
) : AbstractConfigurationService<JIRAConfiguration>(
    JIRAConfiguration::class.java,
    configurationRepository,
    securityService,
    encryptionService,
    eventPostService,
    eventFactory,
    ontrackConfigProperties
), JIRAConfigurationService {

    override val type: String = "jira"

    override fun validate(configuration: JIRAConfiguration): ConnectionResult =
        try {
            jiraSessionFactory.create(configuration).use { jiraSession ->
                // Gets the list of projects
                jiraSession.client.projects
            }
            // OK
            ConnectionResult.ok()
        } catch (ex: Exception) {
            ConnectionResult.error(ex)
        }
}
