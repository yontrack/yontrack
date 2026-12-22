package net.nemerosa.ontrack.kdsl.connector.support

import net.nemerosa.ontrack.kdsl.connector.Connector
import net.nemerosa.ontrack.kdsl.connector.ConnectorResponse
import net.nemerosa.ontrack.kdsl.connector.ConnectorResponseBody
import net.nemerosa.ontrack.kdsl.connector.FileContent
import org.springframework.core.io.ByteArrayResource
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.util.LinkedMultiValueMap
import org.springframework.util.MultiValueMap
import org.springframework.web.client.RestClient
import org.springframework.web.client.toEntity
import org.springframework.web.util.UriComponentsBuilder
import java.nio.charset.Charset


class DefaultConnector(
    override val url: String,
    private val defaultHeaders: Map<String, String> = emptyMap(),
) : Connector {

    constructor(
        url: String,
        token: String,
    ) : this(
        url = url,
        defaultHeaders = mapOf(X_ONTRACK_TOKEN to token),
    )

    companion object {
        const val X_ONTRACK_TOKEN = "X-Ontrack-Token"
    }

    override val token: String?
        get() = defaultHeaders[X_ONTRACK_TOKEN]

    override val headers: Map<String, String>
        get() = defaultHeaders

    @Suppress("VulnerableCodeUsages")
    override fun get(
        path: String,
        query: Map<String, String>,
        headers: Map<String, String>,
        noAuth: Boolean,
    ): ConnectorResponse {
        val uri = if (query.isNotEmpty()) {
            UriComponentsBuilder.fromPath(path)
                .apply {
                    query.forEach { (name, value) ->
                        queryParam(name, value)
                    }
                }
                .build()
                .toUriString()
        } else {
            path
        }
        val response = restClient(headers, noAuth).get().uri(uri).retrieve().toEntity<ByteArray>()
        return RestClientConnectorResponse(response)
    }

    class RestClientConnectorResponse(
        private val response: ResponseEntity<ByteArray>,
    ) : ConnectorResponse {
        override val statusCode: Int
            get() = response.statusCode.value()
        override val body: ConnectorResponseBody = object : ConnectorResponseBody {
            override fun asTextOrNull(charset: Charset): String? =
                response.body?.toString(charset)

            override fun asText(charset: Charset): String =
                asTextOrNull(charset) ?: ""

            override fun asBytes(): ByteArray = response.body ?: ByteArray(0)
        }
    }

    override fun post(path: String, headers: Map<String, String>, body: Any?): ConnectorResponse {
        val response = restClient(headers).post().uri(path)
            .apply { if (body != null) body(body) }
            .retrieve()
            .toEntity<ByteArray>()
        return RestClientConnectorResponse(response)
    }

    override fun put(path: String, headers: Map<String, String>, body: Any?) {
        restClient(headers).put().uri(path)
            .apply { if (body != null) body(body) }
            .retrieve()
            .toBodilessEntity()
    }

    override fun delete(path: String, headers: Map<String, String>): ConnectorResponse {
        val response = restClient(headers).delete().uri(path).retrieve().toEntity<ByteArray>()
        return RestClientConnectorResponse(response)
    }

    override fun uploadFile(
        path: String,
        headers: Map<String, String>,
        file: FileContent,
        fields: Map<String, String>,
    ): ConnectorResponse {
        val actualHeaders = headers.toMutableMap()
        actualHeaders["Content-Type"] = MediaType.MULTIPART_FORM_DATA.toString()

        val resource = object : ByteArrayResource(file.content) {
            override fun getFilename(): String = file.name
        }

        // File part
        val fileHeaders = HttpHeaders()
        fileHeaders.contentType = MediaType.parseMediaType(file.type)
        val fileEntity = HttpEntity<ByteArrayResource>(resource, fileHeaders)
        val body: MultiValueMap<String, Any> = LinkedMultiValueMap()
        body.add(file.name, fileEntity)
        fields.forEach { (name, value) ->
            body.add(name, value)
        }

        // The multipart content type, given as a header, gets its boundary from the form converter
        val response = restClient(actualHeaders).post().uri(path)
            .body(body)
            .retrieve()
            .toEntity<ByteArray>()
        return RestClientConnectorResponse(response)
    }

    private fun restClient(
        headers: Map<String, String>,
        noAuth: Boolean = false,
    ): RestClient {
        var builder = restClientBuilder(baseUrl = url)
        defaultHeaders.forEach { (name, value) ->
            if ((name != "Authorization" && name != X_ONTRACK_TOKEN) || !noAuth) {
                builder = builder.defaultHeader(name, value)
            }
        }
        headers.forEach { (name, value) ->
            builder = builder.defaultHeader(name, value)
        }
        return builder.build()
    }
}