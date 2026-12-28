# Yontrack is the authorization server of its MCP clients

The MCP server of Yontrack ([ADR 0026](0026-yontrack-hosts-an-mcp-server.md)) was published as an
OAuth protected resource whose authorization server was the **identity provider** of the instance:
the MCP clients got an OIDC JWT from it. Every IdP brought its own friction - a public client to
register by hand per IdP and a client ID for every user to type, no Dynamic Client Registration nor
Client ID Metadata Document on most IdPs, Auth0's audience (an opaque token, then `401` on every
call), and IdP deployment quirks reaching the clients directly. The decisions are in
`docs/grilling/2026-12-mcp-authorization-server/README.md`; the specification is #2314.

## Decisions

**Yontrack is the OAuth 2.1 authorization server of its MCP clients.** The identity provider still
**authenticates** the user, through the UI and NextAuth exactly as for the UI, but it issues no
token to an MCP client and has nothing registered for it. The protected-resource metadata of `/mcp`
(RFC 9728) names Yontrack - the base URL of the request - as its `authorization_servers`.

**`/mcp` no longer accepts the JWTs of the identity provider.** On the path of a protected resource
the bearer token is never given to the JWT decoder: it is an access token issued by Yontrack, or it
is refused (`401`, `invalid_token`, pointing at the metadata). `X-Ontrack-Token` - API and agent
tokens, agent sessions - is accepted there as before. The actor of such a call is the account of the
grant, through the new channel `oauth`, the name of the client as the name of its token.

**The authorization endpoint is a page of the UI; the machine endpoints are the backend's.**
`/oauth/authorize` is served by the Next UI (`app/(auth)`), where the user signs in, and which asks
the backend over GraphQL to validate the request, then to approve or deny it. The backend serves the
metadata (RFC 8414), the registration (RFC 7591), the token endpoint and the revocation (RFC 7009),
unauthenticated, on a security chain of their own. `authorization_endpoint` is built from
`ontrack.config.url`.

**Clients identify themselves by a metadata document (CIMD) or a registration (DCR)**, each on by
default with its own setting. A document is fetched with a timeout and a size cap, its `client_id`
must be its URL, and it is cached in the database per its cache headers, at most 24 hours. A
registration is open to public clients; one which never completes an authorization is deleted after
24 hours. An optional allow-list of redirect-URI hosts applies to both. There is no administrator
pre-approval: the user always consents once.

**Opaque tokens, stored hashed.** Access tokens (1 hour), refresh tokens (30 days, rotated on every
use; the replay of a rotated one revokes the whole grant) and authorization codes (60 seconds,
single use, bound to the client, the redirect URI, the PKCE `S256` challenge and the resource) are
random and stored only as their SHA-256 hashes. No signing key. A single scope, `mcp`: as the user,
within their write mode and its ceiling. Tokens are bound to the resource (RFC 8707): only `/mcp`
accepts them.

**A grant is the remembered consent** of an account to a client, alive as long as its refresh-token
chain. It is listed and revoked in the user profile and, per account, in account management.
Deleting the account deletes its grants. Every `/mcp` call still checks `McpUse`, the write mode and
its ceiling. Only a person holding `McpUse` may authorize a client.

**All the state is in the database** (ADR 0021): clients, cached documents, grants, codes, tokens.
The single uses are conditional deletions and updates, so that two replicas never both accept a code
or a refresh token. The last use of a grant is written at most every 5 minutes, compared with the
value in the database.

## Consequences

- ADR 0026 is amended on the identities: its callers are no longer "an OIDC JWT obtained through the
  OAuth discovery", but an access token issued by Yontrack, or an `X-Ontrack-Token`.
- The chart drops its `yontrack-mcp` realm client and routes the four machine endpoints to the
  backend (yontrack-chart#226); `/oauth/authorize` stays on the UI.
- Claude, Claude Code or Cursor connect with the URL of `/mcp` alone: sign in, approve - no client ID.
- The tokens open nothing but `/mcp`: GraphQL, REST and the CLI are a later decision.

## Considered options

- **Keep the identity provider as the authorization server.** Rejected: the friction above, one IdP
  at a time, and nothing Yontrack can fix in an IdP it does not run.
- **Spring Authorization Server.** Rejected: with the authorization endpoint in the Next UI, it
  would keep only the metadata, token, registration and revocation endpoints, while assuming it owns
  the authorization endpoint and a server-side session; it has no CIMD; and it stores its tokens in
  its own serialized schema, which we could neither hash nor list as grants. What is left is small
  enough to build on Spring Security's primitives, in `ontrack-extension-mcp`.
- **Signed JWT access tokens.** Rejected: a signing key to keep and rotate in every replica, and a
  revocation which would not be immediate; an opaque token is one indexed lookup per call.
