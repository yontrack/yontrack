package net.nemerosa.ontrack.extension.support.client

import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.content
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.body
import tools.jackson.databind.JsonNode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RestClientsTest {

    data class Sample(val name: String, val count: Int)

    data class Ordered(val zeta: Int, val alpha: Int)

    @Test
    fun `the JSON converter is the Jackson 3 one`() {
        val converters = clientMessageConverters()
        assertTrue(converters.any { it is JacksonJsonHttpMessageConverter })
    }

    @Test
    fun `reading a JSON node`() {
        val builder = restClientBuilder()
        val server = MockRestServiceServer.bindTo(builder).build()
        val client = builder.build()
        server.expect(requestTo("/sample"))
            .andRespond(withSuccess("""{"name":"test","count":2}""", MediaType.APPLICATION_JSON))

        val node = client.get().uri("/sample").retrieve().body<JsonNode>()

        assertEquals("test", node?.path("name")?.asString())
        assertEquals(2, node?.path("count")?.asInt())
        server.verify()
    }

    @Test
    fun `reading a Kotlin data class ignores the unknown properties`() {
        val builder = restClientBuilder()
        val server = MockRestServiceServer.bindTo(builder).build()
        val client = builder.build()
        server.expect(requestTo("/sample"))
            .andRespond(withSuccess("""{"name":"test","count":2,"unknown":true}""", MediaType.APPLICATION_JSON))

        val sample = client.get().uri("/sample").retrieve().body<Sample>()

        assertEquals(Sample("test", 2), sample)
        server.verify()
    }

    @Test
    fun `writing keeps the declaration order of the properties`() {
        val builder = restClientBuilder()
        val server = MockRestServiceServer.bindTo(builder).build()
        val client = builder.build()
        server.expect(requestTo("/sample"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(content().string("""{"zeta":1,"alpha":2}"""))
            .andRespond(withSuccess("""{"name":"test","count":2}""", MediaType.APPLICATION_JSON))

        client.post().uri("/sample").body(Ordered(zeta = 1, alpha = 2)).retrieve().body<Sample>()

        server.verify()
    }

}
