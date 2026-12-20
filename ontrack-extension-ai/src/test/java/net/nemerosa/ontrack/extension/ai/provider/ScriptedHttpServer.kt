package net.nemerosa.ontrack.extension.ai.provider

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors

/**
 * Local HTTP server answering scripted responses, standing for a model provider in the tests: no
 * real model is ever called. Every request is recorded.
 */
class ScriptedHttpServer : AutoCloseable {

    data class RecordedRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: String,
    )

    data class ScriptedResponse(
        val status: Int,
        val body: String,
        val headers: Map<String, String>,
        val delay: Duration?,
    )

    private val executor = Executors.newCachedThreadPool()
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val responses = ConcurrentLinkedQueue<ScriptedResponse>()
    private val recorded = ConcurrentLinkedQueue<RecordedRequest>()

    init {
        server.executor = executor
        server.createContext("/") { exchange ->
            recorded += RecordedRequest(
                method = exchange.requestMethod,
                path = exchange.requestURI.path,
                headers = exchange.requestHeaders.mapKeys { it.key.lowercase() }
                    .mapValues { it.value.joinToString(",") },
                body = exchange.requestBody.readAllBytes().decodeToString(),
            )
            val response = responses.poll()
                ?: ScriptedResponse(500, """{"error":"no scripted response"}""", emptyMap(), null)
            try {
                response.delay?.let { Thread.sleep(it.toMillis()) }
                val bytes = response.body.encodeToByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                response.headers.forEach { (name, value) -> exchange.responseHeaders.add(name, value) }
                exchange.sendResponseHeaders(response.status, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            } catch (_: Exception) {
                // The client gave up (timeout)
            } finally {
                exchange.close()
            }
        }
        server.start()
    }

    /** Base URL of the server, with no trailing slash */
    val baseUrl: String get() = "http://127.0.0.1:${server.address.port}"

    /** Requests received so far, oldest first */
    val requests: List<RecordedRequest> get() = recorded.toList()

    /**
     * Queues a response.
     */
    fun respond(
        body: String,
        status: Int = 200,
        headers: Map<String, String> = emptyMap(),
        delay: Duration? = null,
    ) {
        responses += ScriptedResponse(status, body, headers, delay)
    }

    override fun close() {
        server.stop(0)
        executor.shutdownNow()
    }
}
