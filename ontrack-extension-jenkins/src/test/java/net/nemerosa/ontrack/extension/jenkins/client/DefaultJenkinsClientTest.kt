package net.nemerosa.ontrack.extension.jenkins.client

import io.mockk.mockk
import net.nemerosa.ontrack.extension.support.client.restClientBuilder
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.test.web.client.ExpectedCount.once
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.web.client.RestClient
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class DefaultJenkinsClientTest {

    private lateinit var jenkinsClient: JenkinsClient

    @BeforeEach
    fun before() {
        val url = "http://jenkins"
        val client = mockk<RestClient>()
        jenkinsClient = DefaultJenkinsClient(url, client)
    }

    @Test
    fun getSimpleJobUrl(): Unit {
        val (name, url) = jenkinsClient.getJob("test")
        assertEquals("test", name)
        assertEquals("http://jenkins/job/test", url)
    }

    @Test
    fun getFolderJobUrl() {
        val (name, url) = jenkinsClient.getJob("test/test-master/test-master-build")
        assertEquals("test-master-build", name)
        assertEquals("http://jenkins/job/test/job/test-master/job/test-master-build", url)
    }

    @Test
    fun getCompleteFolderJobUrl(): Unit {
        val (name, url) = jenkinsClient.getJob("test/job/test-master/job/test-master-build")
        assertEquals("test-master-build", name)
        assertEquals("http://jenkins/job/test/job/test-master/job/test-master-build", url)
    }
}
/**
 * Polling of a queue item and of a build: relative to the configured URL (#2157).
 */
class DefaultJenkinsClientPollingTest {

    private fun client(): Pair<JenkinsClient, MockRestServiceServer> {
        val builder = restClientBuilder(baseUrl = "http://jenkins")
        val server = MockRestServiceServer.bindTo(builder).build()
        return DefaultJenkinsClient("http://jenkins", builder.build()) to server
    }

    @Test
    fun `Build polled through the job path relative to the configured URL`() {
        val (jenkinsClient, server) = client()
        server.expect(once(), requestTo("http://jenkins/job/folder/job/my%20job/12/api/json"))
            .andExpect(method(HttpMethod.GET))
            .andRespond(
                withSuccess(
                    """{"id":"12","building":false,"url":"http://root/job/folder/job/my%20job/12/","result":"SUCCESS"}""",
                    MediaType.APPLICATION_JSON
                )
            )

        val build = jenkinsClient.getBuild("folder/my job", 12)

        assertNotNull(build) {
            assertEquals("http://root/job/folder/job/my%20job/12/", it.url)
            assertEquals(true, it.successful)
        }
        server.verify()
    }

    @Test
    fun `Queue item polled relative to the configured URL when Jenkins reports another root URL`() {
        val (jenkinsClient, server) = client()
        server.expect(once(), requestTo("http://jenkins/queue/item/1234/api/json"))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess("""{"cancelled":false}""", MediaType.APPLICATION_JSON))

        val item = jenkinsClient.getQueueItem("https://jenkins.example.com/ci/queue/item/1234/")

        assertNotNull(item) {
            assertEquals(false, it.cancelled)
        }
        server.verify()
    }

    @Test
    fun `Queue item outside of the queue polled at its URL, not encoded again`() {
        val (jenkinsClient, server) = client()
        server.expect(once(), requestTo("http://other/some%20item/api/json"))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess("""{"cancelled":true}""", MediaType.APPLICATION_JSON))

        val item = jenkinsClient.getQueueItem("http://other/some%20item/")

        assertNotNull(item) {
            assertEquals(true, it.cancelled)
        }
        server.verify()
    }
}
