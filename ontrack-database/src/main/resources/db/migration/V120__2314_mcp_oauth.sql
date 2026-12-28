-- 120. Yontrack as the OAuth 2.1 authorization server of its MCP clients (#2314, ADR 0028)
--
-- Times are stored as VARCHAR(24), in the Time.forStorage format, as in every other table. Tokens
-- and authorization codes are stored as their SHA-256 hashes (hex) only: the plaintext is given
-- once, in the answer which creates it.

-- OAuth clients of the MCP server: the registrations (DCR, RFC 7591) and the cached metadata
-- documents (CIMD), whose client ID is the URL of the document.
CREATE TABLE MCP_OAUTH_CLIENTS
(
    CLIENT_ID        VARCHAR(2000) NOT NULL PRIMARY KEY,
    -- CIMD, DCR
    KIND             VARCHAR(10)   NOT NULL,
    -- client_name, client_uri, logo_uri of the client, if given
    NAME             VARCHAR(200)  NULL,
    CLIENT_URI       VARCHAR(2000) NULL,
    LOGO_URI         VARCHAR(2000) NULL,
    -- Array of the redirect URIs
    REDIRECT_URIS    JSONB         NOT NULL,
    CREATED          VARCHAR(24)   NOT NULL,
    -- CIMD: when the cached document must be fetched again
    EXPIRES          VARCHAR(24)   NULL,
    -- First authorization completed (a code exchanged for tokens): a DCR registration which has
    -- none is deleted after ontrack.config.extension.mcp.oauth.dcr.unused-retention
    FIRST_AUTHORIZED VARCHAR(24)   NULL
);

CREATE INDEX MCP_OAUTH_CLIENTS_IX_KIND ON MCP_OAUTH_CLIENTS (KIND, CREATED);

-- Grants: the consent of an account to a client, alive as long as its refresh-token chain. One live
-- grant per account and client.
CREATE TABLE MCP_OAUTH_GRANTS
(
    ID           VARCHAR(36)   NOT NULL PRIMARY KEY,
    ACCOUNT_ID   INTEGER       NOT NULL,
    CLIENT_ID    VARCHAR(2000) NOT NULL,
    REDIRECT_URI VARCHAR(2000) NOT NULL,
    CREATED      VARCHAR(24)   NOT NULL,
    -- Last use on the MCP server, written at most every 5 minutes
    LAST_USED    VARCHAR(24)   NULL,
    -- End of the grant, pushed back by each refresh token issued for it
    EXPIRES      VARCHAR(24)   NOT NULL,
    REVOKED      VARCHAR(24)   NULL,
    CONSTRAINT MCP_OAUTH_GRANTS_FK_ACCOUNT FOREIGN KEY (ACCOUNT_ID) REFERENCES ACCOUNTS (ID) ON DELETE CASCADE,
    CONSTRAINT MCP_OAUTH_GRANTS_FK_CLIENT FOREIGN KEY (CLIENT_ID) REFERENCES MCP_OAUTH_CLIENTS (CLIENT_ID) ON DELETE CASCADE
);

CREATE UNIQUE INDEX MCP_OAUTH_GRANTS_UQ_LIVE ON MCP_OAUTH_GRANTS (ACCOUNT_ID, CLIENT_ID) WHERE REVOKED IS NULL;
CREATE INDEX MCP_OAUTH_GRANTS_IX_CLIENT ON MCP_OAUTH_GRANTS (CLIENT_ID);
CREATE INDEX MCP_OAUTH_GRANTS_IX_EXPIRES ON MCP_OAUTH_GRANTS (EXPIRES);

-- Authorization codes: single use, short-lived, bound to the grant (account and client), the
-- redirect URI, the PKCE challenge (S256) and the resource.
CREATE TABLE MCP_OAUTH_CODES
(
    HASH           VARCHAR(64)   NOT NULL PRIMARY KEY,
    GRANT_ID       VARCHAR(36)   NOT NULL,
    CLIENT_ID      VARCHAR(2000) NOT NULL,
    REDIRECT_URI   VARCHAR(2000) NOT NULL,
    CODE_CHALLENGE VARCHAR(128)  NOT NULL,
    -- Resource asked for (RFC 8707), null when the request gave none
    RESOURCE       VARCHAR(2000) NULL,
    CREATED        VARCHAR(24)   NOT NULL,
    EXPIRES        VARCHAR(24)   NOT NULL,
    CONSTRAINT MCP_OAUTH_CODES_FK_GRANT FOREIGN KEY (GRANT_ID) REFERENCES MCP_OAUTH_GRANTS (ID) ON DELETE CASCADE
);

CREATE INDEX MCP_OAUTH_CODES_IX_GRANT ON MCP_OAUTH_CODES (GRANT_ID);
CREATE INDEX MCP_OAUTH_CODES_IX_EXPIRES ON MCP_OAUTH_CODES (EXPIRES);

-- Access and refresh tokens of a grant
CREATE TABLE MCP_OAUTH_TOKENS
(
    HASH     VARCHAR(64)   NOT NULL PRIMARY KEY,
    GRANT_ID VARCHAR(36)   NOT NULL,
    -- ACCESS, REFRESH
    KIND     VARCHAR(10)   NOT NULL,
    -- Resource the token is bound to (RFC 8707), as the URL of the MCP server
    RESOURCE VARCHAR(2000) NOT NULL,
    CREATED  VARCHAR(24)   NOT NULL,
    EXPIRES  VARCHAR(24)   NOT NULL,
    -- Refresh token: when it was exchanged for new tokens. Presenting it again revokes the grant.
    ROTATED  VARCHAR(24)   NULL,
    CONSTRAINT MCP_OAUTH_TOKENS_FK_GRANT FOREIGN KEY (GRANT_ID) REFERENCES MCP_OAUTH_GRANTS (ID) ON DELETE CASCADE
);

CREATE INDEX MCP_OAUTH_TOKENS_IX_GRANT ON MCP_OAUTH_TOKENS (GRANT_ID);
CREATE INDEX MCP_OAUTH_TOKENS_IX_EXPIRES ON MCP_OAUTH_TOKENS (EXPIRES);
