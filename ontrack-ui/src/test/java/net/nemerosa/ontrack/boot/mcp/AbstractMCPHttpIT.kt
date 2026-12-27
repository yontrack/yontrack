package net.nemerosa.ontrack.boot.mcp

import net.nemerosa.ontrack.extension.ai.security.AIRoleContributor
import net.nemerosa.ontrack.it.AbstractDSLTestSupport
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.PermissionInput
import net.nemerosa.ontrack.model.security.PermissionTargetType
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.model.structure.TokenOptions
import net.nemerosa.ontrack.model.structure.TokensService
import net.nemerosa.ontrack.test.TestUtils.uid
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/**
 * The MCP server over HTTP, through the whole filter chain (#2303).
 *
 * Not transactional: the server answers on its own threads, and must find the accounts and tokens
 * of the test.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
abstract class AbstractMCPHttpIT : AbstractDSLTestSupport() {

    @LocalServerPort
    protected var port: Int = 0

    @Autowired
    protected lateinit var tokensService: TokensService

    private val http: HttpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

    /**
     * An account with a global role, and the `AI_ASSISTANT_USER` role when [mcp] is true
     */
    protected fun account(role: String = Roles.GLOBAL_READ_ONLY, mcp: Boolean = true): Account = asAdmin {
        doCreateAccountWithGlobalRole(role).also { account ->
            if (mcp) {
                accountService.saveGlobalPermission(
                    PermissionTargetType.ACCOUNT,
                    account.id(),
                    PermissionInput(AIRoleContributor.AI_ASSISTANT_USER),
                )
            }
        }
    }

    /**
     * A token of the [account]
     */
    protected fun token(account: Account, readOnly: Boolean = false): String = asAdmin {
        tokensService.generateToken(account.id(), TokenOptions(name = uid("mcp-"), readOnly = readOnly)).value
    }

    /**
     * An MCP client with a token of an account allowed to use the server
     */
    protected fun client(account: Account = account()): MCPHttpClient = MCPHttpClient.token(port, token(account))

    protected fun get(path: String): HttpResponse<String> =
        http.send(
            HttpRequest.newBuilder(URI("http://localhost:$port$path")).GET().build(),
            HttpResponse.BodyHandlers.ofString(),
        )

    protected val baseUrl: String get() = "http://localhost:$port"
}
