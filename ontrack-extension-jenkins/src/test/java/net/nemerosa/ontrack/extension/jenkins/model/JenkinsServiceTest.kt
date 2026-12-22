package net.nemerosa.ontrack.extension.jenkins.model

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.nemerosa.ontrack.extension.jenkins.JenkinsConfiguration
import net.nemerosa.ontrack.extension.jenkins.JenkinsConfigurationService
import net.nemerosa.ontrack.extension.jenkins.JenkinsConfigurationServiceImpl
import net.nemerosa.ontrack.extension.jenkins.client.JenkinsClient
import net.nemerosa.ontrack.extension.jenkins.client.JenkinsClientFactory
import net.nemerosa.ontrack.model.security.EncryptionService
import net.nemerosa.ontrack.model.support.ConfigurationRepository
import net.nemerosa.ontrack.model.support.OntrackConfigProperties
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class JenkinsServiceTest {

    private lateinit var configurationRepository: ConfigurationRepository
    private lateinit var jenkinsService: JenkinsConfigurationService
    private lateinit var encryptionService: EncryptionService

    @BeforeEach
    fun before() {
        configurationRepository = mockk(relaxed = true)
        encryptionService = mockk(relaxed = true)

        val okJenkinsClient = mockk<JenkinsClient>(relaxed = true)
        val jenkinsClientFactory = mockk<JenkinsClientFactory>()
        every { jenkinsClientFactory.getClient(any()) } returns okJenkinsClient

        jenkinsService = JenkinsConfigurationServiceImpl(
            configurationRepository,
            mockk(relaxed = true),
            encryptionService,
            mockk(relaxed = true),
            mockk(relaxed = true),
            jenkinsClientFactory,
            OntrackConfigProperties(),
        )
    }

    @Test
    fun update_name_check() {
        assertThrows<IllegalStateException> {
            jenkinsService.updateConfiguration("test", JenkinsConfiguration("Test", "http://host", "user", ""))
        }
    }

    @Test
    fun update_blank_password() {
        every { encryptionService.encrypt("secret") } returns "xxxxx"
        every { encryptionService.decrypt("xxxxx") } returns "secret"
        every { configurationRepository.find(JenkinsConfiguration::class.java, "test") } returns
                JenkinsConfiguration("test", "http://host", "user", "xxxxx")
        jenkinsService.updateConfiguration("test", JenkinsConfiguration("test", "http://host", "user", ""))
        verify(exactly = 1) {
            configurationRepository.save(JenkinsConfiguration("test", "http://host", "user", "xxxxx"))
        }
    }

    @Test
    fun update_blank_password_for_different_user() {
        every { encryptionService.encrypt("") } returns "xxxxx"
        every { configurationRepository.find(JenkinsConfiguration::class.java, "test") } returns
                JenkinsConfiguration("test", "http://host", "user", "xxxxx")
        jenkinsService.updateConfiguration("test", JenkinsConfiguration("test", "http://host", "user1", ""))
        verify(exactly = 1) {
            configurationRepository.save(JenkinsConfiguration("test", "http://host", "user1", "xxxxx"))
        }
    }

    @Test
    fun update_new_password() {
        every { encryptionService.encrypt("pwd") } returns "xxxxx"
        every { configurationRepository.find(JenkinsConfiguration::class.java, "test") } returns
                JenkinsConfiguration("test", "http://host", "user", "xxxxx")
        jenkinsService.updateConfiguration("test", JenkinsConfiguration("test", "http://host", "user", "pwd"))
        verify(exactly = 1) {
            configurationRepository.save(JenkinsConfiguration("test", "http://host", "user", "xxxxx"))
        }
    }

}
