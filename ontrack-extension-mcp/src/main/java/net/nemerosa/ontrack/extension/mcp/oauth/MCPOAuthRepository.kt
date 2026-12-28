package net.nemerosa.ontrack.extension.mcp.oauth

import net.nemerosa.ontrack.repository.support.AbstractJdbcRepository
import net.nemerosa.ontrack.repository.support.readLocalDateTime
import net.nemerosa.ontrack.repository.support.readLocalDateTimeNotNull
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.LocalDateTime
import javax.sql.DataSource

/**
 * Storage of the authorization server of the MCP clients (#2314): clients, grants, codes and tokens
 * (`MCP_OAUTH_*`). Every state is in the database (ADR 0021): any replica answers any request.
 *
 * Secrets are given and looked up by their hashes only. No security check here: [MCPOAuthService]
 * is the only entry point.
 */
@Repository
class MCPOAuthRepository(
    dataSource: DataSource,
) : AbstractJdbcRepository(dataSource) {

    private val jdbc get() = namedParameterJdbcTemplate!!

    // Clients

    fun findClient(clientId: String): MCPOAuthClient? =
        jdbc.query(
            "SELECT * FROM MCP_OAUTH_CLIENTS WHERE CLIENT_ID = :clientId",
            mapOf("clientId" to clientId),
        ) { rs, _ -> toClient(rs) }.firstOrNull()

    fun createClient(client: MCPOAuthClient) {
        jdbc.update(
            """
                INSERT INTO MCP_OAUTH_CLIENTS (CLIENT_ID, KIND, NAME, CLIENT_URI, LOGO_URI, REDIRECT_URIS, CREATED, EXPIRES, FIRST_AUTHORIZED)
                VALUES (:clientId, :kind, :name, :clientUri, :logoUri, CAST(:redirectUris AS JSONB), :created, :expires, :firstAuthorized)
            """.trimIndent(),
            clientParams(client),
        )
    }

    /**
     * Stores a fetched metadata document - another replica may have stored it at the same time
     */
    fun saveDocument(client: MCPOAuthClient) {
        jdbc.update(
            """
                INSERT INTO MCP_OAUTH_CLIENTS (CLIENT_ID, KIND, NAME, CLIENT_URI, LOGO_URI, REDIRECT_URIS, CREATED, EXPIRES, FIRST_AUTHORIZED)
                VALUES (:clientId, :kind, :name, :clientUri, :logoUri, CAST(:redirectUris AS JSONB), :created, :expires, :firstAuthorized)
                ON CONFLICT (CLIENT_ID) DO UPDATE SET
                    NAME = EXCLUDED.NAME,
                    CLIENT_URI = EXCLUDED.CLIENT_URI,
                    LOGO_URI = EXCLUDED.LOGO_URI,
                    REDIRECT_URIS = EXCLUDED.REDIRECT_URIS,
                    EXPIRES = EXCLUDED.EXPIRES
                WHERE MCP_OAUTH_CLIENTS.KIND = 'CIMD'
            """.trimIndent(),
            clientParams(client),
        )
    }

    /**
     * Records the first completed authorization of a client, once
     */
    fun markClientAuthorized(clientId: String, time: LocalDateTime) {
        jdbc.update(
            "UPDATE MCP_OAUTH_CLIENTS SET FIRST_AUTHORIZED = :time WHERE CLIENT_ID = :clientId AND FIRST_AUTHORIZED IS NULL",
            mapOf("clientId" to clientId, "time" to dateTimeForDB(time)),
        )
    }

    /**
     * Deletes the registrations which are of no use any longer: those created before [before] which
     * never completed an authorization, and those first authorized before [before] which have no
     * grant left, live or not - the purge deletes the dead grants first.
     */
    fun deleteUnusedRegistrations(before: LocalDateTime): Int =
        jdbc.update(
            """
                DELETE FROM MCP_OAUTH_CLIENTS C
                WHERE C.KIND = 'DCR'
                AND (
                    (C.FIRST_AUTHORIZED IS NULL AND C.CREATED < :before)
                    OR (
                        C.FIRST_AUTHORIZED IS NOT NULL AND C.FIRST_AUTHORIZED < :before
                        AND NOT EXISTS (SELECT 1 FROM MCP_OAUTH_GRANTS G WHERE G.CLIENT_ID = C.CLIENT_ID)
                    )
                )
            """.trimIndent(),
            mapOf("before" to dateTimeForDB(before)),
        )

    /**
     * Deletes the cached documents expired at [now] which no grant uses
     */
    fun deleteExpiredDocuments(now: LocalDateTime): Int =
        jdbc.update(
            """
                DELETE FROM MCP_OAUTH_CLIENTS C
                WHERE C.KIND = 'CIMD' AND C.EXPIRES < :now
                AND NOT EXISTS (SELECT 1 FROM MCP_OAUTH_GRANTS G WHERE G.CLIENT_ID = C.CLIENT_ID)
            """.trimIndent(),
            mapOf("now" to dateTimeForDB(now)),
        )

    private fun clientParams(client: MCPOAuthClient) = mapOf(
        "clientId" to client.clientId,
        "kind" to client.kind.name,
        "name" to client.clientName,
        "clientUri" to client.clientUri,
        "logoUri" to client.logoUri,
        "redirectUris" to writeJson(client.redirectUris),
        "created" to dateTimeForDB(client.created),
        "expires" to dateTimeForDB(client.expires),
        "firstAuthorized" to dateTimeForDB(client.firstAuthorized),
    )

    private fun toClient(rs: ResultSet, prefix: String = "") = MCPOAuthClient(
        clientId = rs.getString("${prefix}CLIENT_ID"),
        kind = MCPOAuthClientKind.valueOf(rs.getString("${prefix}KIND")),
        clientName = rs.getString("${prefix}NAME"),
        clientUri = rs.getString("${prefix}CLIENT_URI"),
        logoUri = rs.getString("${prefix}LOGO_URI"),
        redirectUris = readJson(rs, "${prefix}REDIRECT_URIS")?.values()?.map { it.asString() } ?: emptyList(),
        created = rs.readLocalDateTimeNotNull("${prefix}CREATED"),
        expires = rs.readLocalDateTime("${prefix}EXPIRES"),
        firstAuthorized = rs.readLocalDateTime("${prefix}FIRST_AUTHORIZED"),
    )

    // Grants

    /**
     * The live grant of an account for a client at [now], if any
     */
    fun findLiveGrant(accountId: Int, clientId: String, now: LocalDateTime): MCPOAuthGrant? =
        jdbc.query(
            """
                SELECT * FROM MCP_OAUTH_GRANTS
                WHERE ACCOUNT_ID = :accountId AND CLIENT_ID = :clientId AND REVOKED IS NULL AND EXPIRES > :now
            """.trimIndent(),
            mapOf("accountId" to accountId, "clientId" to clientId, "now" to dateTimeForDB(now)),
        ) { rs, _ -> toGrant(rs) }.firstOrNull()

    fun findGrant(id: String): MCPOAuthGrant? =
        jdbc.query(
            "SELECT * FROM MCP_OAUTH_GRANTS WHERE ID = :id",
            mapOf("id" to id),
        ) { rs, _ -> toGrant(rs) }.firstOrNull()

    /**
     * Creates a grant, unless the account already has one for the client which is not revoked - one
     * created by a concurrent approval, typically: that one is returned instead. A grant of the same
     * account and client which is not revoked but expired is revoked first, so that only one is ever
     * not revoked (`MCP_OAUTH_GRANTS_UQ_LIVE`).
     *
     * @return The grant of the account for the client: [grant], or the one already there
     */
    fun createGrant(grant: MCPOAuthGrant): MCPOAuthGrant {
        jdbc.update(
            """
                UPDATE MCP_OAUTH_GRANTS SET REVOKED = :now
                WHERE ACCOUNT_ID = :accountId AND CLIENT_ID = :clientId AND REVOKED IS NULL AND EXPIRES <= :now
            """.trimIndent(),
            mapOf("accountId" to grant.accountId, "clientId" to grant.clientId, "now" to dateTimeForDB(grant.created)),
        )
        val inserted = jdbc.update(
            """
                INSERT INTO MCP_OAUTH_GRANTS (ID, ACCOUNT_ID, CLIENT_ID, REDIRECT_URI, CREATED, LAST_USED, EXPIRES, REVOKED)
                VALUES (:id, :accountId, :clientId, :redirectUri, :created, :lastUsed, :expires, :revoked)
                ON CONFLICT (ACCOUNT_ID, CLIENT_ID) WHERE REVOKED IS NULL DO NOTHING
            """.trimIndent(),
            mapOf(
                "id" to grant.id,
                "accountId" to grant.accountId,
                "clientId" to grant.clientId,
                "redirectUri" to grant.redirectUri,
                "created" to dateTimeForDB(grant.created),
                "lastUsed" to dateTimeForDB(grant.lastUsed),
                "expires" to dateTimeForDB(grant.expires),
                "revoked" to dateTimeForDB(grant.revoked),
            ),
        )
        return if (inserted == 1) {
            grant
        } else {
            jdbc.query(
                "SELECT * FROM MCP_OAUTH_GRANTS WHERE ACCOUNT_ID = :accountId AND CLIENT_ID = :clientId AND REVOKED IS NULL",
                mapOf("accountId" to grant.accountId, "clientId" to grant.clientId),
            ) { rs, _ -> toGrant(rs) }.firstOrNull()
                ?: error("No grant of the account ${grant.accountId} for the client ${grant.clientId}")
        }
    }

    fun updateGrantRedirectUri(id: String, redirectUri: String) {
        jdbc.update(
            "UPDATE MCP_OAUTH_GRANTS SET REDIRECT_URI = :redirectUri WHERE ID = :id",
            mapOf("id" to id, "redirectUri" to redirectUri),
        )
    }

    /**
     * Pushes back the end of a grant
     */
    fun extendGrant(id: String, expires: LocalDateTime) {
        jdbc.update(
            "UPDATE MCP_OAUTH_GRANTS SET EXPIRES = :expires WHERE ID = :id AND EXPIRES < :expires",
            mapOf("id" to id, "expires" to dateTimeForDB(expires)),
        )
    }

    /**
     * Records the use of a grant at [now], unless the database already has a use since [threshold]
     *
     * @return Whether the use was written
     */
    fun touchGrant(id: String, now: LocalDateTime, threshold: LocalDateTime): Boolean =
        jdbc.update(
            """
                UPDATE MCP_OAUTH_GRANTS SET LAST_USED = :now
                WHERE ID = :id AND (LAST_USED IS NULL OR LAST_USED < :threshold)
            """.trimIndent(),
            mapOf("id" to id, "now" to dateTimeForDB(now), "threshold" to dateTimeForDB(threshold)),
        ) == 1

    /**
     * Revokes a grant, deleting its codes and tokens at once
     *
     * @return Whether the grant was revoked by this call
     */
    fun revokeGrant(id: String, now: LocalDateTime): Boolean {
        val revoked = jdbc.update(
            "UPDATE MCP_OAUTH_GRANTS SET REVOKED = :now WHERE ID = :id AND REVOKED IS NULL",
            mapOf("id" to id, "now" to dateTimeForDB(now)),
        ) == 1
        deleteSecretsOfGrant(id)
        return revoked
    }

    /**
     * Revokes all the grants of an account
     *
     * @return Number of grants revoked - the live ones only are counted
     */
    fun revokeGrantsOfAccount(accountId: Int, now: LocalDateTime): Int {
        val ids = jdbc.queryForList(
            "SELECT ID FROM MCP_OAUTH_GRANTS WHERE ACCOUNT_ID = :accountId AND REVOKED IS NULL",
            mapOf("accountId" to accountId),
            String::class.java,
        ).filterNotNull()
        val live = jdbc.queryForObject(
            "SELECT COUNT(*) FROM MCP_OAUTH_GRANTS WHERE ACCOUNT_ID = :accountId AND REVOKED IS NULL AND EXPIRES > :now",
            mapOf("accountId" to accountId, "now" to dateTimeForDB(now)),
            Int::class.java,
        ) ?: 0
        ids.forEach { revokeGrant(it, now) }
        return live
    }

    private fun deleteSecretsOfGrant(id: String) {
        jdbc.update("DELETE FROM MCP_OAUTH_TOKENS WHERE GRANT_ID = :id", mapOf("id" to id))
        jdbc.update("DELETE FROM MCP_OAUTH_CODES WHERE GRANT_ID = :id", mapOf("id" to id))
    }

    /**
     * The live grants of an account at [now], with their clients, the most recent first
     */
    fun findLiveGrants(accountId: Int, now: LocalDateTime): List<Pair<MCPOAuthGrant, MCPOAuthClient>> =
        jdbc.query(
            """
                SELECT G.*,
                    C.CLIENT_ID AS C_CLIENT_ID, C.KIND AS C_KIND, C.NAME AS C_NAME, C.CLIENT_URI AS C_CLIENT_URI,
                    C.LOGO_URI AS C_LOGO_URI, C.REDIRECT_URIS AS C_REDIRECT_URIS, C.CREATED AS C_CREATED,
                    C.EXPIRES AS C_EXPIRES, C.FIRST_AUTHORIZED AS C_FIRST_AUTHORIZED
                FROM MCP_OAUTH_GRANTS G
                INNER JOIN MCP_OAUTH_CLIENTS C ON C.CLIENT_ID = G.CLIENT_ID
                WHERE G.ACCOUNT_ID = :accountId AND G.REVOKED IS NULL AND G.EXPIRES > :now
                ORDER BY G.CREATED DESC
            """.trimIndent(),
            mapOf("accountId" to accountId, "now" to dateTimeForDB(now)),
        ) { rs, _ -> toGrant(rs) to toClient(rs, "C_") }

    /**
     * Deletes the grants revoked or expired before [now]
     */
    fun deleteDeadGrants(now: LocalDateTime): Int =
        jdbc.update(
            "DELETE FROM MCP_OAUTH_GRANTS WHERE REVOKED IS NOT NULL OR EXPIRES < :now",
            mapOf("now" to dateTimeForDB(now)),
        )

    private fun toGrant(rs: ResultSet) = MCPOAuthGrant(
        id = rs.getString("ID"),
        accountId = rs.getInt("ACCOUNT_ID"),
        clientId = rs.getString("CLIENT_ID"),
        redirectUri = rs.getString("REDIRECT_URI"),
        created = rs.readLocalDateTimeNotNull("CREATED"),
        lastUsed = rs.readLocalDateTime("LAST_USED"),
        expires = rs.readLocalDateTimeNotNull("EXPIRES"),
        revoked = rs.readLocalDateTime("REVOKED"),
    )

    // Codes

    fun createCode(code: MCPOAuthCode) {
        jdbc.update(
            """
                INSERT INTO MCP_OAUTH_CODES (HASH, GRANT_ID, CLIENT_ID, REDIRECT_URI, CODE_CHALLENGE, RESOURCE, CREATED, EXPIRES)
                VALUES (:hash, :grantId, :clientId, :redirectUri, :codeChallenge, :resource, :created, :expires)
            """.trimIndent(),
            mapOf(
                "hash" to code.hash,
                "grantId" to code.grantId,
                "clientId" to code.clientId,
                "redirectUri" to code.redirectUri,
                "codeChallenge" to code.codeChallenge,
                "resource" to code.resource,
                "created" to dateTimeForDB(code.created),
                "expires" to dateTimeForDB(code.expires),
            ),
        )
    }

    /**
     * Takes a code: deletes it and returns it, so that it is used once only, by whichever replica
     * takes it first
     */
    fun consumeCode(hash: String): MCPOAuthCode? =
        jdbc.query(
            "DELETE FROM MCP_OAUTH_CODES WHERE HASH = :hash RETURNING *",
            mapOf("hash" to hash),
        ) { rs, _ ->
            MCPOAuthCode(
                hash = rs.getString("HASH"),
                grantId = rs.getString("GRANT_ID"),
                clientId = rs.getString("CLIENT_ID"),
                redirectUri = rs.getString("REDIRECT_URI"),
                codeChallenge = rs.getString("CODE_CHALLENGE"),
                resource = rs.getString("RESOURCE"),
                created = rs.readLocalDateTimeNotNull("CREATED"),
                expires = rs.readLocalDateTimeNotNull("EXPIRES"),
            )
        }.firstOrNull()

    fun deleteExpiredCodes(now: LocalDateTime): Int =
        jdbc.update(
            "DELETE FROM MCP_OAUTH_CODES WHERE EXPIRES < :now",
            mapOf("now" to dateTimeForDB(now)),
        )

    // Tokens

    fun createToken(
        hash: String,
        grantId: String,
        kind: MCPOAuthTokenKind,
        resource: String,
        created: LocalDateTime,
        expires: LocalDateTime,
    ) {
        jdbc.update(
            """
                INSERT INTO MCP_OAUTH_TOKENS (HASH, GRANT_ID, KIND, RESOURCE, CREATED, EXPIRES, ROTATED)
                VALUES (:hash, :grantId, :kind, :resource, :created, :expires, NULL)
            """.trimIndent(),
            mapOf(
                "hash" to hash,
                "grantId" to grantId,
                "kind" to kind.name,
                "resource" to resource,
                "created" to dateTimeForDB(created),
                "expires" to dateTimeForDB(expires),
            ),
        )
    }

    /**
     * A token by its hash, with its grant and the name of its client - expired, rotated or revoked
     * included
     */
    fun findToken(hash: String): MCPOAuthTokenRecord? =
        jdbc.query(
            """
                SELECT T.HASH AS T_HASH, T.KIND AS T_KIND, T.RESOURCE AS T_RESOURCE, T.EXPIRES AS T_EXPIRES,
                    T.ROTATED AS T_ROTATED, G.*, C.KIND AS C_KIND, C.NAME AS C_NAME, C.REDIRECT_URIS AS C_REDIRECT_URIS
                FROM MCP_OAUTH_TOKENS T
                INNER JOIN MCP_OAUTH_GRANTS G ON G.ID = T.GRANT_ID
                INNER JOIN MCP_OAUTH_CLIENTS C ON C.CLIENT_ID = G.CLIENT_ID
                WHERE T.HASH = :hash
            """.trimIndent(),
            mapOf("hash" to hash),
        ) { rs, _ ->
            val grant = toGrant(rs)
            val client = MCPOAuthClient(
                clientId = grant.clientId,
                kind = MCPOAuthClientKind.valueOf(rs.getString("C_KIND")),
                clientName = rs.getString("C_NAME"),
                clientUri = null,
                logoUri = null,
                redirectUris = readJson(rs, "C_REDIRECT_URIS")?.values()?.map { it.asString() } ?: emptyList(),
                created = grant.created,
            )
            MCPOAuthTokenRecord(
                hash = rs.getString("T_HASH"),
                kind = MCPOAuthTokenKind.valueOf(rs.getString("T_KIND")),
                resource = rs.getString("T_RESOURCE"),
                expires = rs.readLocalDateTimeNotNull("T_EXPIRES"),
                rotated = rs.readLocalDateTime("T_ROTATED"),
                grant = grant,
                clientName = client.name,
                clientKind = client.kind,
            )
        }.firstOrNull()

    /**
     * Marks a refresh token as exchanged, once: whichever request comes first wins
     *
     * @return Whether this call rotated it
     */
    fun rotateRefreshToken(hash: String, now: LocalDateTime): Boolean =
        jdbc.update(
            """
                UPDATE MCP_OAUTH_TOKENS SET ROTATED = :now
                WHERE HASH = :hash AND KIND = 'REFRESH' AND ROTATED IS NULL AND EXPIRES > :now
            """.trimIndent(),
            mapOf("hash" to hash, "now" to dateTimeForDB(now)),
        ) == 1

    fun deleteToken(hash: String) {
        jdbc.update("DELETE FROM MCP_OAUTH_TOKENS WHERE HASH = :hash", mapOf("hash" to hash))
    }

    fun deleteExpiredTokens(now: LocalDateTime): Int =
        jdbc.update(
            "DELETE FROM MCP_OAUTH_TOKENS WHERE EXPIRES < :now",
            mapOf("now" to dateTimeForDB(now)),
        )
}
