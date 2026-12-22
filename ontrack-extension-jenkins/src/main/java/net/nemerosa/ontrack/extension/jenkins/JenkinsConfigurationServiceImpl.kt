package net.nemerosa.ontrack.extension.jenkins

import net.nemerosa.ontrack.extension.jenkins.client.JenkinsClientFactory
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
class JenkinsConfigurationServiceImpl(
    configurationRepository: ConfigurationRepository,
    securityService: SecurityService,
    encryptionService: EncryptionService,
    eventPostService: EventPostService,
    eventFactory: EventFactory,
    private val jenkinsClientFactory: JenkinsClientFactory,
    ontrackConfigProperties: OntrackConfigProperties,
) : AbstractConfigurationService<JenkinsConfiguration>(
    JenkinsConfiguration::class.java,
    configurationRepository,
    securityService,
    encryptionService,
    eventPostService,
    eventFactory,
    ontrackConfigProperties
), JenkinsConfigurationService {

    override val type: String = "jenkins"

    override fun validate(configuration: JenkinsConfiguration): ConnectionResult {
        val client = jenkinsClientFactory.getClient(configuration)
        return try {
            // Gets the basic info
            client.info
            // OK
            ConnectionResult.ok()
        } catch (ex: Exception) {
            ConnectionResult.error(ex)
        }
    }
}
