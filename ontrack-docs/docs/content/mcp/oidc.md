# Registering an OIDC client

An MCP client signing its user in through OAuth needs a client of its own at the identity provider
Yontrack is configured with (`spring.security.oauth2.resourceserver.jwt.issuer-uri`) - not the client
of the web UI. The [MCP server](index.md) tells the MCP client where that provider is, through its
discovery metadata; the identity providers below do not let an unknown client register itself, so
the client is registered beforehand, and its ID given to the MCP client.

The client is:

- **public**, with **PKCE** (`S256`) - an MCP client on a laptop cannot keep a secret. claude.ai
  also accepts a confidential client, with its secret;
- allowed the **authorization code** flow, and the **refresh token** one for the client to stay
  signed in;
- given the **redirect URIs** of the MCP clients it serves:

| MCP client | Redirect URI |
|---|---|
| claude.ai | `https://claude.ai/api/mcp/auth_callback` |
| Claude Code | `http://localhost:<port>/callback`, `<port>` being its `--callback-port` |
| Cursor | `cursor://anysphere.cursor-mcp/oauth/callback` |

One client may serve several MCP clients, with all their redirect URIs.

The access token must be a JWT which Yontrack validates - signed by the issuer - and which names the
user by an **email** claim, as for any API call. A token whose `azp` is not a client of the web UI is
recorded as a direct API call, not as the UI.

## Keycloak

In the realm of Yontrack, create a client:

1. *Client type*: OpenID Connect; *Client ID*: for example `yontrack-mcp`.
2. *Client authentication*: **off** (a public client). *Authentication flow*: *Standard flow* only.
3. *Valid redirect URIs*: the redirect URIs of the table above. *Web origins*: `+`.
4. In *Advanced*, *Proof Key for Code Exchange Code Challenge Method*: `S256`.

The access tokens of the realm carry the `email` of the user, as for the web UI.

## Auth0

Create an application:

1. *Application type*: **Native** - a public client, with PKCE.
2. *Allowed Callback URLs*: the redirect URIs of the table above.
3. In *Advanced settings*, *Grant types*: *Authorization Code* and *Refresh Token*.

For Auth0 to issue a JWT access token rather than an opaque one, the MCP client must ask for an
*API* (an audience) of the tenant: create one for Yontrack, and give its identifier as the audience,
if the client allows it. Auth0 puts no `email` in an access token by default: add it with an
*Action* on the login flow, as for any API client of Yontrack, or point
`ontrack.config.security.authorization.jwt.claims.email` at the claim which carries it.

## Microsoft Entra ID

Register an application:

1. *Supported account types*: those of your tenant.
2. *Authentication*, *Add a platform*: **Mobile and desktop applications**, with the redirect URIs
   of Claude Code and Cursor; and **Single-page application** or *Web* for
   `https://claude.ai/api/mcp/auth_callback`.
3. *Allow public client flows*: **yes**.
4. *Expose an API*: an *Application ID URI* and a scope - for example
   `api://<application ID>/yontrack.read` - which the MCP client asks for. Without a scope of its
   own, Entra issues a token for Microsoft Graph, which Yontrack cannot validate.

Yontrack must be configured with the v2.0 issuer of the tenant,
`https://login.microsoftonline.com/<tenant ID>/v2.0`. Entra access tokens carry the user in
`preferred_username` or `upn` rather than `email`: point
`ontrack.config.security.authorization.jwt.claims.email` at it, or add the `email` optional claim to
the access token in *Token configuration*.
