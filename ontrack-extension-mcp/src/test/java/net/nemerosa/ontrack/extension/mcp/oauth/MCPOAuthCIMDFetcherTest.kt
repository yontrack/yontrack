package net.nemerosa.ontrack.extension.mcp.oauth

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import net.nemerosa.ontrack.extension.mcp.MCPConfigProperties
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.net.InetAddress
import java.net.InetSocketAddress
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The fetch of a metadata document (#2314): no private address, an overall deadline, a size cap,
 * no redirect, and nothing of the cause told to the client.
 */
class MCPOAuthCIMDFetcherTest {

    private fun fetcher(allowPrivateAddresses: Boolean = true, timeout: Duration = Duration.ofSeconds(2)) =
        HttpMCPOAuthCIMDFetcher(
            MCPConfigProperties().apply {
                oauth.cimd.allowHttp = true
                oauth.cimd.allowPrivateAddresses = allowPrivateAddresses
                oauth.cimd.timeout = timeout
            }
        )

    private fun <T> serving(handler: (HttpExchange) -> Unit, code: (url: String) -> T): T {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/metadata.json") { exchange ->
            try {
                handler(exchange)
            } catch (_: Exception) {
                // Connection closed by the client
            } finally {
                exchange.close()
            }
        }
        server.executor = java.util.concurrent.Executors.newCachedThreadPool()
        server.start()
        try {
            return code("http://127.0.0.1:${server.address.port}/metadata.json")
        } finally {
            server.stop(0)
        }
    }

    private fun ok(body: String): (HttpExchange) -> Unit = { exchange ->
        val bytes = body.toByteArray()
        exchange.responseHeaders.add("Cache-Control", "max-age=60")
        exchange.sendResponseHeaders(200, bytes.size.toLong())
        exchange.responseBody.write(bytes)
    }

    private fun assertUnavailable(fetch: () -> Unit) {
        val error = assertThrows<MCPOAuthException> { fetch() }
        assertEquals(MCPOAuthErrors.INVALID_CLIENT, error.error)
        assertEquals("The client metadata document cannot be fetched.", error.description)
    }

    @Test
    fun `A document is fetched`() {
        val document = serving(ok("""{"a":1}""")) { url -> fetcher().fetch(url) }
        assertEquals("""{"a":1}""", document.body)
        assertEquals("max-age=60", document.cacheControl)
    }

    @Test
    fun `A loopback address is refused unless allowed`() {
        serving(ok("{}")) { url ->
            assertUnavailable { fetcher(allowPrivateAddresses = false).fetch(url) }
        }
        assertUnavailable { fetcher(allowPrivateAddresses = false).fetch("http://169.254.169.254/latest/meta-data") }
        assertUnavailable { fetcher(allowPrivateAddresses = false).fetch("http://[::1]:8080/metadata.json") }
    }

    @Test
    fun `An HTTP error says nothing of its status`() {
        serving({ it.sendResponseHeaders(500, -1) }) { url ->
            assertUnavailable { fetcher().fetch(url) }
        }
    }

    @Test
    fun `A redirect is not followed`() {
        serving({
            it.responseHeaders.add("Location", "http://127.0.0.1:1/other.json")
            it.sendResponseHeaders(302, -1)
        }) { url ->
            assertUnavailable { fetcher().fetch(url) }
        }
    }

    @Test
    fun `A document too large is refused`() {
        serving(ok("x".repeat(HttpMCPOAuthCIMDFetcher.MAX_SIZE + 1))) { url ->
            assertUnavailable { fetcher().fetch(url) }
        }
    }

    @Test
    fun `A document too large is refused, without a content length`() {
        serving({ exchange ->
            exchange.sendResponseHeaders(200, 0)
            val chunk = ByteArray(8 * 1024) { 'x'.code.toByte() }
            repeat(20) { exchange.responseBody.write(chunk) }
        }) { url ->
            assertUnavailable { fetcher().fetch(url) }
        }
    }

    @Test
    fun `The deadline covers the content`() {
        serving({ exchange ->
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.write("{".toByteArray())
            exchange.responseBody.flush()
            // Trickles the rest, too late
            Thread.sleep(5_000)
        }) { url ->
            val start = System.currentTimeMillis()
            assertUnavailable { fetcher(timeout = Duration.ofMillis(500)).fetch(url) }
            assertTrue(System.currentTimeMillis() - start < 4_000, "Fetch stopped at the deadline")
        }
    }

    @Test
    fun `Non-public addresses`() {
        listOf(
            "127.0.0.1", "10.1.2.3", "172.16.0.1", "172.31.255.255", "192.168.1.1", "169.254.169.254",
            "0.0.0.0", "0.1.2.3", "100.64.0.1", "224.0.0.1", "::1", "::", "fe80::1", "fc00::1", "fd12::1",
            "ff02::1", "::ffff:127.0.0.1", "::ffff:10.0.0.1",
        ).forEach { address ->
            assertTrue(MCPOAuthCIMDAddresses.isForbidden(InetAddress.getByName(address)), address)
        }
        listOf("8.8.8.8", "172.32.0.1", "100.128.0.1", "2001:4860:4860::8888", "::ffff:8.8.8.8").forEach { address ->
            assertFalse(MCPOAuthCIMDAddresses.isForbidden(InetAddress.getByName(address)), address)
        }
    }
}
