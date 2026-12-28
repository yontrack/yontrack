# MCP authorization server — grilling session

Grilling session of 2026-12-28 on making Yontrack the OAuth 2.1 authorization server of its MCP
clients, instead of the identity provider of the instance. The outcome is the rewritten body of
[#2314](https://github.com/yontrack/yontrack/issues/2314) — the specification — and the chart
issue [yontrack-chart#226](https://github.com/yontrack/yontrack-chart/issues/226), blocked by it.
ADR 0028 is written with the implementation.

## The request

The embedded MCP server (ADR 0026) gives the IdP as `authorization_servers` in its
protected-resource metadata. Each MCP client then negotiates with the IdP: a client to register
by hand per IdP, no DCR or CIMD on most IdPs, Auth0's audience (opaque token, then `401`), and
IdP deployment quirks (an `http://` token endpoint on demo.dev). Before the session, Damien had
decided that `/mcp` accepts no IdP bearer token at all
([comment](https://github.com/yontrack/yontrack/issues/2314#issuecomment-8159107240)).

## Research

- **UI authentication.** NextAuth (`app/api/auth/authOptions.js`), Keycloak or generic OIDC,
  default JWT session: the IdP access and refresh tokens live in an encrypted cookie
  (`NEXTAUTH_SECRET`). The browser calls Next API routes (`/api/protected/graphql`), which call
  the backend with the bearer.
- **Backend.** One stateless resource-server chain (`WebSecurityConfig`), no session, no cookie;
  `TokenSecurityFilter` for `X-Ontrack-Token`; no audience validator. The backend cannot read the
  NextAuth cookie without its secret and JWE decoding.
- **MCP.** `/mcp` goes through the same chain; `OAuthProtectedResources` sets
  `authorization_servers` to the issuer and builds the `401` challenge. Properties under
  `ontrack.config.extension.mcp.*` (`MCPConfigProperties`).
- **Versions.** Spring Boot 4.2.1, Spring Security 7.2.1; no authorization-server artifact on the
  classpath.
- **API tokens.** `TOKENS` table, plaintext UUIDs; listed and revoked in the user profile and,
  per account, in account management.
- **Keys.** `ConfidentialStore` (`file`, `jdbc`, `secret`, vault); the audit trail's instance key
  is the reusable load-or-generate pattern.
- **Replicas.** ADR 0021: codes, clients, tokens and any counter go in the database.
- **UI.** `app/(auth)` is a full-screen layout (sign-in page), the template for a consent page;
  `/mobile` has no login of its own. No Next rewrites; the chart Ingress puts UI and backend on one
  host, the dev stack on two ports.

## Decisions

| # | Question | Decision |
|---|---|---|
| Q1 | CIMD or DCR | Both, each on by default with its own setting. Unused DCR registrations deleted after 24 h; no rate limiting; optional allow-list of redirect-URI hosts for both; CIMD documents cached in the DB per their cache headers, at most 24 h. |
| Q2 | Token format | Opaque, random, stored hashed. Access 1 h, refresh 30 days with rotation (replay revokes the grant). No signing key. |
| Q3 | Consent | A grant per (account, client), alive as long as its refresh chain; re-authorization skips the card. No admin pre-approval; the allow-list is the only restriction. |
| Q4 | Scopes | A single `mcp` scope: as you, within your write mode and ceiling. Missing scope ⇒ `mcp`. |
| Q5 | Beyond MCP | No: tokens bound to the `resource` (RFC 8707), accepted on `/mcp` only. |
| Q6 | Mobile | One responsive consent page (360 px), outside `/mobile`; the authorized-clients list is desktop only. |
| Q7 | Demo | The seed inserts one grant for the admin; demo.dev shows the flow. Dropped if it needs a backdoor. |
| Q8 | `/oauth/authorize` | Served by the Next UI in `app/(auth)`: NextAuth sign-in, then the backend validates and describes the request over GraphQL and creates the code on approval. The backend serves metadata, register, token and revoke. `authorization_endpoint` built from `ontrack.url`. |
| Q9 | Implementation | In-house in `ontrack-extension-mcp`, not Spring Authorization Server (it would own the authorization endpoint and a session, has no CIMD, and stores tokens in its own schema). ADR 0028. |
| Q10 | Storage | Tokens and codes as SHA-256 hashes, shown once. API tokens unchanged. |
| Q11 | Who authorizes | HUMAN accounts with `McpUse`; every `/mcp` call still checks `McpUse`, the mode and the ceiling; disabling or deleting the account revokes its grants. |
| Q12 | Revocation | *Authorized clients* in the user profile and per account in account management (with *revoke all*), through GraphQL; KDSL list and revoke. |
| Q13 | Chart and docs | yontrack-chart#226: routes, removal of `ontrack.mcp.keycloak.*` under the deprecation policy, optional values, no key. `mcp/oidc.md` deleted, `mcp/clients.md` rewritten. |
| Q14 | Breakdown | One issue for this repo; the chart separately. |
| Q15 | Tests | KDSL of the full flow (approval through the consent page's GraphQL mutation), a UI test of the consent page and the profile list, unit and integration tests of PKCE, hashing, expiry, rotation, clean-up, CIMD. |
| Q16 | Last use | Written at most once every 5 minutes per grant, against the DB value. |
