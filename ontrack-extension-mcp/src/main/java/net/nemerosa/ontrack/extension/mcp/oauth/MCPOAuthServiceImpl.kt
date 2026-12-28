package net.nemerosa.ontrack.extension.mcp.oauth

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.license.AILicense
import net.nemerosa.ontrack.extension.mcp.MCPConfigProperties
import net.nemerosa.ontrack.extension.mcp.MCPServerConfiguration
import net.nemerosa.ontrack.extension.mcp.security.McpUse
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.exceptions.NotFoundException
import net.nemerosa.ontrack.model.security.AccountKind
import net.nemerosa.ontrack.model.security.AccountManagement
import net.nemerosa.ontrack.model.security.AccountService
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.support.OntrackConfigProperties
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.JsonNode
import java.net.URI
import java.time.LocalDateTime
import java.util.*

/**
 * Every state in the database (ADR 0021). The single uses - of a code, of a refresh token - are
 * conditional deletions and updates, so that two replicas never both accept one. An OAuth error does
 * not roll back: a code stays consumed after a wrong verifier, a grant stays revoked after a replay.
 *
 * The validation of an authorization request may fetch a metadata document (CIMD) over HTTP: it
 * runs outside any transaction, so that no connection of the pool is held during the fetch, and
 * the approval writes its grant and code in a transaction of its own afterwards. The other entry
 * points are transactional.
 *
 * A client whose kind is disabled (`cimd.enabled`, `dcr.enabled`) is cut off at once: no
 * authorization, no code exchange, no refresh, and its access tokens no longer authenticate.
 */
@Service
class MCPOAuthServiceImpl(
    private val repository: MCPOAuthRepository,
    private val cimdFetcher: MCPOAuthCIMDFetcher,
    private val securityService: SecurityService,
    private val accountService: AccountService,
    private val aiLicense: AILicense,
    private val mcpConfigProperties: MCPConfigProperties,
    private val ontrackConfigProperties: OntrackConfigProperties,
    transactionManager: PlatformTransactionManager,
) : MCPOAuthService {

    private val transaction = TransactionTemplate(transactionManager)

    private val logger = LoggerFactory.getLogger(MCPOAuthServiceImpl::class.java)

    private val config get() = mcpConfigProperties.oauth

    override val available: Boolean
        get() = mcpConfigProperties.enabled && aiLicense.aiEnabled

    override fun isClientKindEnabled(kind: MCPOAuthClientKind): Boolean =
        when (kind) {
            MCPOAuthClientKind.CIMD -> config.cimd.enabled
            MCPOAuthClientKind.DCR -> config.dcr.enabled
        }

    // Registration

    @Transactional(noRollbackFor = [MCPOAuthException::class])
    override fun register(metadata: JsonNode): MCPOAuthClient {
        val parsed = MCPOAuthClientMetadata.parse(metadata, config.allowedRedirectHosts)
        val client = MCPOAuthClient(
            clientId = MCPOAuthTokens.randomId(),
            kind = MCPOAuthClientKind.DCR,
            clientName = parsed.clientName,
            clientUri = parsed.clientUri,
            logoUri = parsed.logoUri,
            redirectUris = parsed.redirectUris,
            created = Time.now(),
        )
        repository.createClient(client)
        return client
    }

    // Client resolution

    /**
     * The client of a client ID: a registration, or a metadata document, fetched when not cached or
     * expired
     *
     * @throws MCPOAuthException `invalid_client`
     */
    private fun resolveClient(clientId: String): MCPOAuthClient {
        val now = Time.now()
        if (MCPOAuthClientMetadata.isDocumentUrl(clientId, config.cimd.allowHttp)) {
            if (!config.cimd.enabled) {
                throw MCPOAuthException(MCPOAuthErrors.INVALID_CLIENT, "Client ID metadata documents are not accepted.")
            }
            val cached = repository.findClient(clientId)?.takeIf { it.kind == MCPOAuthClientKind.CIMD }
            if (cached != null && cached.expires != null && cached.expires > now) {
                return cached
            }
            return fetchDocument(clientId, cached, now)
        } else {
            val client = repository.findClient(clientId)?.takeIf { it.kind == MCPOAuthClientKind.DCR }
                ?: throw MCPOAuthException(MCPOAuthErrors.INVALID_CLIENT, "Unknown client: $clientId")
            if (!config.dcr.enabled) {
                throw MCPOAuthException(MCPOAuthErrors.INVALID_CLIENT, "Registered clients are not accepted.")
            }
            return client
        }
    }

    private fun fetchDocument(url: String, cached: MCPOAuthClient?, now: LocalDateTime): MCPOAuthClient {
        val document = cimdFetcher.fetch(url)
        val json = try {
            document.body.parseAsJson()
        } catch (_: Exception) {
            throw MCPOAuthException(MCPOAuthErrors.INVALID_CLIENT, "The client metadata document is not valid JSON: $url")
        }
        val metadata = MCPOAuthClientMetadata.parseDocument(url, json, config.allowedRedirectHosts)
        val client = MCPOAuthClient(
            clientId = url,
            kind = MCPOAuthClientKind.CIMD,
            clientName = metadata.clientName,
            clientUri = metadata.clientUri,
            logoUri = metadata.logoUri,
            redirectUris = metadata.redirectUris,
            created = cached?.created ?: now,
            expires = now.plus(MCPOAuthClientMetadata.cacheDuration(document.cacheControl, config.cimd.maxCache)),
            firstAuthorized = cached?.firstAuthorized,
        )
        repository.saveDocument(client)
        return client
    }

    // Authorization

    override fun checkAuthorization(input: MCPOAuthAuthorizationRequestInput): MCPOAuthAuthorizationCheck =
        when (val validation = validate(input)) {
            is Validation.Invalid -> MCPOAuthAuthorizationCheck(error = validation.error)
            is Validation.Valid -> MCPOAuthAuthorizationCheck(request = validation.request)
        }

    override fun approveAuthorization(input: MCPOAuthAuthorizationRequestInput): MCPOAuthAuthorizationOutcome =
        when (val validation = validate(input)) {
            is Validation.Invalid -> outcomeOf(validation.error)
            is Validation.Valid -> transaction.execute { approve(input, validation) }!!
        }

    /**
     * The grant - created, or the live one, whichever approval came first - and its code
     */
    private fun approve(input: MCPOAuthAuthorizationRequestInput, validation: Validation.Valid): MCPOAuthAuthorizationOutcome {
        val request = validation.request
        val now = Time.now()
        val live = repository.findLiveGrant(validation.accountId, request.client.clientId, now)
        val grant = live ?: repository.createGrant(
            MCPOAuthGrant(
                id = UUID.randomUUID().toString(),
                accountId = validation.accountId,
                clientId = request.client.clientId,
                redirectUri = request.redirectUri,
                created = now,
                lastUsed = null,
                expires = now.plus(config.refreshTokenValidity),
                revoked = null,
            )
        )
        if (grant.redirectUri != request.redirectUri) {
            repository.updateGrantRedirectUri(grant.id, request.redirectUri)
        }
        val code = MCPOAuthTokens.generate(MCPOAuthTokens.CODE_PREFIX)
        repository.createCode(
            MCPOAuthCode(
                hash = MCPOAuthTokens.hash(code),
                grantId = grant.id,
                clientId = request.client.clientId,
                redirectUri = request.redirectUri,
                codeChallenge = input.codeChallenge!!,
                resource = input.resource?.takeIf { it.isNotBlank() }?.let(::normalizeResource),
                created = now,
                expires = now.plus(config.codeValidity),
            )
        )
        return MCPOAuthAuthorizationOutcome(
            redirectUri = MCPOAuthRedirectUris.withParameters(
                request.redirectUri,
                mapOf("code" to code, "state" to input.state),
            )
        )
    }

    override fun denyAuthorization(input: MCPOAuthAuthorizationRequestInput): MCPOAuthAuthorizationOutcome =
        when (val validation = validate(input)) {
            is Validation.Invalid -> outcomeOf(validation.error)
            is Validation.Valid -> MCPOAuthAuthorizationOutcome(
                redirectUri = MCPOAuthRedirectUris.withParameters(
                    validation.request.redirectUri,
                    mapOf(
                        "error" to MCPOAuthErrors.ACCESS_DENIED,
                        "error_description" to "The user denied the authorization",
                        "state" to input.state,
                    ),
                )
            )
        }

    /**
     * An error sent to the client through its redirect URI when it may be, kept on the page
     * otherwise
     */
    private fun outcomeOf(error: MCPOAuthAuthorizationError) =
        if (error.redirectUri != null) {
            MCPOAuthAuthorizationOutcome(redirectUri = error.redirectUri)
        } else {
            MCPOAuthAuthorizationOutcome(error = error)
        }

    private sealed interface Validation {
        data class Valid(val request: MCPOAuthAuthorizationRequest, val accountId: Int) : Validation
        data class Invalid(val error: MCPOAuthAuthorizationError) : Validation
    }

    /**
     * Validates an authorization request. The errors before the redirect URI is known to be the
     * client's are never sent to it.
     */
    private fun validate(input: MCPOAuthAuthorizationRequestInput): Validation {
        fun local(code: String, description: String) =
            Validation.Invalid(MCPOAuthAuthorizationError(code, description, redirectUri = null))
        // Served at all
        if (!available) {
            return local(MCPOAuthErrors.TEMPORARILY_UNAVAILABLE, "The MCP server is not available.")
        }
        // A person holding McpUse
        val account = securityService.currentUser?.account
            ?: return local(MCPOAuthErrors.ACCESS_DENIED, "You must be signed in to authorize a client.")
        if (account.kind != AccountKind.HUMAN) {
            return local(MCPOAuthErrors.ACCESS_DENIED, "Only a person may authorize a client to use the MCP server.")
        }
        if (!securityService.isGlobalFunctionGranted(McpUse::class.java)) {
            return local(MCPOAuthErrors.ACCESS_DENIED, "You are not allowed to use the MCP server.")
        }
        // Known client
        if (input.clientId.isBlank()) {
            return local(MCPOAuthErrors.INVALID_REQUEST, "The client_id parameter is missing.")
        }
        val client = try {
            resolveClient(input.clientId)
        } catch (any: MCPOAuthException) {
            return local(MCPOAuthErrors.INVALID_CLIENT, any.description)
        }
        // Its redirect URI
        if (input.redirectUri.isBlank() ||
            !MCPOAuthRedirectUris.matches(client.redirectUris, input.redirectUri) ||
            !MCPOAuthRedirectUris.isHostAllowed(input.redirectUri, config.allowedRedirectHosts)
        ) {
            return local(MCPOAuthErrors.INVALID_REQUEST, "The redirect URI is not one of the client: ${input.redirectUri}")
        }
        // From now on, the errors go back to the client
        fun redirected(code: String, description: String) =
            Validation.Invalid(
                MCPOAuthAuthorizationError(
                    code = code,
                    description = description,
                    redirectUri = MCPOAuthRedirectUris.withParameters(
                        input.redirectUri,
                        mapOf("error" to code, "error_description" to description, "state" to input.state),
                    ),
                )
            )
        if (input.responseType != "code") {
            return redirected(MCPOAuthErrors.UNSUPPORTED_RESPONSE_TYPE, "Only the code response type is supported.")
        }
        val challenge = input.codeChallenge?.takeIf { it.isNotBlank() }
            ?: return redirected(MCPOAuthErrors.INVALID_REQUEST, "PKCE is required: code_challenge is missing.")
        if (input.codeChallengeMethod != MCPOAuthTokens.S256) {
            return redirected(MCPOAuthErrors.INVALID_REQUEST, "Only the S256 code challenge method is supported.")
        }
        if (!MCPOAuthTokens.isS256Challenge(challenge)) {
            return redirected(MCPOAuthErrors.INVALID_REQUEST, "The code challenge is not a valid S256 challenge.")
        }
        val scope = scopeOf(input.scope)
            ?: return redirected(MCPOAuthErrors.INVALID_SCOPE, "The only scope is $MCP_OAUTH_SCOPE.")
        val resource = input.resource?.takeIf { it.isNotBlank() }
        if (resource != null && !isMcpResource(resource)) {
            return redirected(MCPOAuthErrors.INVALID_TARGET, "The only resource is the MCP server.")
        }
        val alreadyGranted = repository.findLiveGrant(account.id(), client.clientId, Time.now())
            ?.let { it.redirectUri == input.redirectUri }
            ?: false
        return Validation.Valid(
            request = MCPOAuthAuthorizationRequest(
                client = client,
                redirectUri = input.redirectUri,
                redirectHost = MCPOAuthRedirectUris.hostOf(input.redirectUri),
                scope = scope,
                resource = resource?.let(::normalizeResource) ?: defaultResource(ontrackConfigProperties.url),
                alreadyGranted = alreadyGranted,
            ),
            accountId = account.id(),
        )
    }

    // Tokens

    @Transactional(noRollbackFor = [MCPOAuthException::class])
    override fun token(parameters: Map<String, String>, baseUrl: String): MCPOAuthTokenResponse {
        if (!available) {
            throw MCPOAuthException(MCPOAuthErrors.INVALID_REQUEST, "The MCP server is not available.")
        }
        return when (val grantType = parameters["grant_type"]) {
            "authorization_code" -> exchangeCode(parameters, baseUrl)
            "refresh_token" -> refresh(parameters)
            null -> throw invalidRequest("grant_type is missing.")
            else -> throw MCPOAuthException(MCPOAuthErrors.UNSUPPORTED_GRANT_TYPE, "Unsupported grant type: $grantType")
        }
    }

    private fun exchangeCode(parameters: Map<String, String>, baseUrl: String): MCPOAuthTokenResponse {
        val code = required(parameters, "code")
        val redirectUri = required(parameters, "redirect_uri")
        val clientId = required(parameters, "client_id")
        val verifier = required(parameters, "code_verifier")
        val now = Time.now()
        val stored = repository.consumeCode(MCPOAuthTokens.hash(code))
            ?: throw invalidGrant("The authorization code is not valid.")
        if (stored.expires <= now) {
            throw invalidGrant("The authorization code has expired.")
        }
        if (stored.clientId != clientId) {
            throw invalidGrant("The authorization code was not issued to this client.")
        }
        if (stored.redirectUri != redirectUri) {
            throw invalidGrant("The redirect URI is not the one of the authorization request.")
        }
        if (!MCPOAuthTokens.verifyS256(verifier, stored.codeChallenge)) {
            throw invalidGrant("The code verifier does not match the code challenge.")
        }
        val requested = parameters["resource"]?.takeIf { it.isNotBlank() }?.let(::normalizeResource)
        if (requested != null && (!isMcpResource(requested) || (stored.resource != null && stored.resource != requested))) {
            throw MCPOAuthException(MCPOAuthErrors.INVALID_TARGET, "The resource is not the one of the authorization request.")
        }
        val resource = requested ?: stored.resource ?: defaultResource(baseUrl)
        val grant = repository.findGrant(stored.grantId)
            ?.takeIf { it.revoked == null && it.expires > now }
            ?: throw invalidGrant("The authorization has been revoked.")
        val client = repository.findClient(grant.clientId)
        if (client == null || !isClientKindEnabled(client.kind)) {
            throw invalidGrant(CLIENT_KIND_DISABLED)
        }
        repository.markClientAuthorized(grant.clientId, now)
        return issueTokens(grant, resource, now)
    }

    private fun refresh(parameters: Map<String, String>): MCPOAuthTokenResponse {
        val refreshToken = required(parameters, "refresh_token")
        val clientId = required(parameters, "client_id")
        val now = Time.now()
        val hash = MCPOAuthTokens.hash(refreshToken)
        val token = repository.findToken(hash)
            ?.takeIf { it.kind == MCPOAuthTokenKind.REFRESH }
            ?: throw invalidGrant("The refresh token is not valid.")
        if (token.grant.clientId != clientId) {
            throw invalidGrant("The refresh token was not issued to this client.")
        }
        if (token.grant.revoked != null) {
            throw invalidGrant("The authorization has been revoked.")
        }
        if (!isClientKindEnabled(token.clientKind)) {
            throw invalidGrant(CLIENT_KIND_DISABLED)
        }
        if (token.rotated != null) {
            // Replay of a rotated refresh token: the chain may be stolen, the grant is revoked
            logger.warn("Replay of a rotated refresh token, revoking the grant {}", token.grant.id)
            repository.revokeGrant(token.grant.id, now)
            throw invalidGrant("The refresh token has already been used: the authorization is revoked.")
        }
        if (token.expires <= now) {
            throw invalidGrant("The refresh token has expired.")
        }
        val requested = parameters["resource"]?.takeIf { it.isNotBlank() }?.let(::normalizeResource)
        if (requested != null && requested != token.resource) {
            throw MCPOAuthException(MCPOAuthErrors.INVALID_TARGET, "The resource is not the one of the refresh token.")
        }
        if (!repository.rotateRefreshToken(hash, now)) {
            // Rotated by a concurrent request in the meantime: a replay as well
            repository.revokeGrant(token.grant.id, now)
            throw invalidGrant("The refresh token has already been used: the authorization is revoked.")
        }
        return issueTokens(token.grant, token.resource, now)
    }

    private fun issueTokens(grant: MCPOAuthGrant, resource: String, now: LocalDateTime): MCPOAuthTokenResponse {
        val access = MCPOAuthTokens.generate(MCPOAuthTokens.ACCESS_TOKEN_PREFIX)
        val refresh = MCPOAuthTokens.generate(MCPOAuthTokens.REFRESH_TOKEN_PREFIX)
        val refreshExpires = now.plus(config.refreshTokenValidity)
        repository.createToken(
            hash = MCPOAuthTokens.hash(access),
            grantId = grant.id,
            kind = MCPOAuthTokenKind.ACCESS,
            resource = resource,
            created = now,
            expires = now.plus(config.accessTokenValidity),
        )
        repository.createToken(
            hash = MCPOAuthTokens.hash(refresh),
            grantId = grant.id,
            kind = MCPOAuthTokenKind.REFRESH,
            resource = resource,
            created = now,
            expires = refreshExpires,
        )
        repository.extendGrant(grant.id, refreshExpires)
        return MCPOAuthTokenResponse(
            accessToken = access,
            expiresIn = config.accessTokenValidity.seconds,
            refreshToken = refresh,
            scope = MCP_OAUTH_SCOPE,
        )
    }

    @Transactional(noRollbackFor = [MCPOAuthException::class])
    override fun revoke(token: String, clientId: String?) {
        val record = repository.findToken(MCPOAuthTokens.hash(token)) ?: return
        if (clientId != null && record.grant.clientId != clientId) return
        when (record.kind) {
            MCPOAuthTokenKind.ACCESS -> repository.deleteToken(record.hash)
            MCPOAuthTokenKind.REFRESH -> repository.revokeGrant(record.grant.id, Time.now())
        }
    }

    // Grants

    /**
     * ID of the account whose grants are concerned: the current user's, or another for an
     * administrator
     */
    private fun targetAccountId(accountId: Int?): Int {
        val current = securityService.currentUser?.account
            ?: throw org.springframework.security.access.AccessDeniedException("Authentication is required.")
        return if (accountId == null || accountId == current.id()) {
            current.id()
        } else {
            securityService.checkGlobalFunction(AccountManagement::class.java)
            accountId
        }
    }

    @Transactional(readOnly = true)
    override fun getGrants(accountId: Int?): List<MCPOAuthGrantRecord> {
        val id = targetAccountId(accountId)
        val account = securityService.asAdmin { accountService.getAccount(ID.of(id)) }
        return repository.findLiveGrants(id, Time.now()).map { (grant, client) ->
            MCPOAuthGrantRecord(grant = grant, client = client, account = account)
        }
    }

    @Transactional
    override fun revokeGrant(id: String): Int {
        val current = securityService.currentUser?.account
            ?: throw org.springframework.security.access.AccessDeniedException("Authentication is required.")
        val grant = repository.findGrant(id)
            ?.takeIf { it.revoked == null }
            ?.takeIf {
                it.accountId == current.id() || securityService.isGlobalFunctionGranted(AccountManagement::class.java)
            }
            ?: throw MCPOAuthGrantNotFoundException(id)
        return if (repository.revokeGrant(grant.id, Time.now())) 1 else 0
    }

    @Transactional
    override fun revokeGrants(accountId: Int?): Int =
        repository.revokeGrantsOfAccount(targetAccountId(accountId), Time.now())

    @Transactional
    override fun purge(): Int {
        val now = Time.now()
        return repository.deleteExpiredCodes(now) +
                repository.deleteExpiredTokens(now) +
                repository.deleteDeadGrants(now) +
                repository.deleteUnusedRegistrations(now.minus(config.dcr.unusedRetention)) +
                repository.deleteExpiredDocuments(now)
    }

    // Utilities

    private fun scopeOf(scope: String?): String? {
        val scopes = scope?.split(' ')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()
        return if (scopes.isEmpty() || scopes == setOf(MCP_OAUTH_SCOPE)) MCP_OAUTH_SCOPE else null
    }

    private fun required(parameters: Map<String, String>, name: String): String =
        parameters[name]?.takeIf { it.isNotBlank() } ?: throw invalidRequest("$name is missing.")

    private fun invalidRequest(description: String) = MCPOAuthException(MCPOAuthErrors.INVALID_REQUEST, description)

    private fun invalidGrant(description: String) = MCPOAuthException(MCPOAuthErrors.INVALID_GRANT, description)

    companion object {

        /** Refusal of a client whose kind is disabled */
        private const val CLIENT_KIND_DISABLED = "The client is not accepted any longer."

        /**
         * A resource, without its trailing slash
         */
        fun normalizeResource(resource: String): String = resource.trim().trimEnd('/')

        /**
         * The default resource of a base URL: its MCP server
         */
        fun defaultResource(baseUrl: String): String = baseUrl.trimEnd('/') + MCPServerConfiguration.MCP_PATH

        /**
         * Whether a resource is the URL of an MCP server: an absolute `http(s)` URL whose path is
         * the one of the MCP server. Its host is not checked: the base URL the consent page reaches
         * the backend on may differ from the public one; the tokens are bound to the path.
         */
        fun isMcpResource(resource: String): Boolean {
            val uri = try {
                URI(normalizeResource(resource))
            } catch (_: Exception) {
                return false
            }
            val scheme = uri.scheme?.lowercase()
            return (scheme == "https" || scheme == "http") &&
                    !uri.host.isNullOrBlank() &&
                    uri.rawFragment == null &&
                    uri.rawQuery == null &&
                    (uri.rawPath ?: "").endsWith(MCPServerConfiguration.MCP_PATH)
        }

        /**
         * Path of a resource URL
         */
        fun pathOf(resource: String): String? =
            try {
                URI(resource).rawPath
            } catch (_: Exception) {
                null
            }
    }
}

/**
 * A grant which does not exist, or which the current user may not see
 */
class MCPOAuthGrantNotFoundException(id: String) : NotFoundException("Authorized client not found: $id")
