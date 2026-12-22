package net.nemerosa.ontrack.extension.jenkins.model

import net.nemerosa.ontrack.extension.jenkins.JenkinsConfiguration
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class JenkinsConfigurationTest {

    @Test
    fun obfuscate() {
        var config = JenkinsConfiguration("Test", "http://host", "user", "secret")
        assertEquals("secret", config.password)
        config = config.obfuscate()
        assertEquals("", config.password)
    }

}
