package net.nemerosa.ontrack.extension.jenkins.model

import net.nemerosa.ontrack.extension.jenkins.JenkinsConfiguration
import net.nemerosa.ontrack.extension.jenkins.JenkinsJobProperty
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class JenkinsJobPropertyTest {

    private val configuration = JenkinsConfiguration(
        "MyConfig",
        "http://jenkins",
        "user",
        "secret"
    )

    @Test
    fun url_simple() {
        val property = JenkinsJobProperty(configuration, "MyJob")
        assertEquals("http://jenkins/job/MyJob", property.url)
    }

    @Test
    fun url_folder_1_slash() {
        val property = JenkinsJobProperty(configuration, "prj/build")
        assertEquals("http://jenkins/job/prj/job/build", property.url)
    }

    @Test
    fun url_folder_2_slash() {
        val property = JenkinsJobProperty(configuration, "prj/branch/build")
        assertEquals("http://jenkins/job/prj/job/branch/job/build", property.url)
    }

    @Test
    fun url_folder_1_job() {
        val property = JenkinsJobProperty(configuration, "prj/job/build")
        assertEquals("http://jenkins/job/prj/job/build", property.url)
    }

    @Test
    fun url_folder_2_job() {
        val property = JenkinsJobProperty(configuration, "prj/job/branch/job/build")
        assertEquals("http://jenkins/job/prj/job/branch/job/build", property.url)
    }

}
