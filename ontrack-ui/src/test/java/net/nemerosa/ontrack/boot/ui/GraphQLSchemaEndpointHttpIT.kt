package net.nemerosa.ontrack.boot.ui

import net.nemerosa.ontrack.boot.Application
import net.nemerosa.ontrack.graphql.actuator.SchemaActuatorController
import net.nemerosa.ontrack.it.AbstractDSLTestSupport
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalManagementPort
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The `graphql` management endpoint serves the schema (SDL) in UTF-8: without a charset, Spring wrote it
 * in ISO-8859-1, and every character outside it - the `—` of some descriptions - came out as `?` in the
 * `ontrack.graphql` dumps which `scripts/dev-graphql-schema.sh` downloads.
 */
@SpringBootTest(
    classes = [Application::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "management.server.port=0",
        "management.endpoints.web.exposure.include=health,info,prometheus,graphql",
    ],
)
class GraphQLSchemaEndpointHttpIT : AbstractDSLTestSupport() {

    @LocalManagementPort
    private var managementPort: Int = 0

    @Autowired
    private lateinit var schemaActuatorController: SchemaActuatorController

    @Test
    fun `The schema is served in UTF-8, every character intact`() {
        val response = HttpClient.newHttpClient().send(
            HttpRequest.newBuilder(URI("http://localhost:$managementPort/manage/graphql")).GET().build(),
            HttpResponse.BodyHandlers.ofByteArray(),
        )
        assertEquals(200, response.statusCode())
        val contentType = response.headers().firstValue("Content-Type").orElse("")
        assertTrue(contentType.contains("charset=UTF-8", ignoreCase = true), "UTF-8 schema: $contentType")
        assertEquals(
            schemaActuatorController.schemaDsl(),
            response.body().toString(Charsets.UTF_8),
            "The downloaded schema is the printed one, byte for byte",
        )
    }
}
