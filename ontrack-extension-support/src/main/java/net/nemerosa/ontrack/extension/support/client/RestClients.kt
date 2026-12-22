package net.nemerosa.ontrack.extension.support.client

import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder
import org.springframework.boot.http.client.HttpClientSettings
import org.springframework.http.converter.HttpMessageConverter
import org.springframework.http.converter.HttpMessageConverters
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.web.client.RestClient
import org.springframework.web.util.DefaultUriBuilderFactory
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.MapperFeature
import tools.jackson.databind.json.JsonMapper

/**
 * The client converters of the REST clients of Yontrack.
 *
 * Their JSON mapper keeps the Jackson 2 defaults, as the default `RestTemplate` of Spring Framework 6
 * configured them, so that what the clients send and accept does not change with Jackson 3: unknown
 * properties are ignored, as the payloads of third-party APIs grow fields over time, and a JSON view
 * does not include the unannotated properties. The Jackson modules found on the classpath (Kotlin)
 * are registered by the converter itself.
 */
fun clientMessageConverters(): List<HttpMessageConverter<*>> =
    HttpMessageConverters.forClient()
        .registerDefaults()
        .withJsonConverter(clientJsonConverter())
        .build()
        .toList()

/**
 * A `RestClient.Builder` with the [clientMessageConverters]. Every REST client of Yontrack is built
 * from it rather than from `RestClient.builder()`, whose JSON mapper has the Jackson 3 defaults.
 *
 * It behaves as the `RestTemplateBuilder` of Spring Boot it replaces (#2269):
 *
 * * the request factory is the one Spring Boot detects on the classpath, built with [settings] — so
 *   the proxy and TLS behaviour of the clients is unchanged. Timeouts go into [settings], since a
 *   `RestClient.Builder` has none of its own;
 * * with a [baseUrl], a relative path is appended to it and the URI variables are encoded strictly
 *   (`/` as `%2F`, `+` as `%2B`), as with `RestTemplateBuilder.baseUri`. Pass the base URL here rather
 *   than calling `baseUrl` on the builder: the builder ignores it once a URI builder factory is set;
 * * without a base URL, the variables are encoded per URI component (a `+` is kept), as `RestTemplate` did.
 *
 * @param baseUrl Root of the relative paths, if any
 * @param settings Timeouts, redirects and SSL bundle of the HTTP client
 * @param requestFactoryBuilder Builder of the HTTP client, detected from the classpath by default
 */
fun restClientBuilder(
    baseUrl: String? = null,
    settings: HttpClientSettings = HttpClientSettings.defaults(),
    requestFactoryBuilder: ClientHttpRequestFactoryBuilder<*> = ClientHttpRequestFactoryBuilder.detect(),
): RestClient.Builder =
    RestClient.builder()
        .requestFactory(requestFactoryBuilder.build(settings))
        .messageConverters(clientMessageConverters())
        .also { builder ->
            if (baseUrl != null) {
                builder.baseUrl(baseUrl)
            } else {
                builder.uriBuilderFactory(
                    DefaultUriBuilderFactory().apply {
                        encodingMode = DefaultUriBuilderFactory.EncodingMode.URI_COMPONENT
                    }
                )
            }
        }

private fun clientJsonConverter() = JacksonJsonHttpMessageConverter(
    JsonMapper.builderWithJackson2Defaults()
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        .disable(MapperFeature.DEFAULT_VIEW_INCLUSION)
)
