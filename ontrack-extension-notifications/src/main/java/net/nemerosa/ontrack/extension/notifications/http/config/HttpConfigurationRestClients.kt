package net.nemerosa.ontrack.extension.notifications.http.config

import net.nemerosa.ontrack.extension.support.client.restClientBuilder
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder
import org.springframework.boot.http.client.HttpClientSettings
import org.springframework.boot.http.client.HttpRedirects
import org.springframework.http.client.ClientHttpRequestInterceptor
import org.springframework.web.client.RestClient
import java.time.Duration

/**
 * Creates a `RestClient` for the calls made under an HTTP configuration:
 *
 * - its authentication headers are set on every request;
 * - redirects are **not** followed, since they could carry the credentials to another host: a 3xx is
 *   returned as it is;
 * - no status is turned into an exception: the callers go through `exchange`, which reads the response
 *   as it is, and decide what an answer means;
 * - it goes through the JDK's `HttpURLConnection`, which honours the JVM proxy settings;
 * - it is built from [restClientBuilder] (ADR 0016).
 */
fun createHttpConfigurationRestClient(
    configuration: HttpConfiguration,
    connectTimeout: Duration = DEFAULT_CONNECT_TIMEOUT,
    readTimeout: Duration = DEFAULT_READ_TIMEOUT,
): RestClient {
    val headers = configuration.authentication.headers()
    return restClientBuilder(
        settings = HttpClientSettings.defaults()
            .withRedirects(HttpRedirects.DONT_FOLLOW)
            .withTimeouts(connectTimeout, readTimeout),
        requestFactoryBuilder = ClientHttpRequestFactoryBuilder.simple(),
    )
        .requestInterceptor(ClientHttpRequestInterceptor { request, body, execution ->
            headers.forEach { (name, value) ->
                request.headers.set(name, value)
            }
            execution.execute(request, body)
        })
        .build()
}

private val DEFAULT_CONNECT_TIMEOUT: Duration = Duration.ofSeconds(10)
private val DEFAULT_READ_TIMEOUT: Duration = Duration.ofSeconds(30)
