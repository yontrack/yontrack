package net.nemerosa.ontrack.extension.support.client

import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import org.springframework.web.client.body

/**
 * How a relative path is resolved against the base URL given to the builder — the same way as the
 * `RestTemplateBuilder.baseUri` it replaces (#2269) — and how URI variables are encoded without one.
 */
class RestClientBuilderUriTest {

    private fun expect(root: String, expected: String, call: RestClient.() -> Unit) {
        val builder = restClientBuilder(baseUrl = root)
        val server = MockRestServiceServer.bindTo(builder).build()
        server.expect(requestTo(expected))
            .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON))
        builder.build().call()
        server.verify()
    }

    private fun RestClient.getString(uri: String, vararg variables: Any) {
        get().uri(uri, *variables).retrieve().body<String>()
    }

    @Test
    fun `path appended to a root without path`() {
        expect("https://api.example.com", "https://api.example.com/repos/x") {
            getString("/repos/x")
        }
    }

    @Test
    fun `path appended to a root with a path`() {
        expect("https://example.com/api/v2", "https://example.com/api/v2/workspaces/x") {
            getString("/workspaces/x")
        }
    }

    @Test
    fun `query string kept`() {
        expect("https://example.com/api", "https://example.com/api/search?q=abc&page=2") {
            getString("/search?q=abc&page=2")
        }
    }

    @Test
    fun `path variables expanded`() {
        expect("https://example.com/api", "https://example.com/api/repos/owner/repo") {
            getString("/repos/{owner}/{repo}", "owner", "repo")
        }
    }

    @Test
    fun `path variable with a slash encoded`() {
        expect("https://example.com/api", "https://example.com/api/refs/heads%2Ffeature%2Fx") {
            getString("/refs/{ref}", "heads/feature/x")
        }
    }

    /**
     * With a base URL, variable values are encoded strictly: a `+` is sent as `%2B`
     * and not read as a space by the server, as `RestTemplateBuilder.baseUri` did.
     */
    @Test
    fun `query variable with a space and reserved characters encoded`() {
        expect("https://example.com/api", "https://example.com/api/search?q=a%20b%3Ac%2Bd") {
            getString("/search?q={q}", "a b:c+d")
        }
    }

    @Test
    fun `absolute URL not resolved against the root`() {
        expect("https://example.com/api", "https://other.example.com/x") {
            getString("https://other.example.com/x")
        }
    }

    /**
     * Without a base URL, the variables are encoded per URI component, as `RestTemplate` did: a `/` in a
     * path variable is encoded, but a `:` or a `+` in a query variable is kept.
     */
    @Test
    fun `without a base URL, variables are encoded as by RestTemplate`() {
        val builder = restClientBuilder()
        val server = MockRestServiceServer.bindTo(builder).build()
        server.expect(requestTo("https://example.com/api/refs/heads%2Ffeature%2Fx?q=a%20b:c+d"))
            .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON))
        builder.build().getString("https://example.com/api/refs/{ref}?q={q}", "heads/feature/x", "a b:c+d")
        server.verify()
    }

}
