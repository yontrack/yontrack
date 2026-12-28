package net.nemerosa.ontrack.extension.mcp.oauth

import org.springframework.context.annotation.Primary
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The metadata documents of the integration tests of this module, served from memory instead of
 * over HTTP (the fetch itself is `MCPOAuthCIMDFetcherTest`), recording whether each fetch ran
 * within a transaction - or with a connection bound to the thread.
 */
@Component
@Primary
class TestMCPOAuthCIMDFetcher : MCPOAuthCIMDFetcher {

    private val documents = ConcurrentHashMap<String, String>()

    /**
     * For each fetch, its URL and whether a transaction synchronization was active
     */
    val fetches = CopyOnWriteArrayList<Pair<String, Boolean>>()

    fun serve(url: String, body: String) {
        documents[url] = body
    }

    override fun fetch(url: String): MCPOAuthCIMDDocument {
        fetches += url to TransactionSynchronizationManager.isSynchronizationActive()
        val body = documents[url]
            ?: throw MCPOAuthException(MCPOAuthErrors.INVALID_CLIENT, HttpMCPOAuthCIMDFetcher.UNAVAILABLE)
        // Never cached: fetched at every request
        return MCPOAuthCIMDDocument(body = body, cacheControl = "no-store")
    }
}
