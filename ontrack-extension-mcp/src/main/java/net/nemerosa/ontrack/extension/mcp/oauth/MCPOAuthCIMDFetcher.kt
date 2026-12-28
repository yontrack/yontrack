package net.nemerosa.ontrack.extension.mcp.oauth

import net.nemerosa.ontrack.extension.mcp.MCPConfigProperties
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.URISyntaxException
import java.net.UnknownHostException
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.ByteBuffer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ExecutionException
import java.util.concurrent.Flow
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * A client metadata document (CIMD) as fetched.
 *
 * @property body Content of the document
 * @property cacheControl Its `Cache-Control` header, if any
 */
data class MCPOAuthCIMDDocument(
    val body: String,
    val cacheControl: String?,
)

/**
 * Fetches the metadata document of a client whose client ID is its URL (CIMD).
 */
interface MCPOAuthCIMDFetcher {

    /**
     * Fetches the document at [url]
     *
     * @throws MCPOAuthException `invalid_client` when the document cannot be fetched
     */
    fun fetch(url: String): MCPOAuthCIMDDocument
}

/**
 * Fetches the documents over HTTP, following no redirect - a document must be served at its own
 * URL:
 *
 * - the whole fetch, from the connection to the end of the content, within the configured timeout
 *   (`ontrack.config.extension.mcp.oauth.cimd.timeout`);
 * - at most [MAX_SIZE] bytes;
 * - never from a host resolving to a non-public address ([MCPOAuthCIMDAddresses]), unless
 *   `ontrack.config.extension.mcp.oauth.cimd.allow-private-addresses` - for the tests - says so.
 *
 * Whatever the cause, the client only learns that the document cannot be fetched; the cause is
 * logged.
 */
@Component
class HttpMCPOAuthCIMDFetcher(
    private val mcpConfigProperties: MCPConfigProperties,
) : MCPOAuthCIMDFetcher {

    private val logger = LoggerFactory.getLogger(HttpMCPOAuthCIMDFetcher::class.java)

    private val client: HttpClient by lazy {
        HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(mcpConfigProperties.oauth.cimd.timeout)
            .build()
    }

    override fun fetch(url: String): MCPOAuthCIMDDocument {
        val config = mcpConfigProperties.oauth.cimd
        val uri = try {
            URI(url)
        } catch (_: URISyntaxException) {
            throw unavailable(url, "invalid URL")
        }
        val host = uri.host?.takeIf { it.isNotBlank() } ?: throw unavailable(url, "no host")
        if (!config.allowPrivateAddresses) {
            val addresses = try {
                InetAddress.getAllByName(host)
            } catch (_: UnknownHostException) {
                throw unavailable(url, "unknown host")
            }
            addresses.firstOrNull { MCPOAuthCIMDAddresses.isForbidden(it) }?.let {
                throw unavailable(url, "the host resolves to the non-public address ${it.hostAddress}")
            }
        }
        val request = HttpRequest.newBuilder(uri)
            .timeout(config.timeout)
            .header("Accept", "application/json")
            .GET()
            .build()
        val future = client.sendAsync(request) { info ->
            if (info.statusCode() == 200) {
                LimitedBodySubscriber(MAX_SIZE)
            } else {
                HttpResponse.BodySubscribers.replacing(null)
            }
        }
        val response = try {
            // The deadline covers the headers and the content
            future.get(config.timeout.toMillis(), TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            future.cancel(true)
            throw unavailable(url, "no complete answer within ${config.timeout}")
        } catch (any: ExecutionException) {
            val cause = any.cause ?: any
            throw unavailable(url, cause.message ?: cause::class.java.simpleName)
        } catch (_: InterruptedException) {
            future.cancel(true)
            Thread.currentThread().interrupt()
            throw unavailable(url, "interrupted")
        }
        if (response.statusCode() != 200) {
            throw unavailable(url, "HTTP ${response.statusCode()}")
        }
        val bytes = response.body() ?: throw unavailable(url, "no content")
        return MCPOAuthCIMDDocument(
            body = bytes.toString(Charsets.UTF_8),
            cacheControl = response.headers().firstValue("Cache-Control").orElse(null),
        )
    }

    /**
     * The cause is logged, never given to the client nor shown to the user
     */
    private fun unavailable(url: String, reason: String): MCPOAuthException {
        logger.info("The client metadata document at {} cannot be fetched: {}", url, reason)
        return MCPOAuthException(MCPOAuthErrors.INVALID_CLIENT, UNAVAILABLE)
    }

    /**
     * Collects the content, failing as soon as it is larger than [max] bytes
     */
    private class LimitedBodySubscriber(private val max: Int) : HttpResponse.BodySubscriber<ByteArray?> {

        private val result = CompletableFuture<ByteArray?>()
        private val buffer = ByteArrayOutputStream()
        private var subscription: Flow.Subscription? = null

        override fun getBody(): CompletionStage<ByteArray?> = result

        override fun onSubscribe(subscription: Flow.Subscription) {
            this.subscription = subscription
            subscription.request(Long.MAX_VALUE)
        }

        override fun onNext(item: List<ByteBuffer>) {
            if (result.isDone) return
            for (chunk in item) {
                if (buffer.size() + chunk.remaining() > max) {
                    subscription?.cancel()
                    result.completeExceptionally(IOException("larger than $max bytes"))
                    return
                }
                val bytes = ByteArray(chunk.remaining())
                chunk.get(bytes)
                buffer.write(bytes)
            }
        }

        override fun onError(throwable: Throwable) {
            result.completeExceptionally(throwable)
        }

        override fun onComplete() {
            result.complete(buffer.toByteArray())
        }
    }

    companion object {
        /** Largest document accepted, in bytes */
        const val MAX_SIZE = 64 * 1024

        /** What the client and the user are told when the document cannot be fetched */
        const val UNAVAILABLE = "The client metadata document cannot be fetched."
    }
}

/**
 * The addresses a metadata document is never fetched from: Yontrack's own network.
 */
object MCPOAuthCIMDAddresses {

    /**
     * Whether [address] is loopback, link-local (`169.254.0.0/16` - the cloud metadata services -
     * and `fe80::/10`), private (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`, `fc00::/7`,
     * `fec0::/10`), shared (`100.64.0.0/10`), unspecified (`0.0.0.0/8`, `::`) or multicast
     */
    fun isForbidden(address: InetAddress): Boolean {
        if (address.isLoopbackAddress ||
            address.isLinkLocalAddress ||
            address.isSiteLocalAddress ||
            address.isAnyLocalAddress ||
            address.isMulticastAddress
        ) {
            return true
        }
        val bytes = address.address
        return when (address) {
            is Inet4Address -> {
                val first = bytes[0].toInt() and 0xff
                val second = bytes[1].toInt() and 0xff
                first == 0 || (first == 100 && second in 64..127)
            }

            is Inet6Address -> {
                val first = bytes[0].toInt() and 0xff
                // Unique local addresses, fc00::/7
                (first and 0xfe) == 0xfc ||
                        // IPv4-mapped or IPv4-compatible: the IPv4 address decides
                        (bytes.take(10).all { it == 0.toByte() } &&
                                ((bytes[10] == 0xff.toByte() && bytes[11] == 0xff.toByte()) ||
                                        (bytes[10] == 0.toByte() && bytes[11] == 0.toByte())) &&
                                isForbidden(InetAddress.getByAddress(bytes.copyOfRange(12, 16))))
            }

            else -> true
        }
    }
}
