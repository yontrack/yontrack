package net.nemerosa.ontrack.kdsl.connector.support

import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder
import org.springframework.boot.http.client.HttpClientSettings
import org.springframework.http.converter.HttpMessageConverters
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.web.client.RestClient
import org.springframework.web.util.DefaultUriBuilderFactory
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.MapperFeature
import tools.jackson.databind.json.JsonMapper

/**
 * A `RestClient.Builder` whose JSON mapper keeps the Jackson 2 defaults, as the default
 * `RestTemplate` of Spring Framework 6 configured them. Same as `restClientBuilder` in
 * `ontrack-extension-support`, which the KDSL does not depend on — see there for how it keeps the
 * behaviour of the `RestTemplateBuilder` it replaces (#2269): the request factory Spring Boot
 * detects, and the same encoding of the URI variables, with or without a [baseUrl].
 *
 * @param baseUrl Root of the relative paths, if any. Pass it here rather than calling `baseUrl` on
 * the builder: the builder ignores it once a URI builder factory is set.
 * @param settings Timeouts, redirects and SSL bundle of the HTTP client
 */
fun restClientBuilder(
    baseUrl: String? = null,
    settings: HttpClientSettings = HttpClientSettings.defaults(),
): RestClient.Builder =
    RestClient.builder()
        .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(settings))
        .messageConverters(
            HttpMessageConverters.forClient()
                .registerDefaults()
                .withJsonConverter(
                    JacksonJsonHttpMessageConverter(
                        JsonMapper.builderWithJackson2Defaults()
                            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                            .disable(MapperFeature.DEFAULT_VIEW_INCLUSION)
                    )
                )
                .build()
                .toList()
        )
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
