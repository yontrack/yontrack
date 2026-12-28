# Connecting a client

An MCP client connects to the [MCP server](index.md) of Yontrack at the `/mcp` path of the
**backend** - `https://yontrack.example.com/mcp` below - on the Streamable HTTP transport. It
authenticates in one of two ways:

- **OAuth**, with Yontrack as the authorization server - the usual way. Give the client the URL of
  the server; it discovers the rest, opens a Yontrack page in the browser, where the user signs in
  and approves it, and then acts **as that user**. No client ID to type, nothing to register at the
  identity provider, no token to copy.
- **A Yontrack token** in the `X-Ontrack-Token` header - a token of the user, a read-only token, or
  the token of an [agent](../agents/index.md). Generated from the user menu, *Tokens*, or by the
  `generateToken` mutation. For scripts, CI jobs and registered agents.

Either way, the user needs the `McpUse` function: see [Permission](index.md#permission).

The exact screens and options of each client change with its versions: check its own
documentation for the current ones.

## How the OAuth connection goes

1. **Add the URL** of the server, `https://yontrack.example.com/mcp`, to the client.
2. The client finds Yontrack as its authorization server, and **identifies itself** - see
   [Clients](#clients) below: there is nothing to give it.
3. The browser opens the **Yontrack consent page**, `/oauth/authorize` on the UI. **Sign in** if
   you are not - with the identity provider of Yontrack, as for the UI.
4. The page shows the client - its name, and the **host it sends you back to** - and what it is
   about to get: it will act *as you, with your rights*, within your [write mode](write-modes.md).
   **Approve** - or *Deny*.
5. The browser goes back to the client, which gets its tokens from Yontrack, and is connected.

The approval is remembered: the next time the same client asks, from the same place, the page sends
it back at once, without asking again - until you revoke it, see
[Authorized clients](#authorized-clients).

The identity provider only signs the user in: it issues nothing to the MCP client, which only ever
gets the tokens of Yontrack. Those are only valid for `/mcp`, not for the GraphQL or REST API.

## claude.ai and Claude Desktop

Claude connects to remote MCP servers as *custom connectors*:

1. In *Settings*, *Connectors*, add a custom connector, with `https://yontrack.example.com/mcp` as
   its URL. Leave the client ID and secret of the advanced settings empty.
2. *Connect* opens the consent page of Yontrack: sign in, and approve.

A connector added on claude.ai is also there in Claude Desktop, and the other way around.

claude.ai connects from the internet: the backend of Yontrack must be reachable from it - `/mcp` and
the [OAuth end points](index.md#enabling-the-server) - and the UI from the browser of the user.

## Claude Code

Add the server, then connect from the `/mcp` command of Claude Code, which opens the consent page:

```bash
claude mcp add --transport http yontrack https://yontrack.example.com/mcp
```

With a token instead:

```bash
claude mcp add --transport http yontrack https://yontrack.example.com/mcp \
  --header "X-Ontrack-Token: <token>"
```

An agent registered in Yontrack also sends its session, for what it does to be linked to it:

```bash
claude mcp add --transport http yontrack https://yontrack.example.com/mcp \
  --header "X-Ontrack-Token: <agent token>" \
  --header "X-Yontrack-Agent-Session: <session ID>"
```

## Cursor

In `~/.cursor/mcp.json` (or `.cursor/mcp.json` in a project):

```json
{
  "mcpServers": {
    "yontrack": {
      "url": "https://yontrack.example.com/mcp"
    }
  }
}
```

Cursor then shows the server as needing a login: the login opens the consent page.

With a token instead:

```json
{
  "mcpServers": {
    "yontrack": {
      "url": "https://yontrack.example.com/mcp",
      "headers": {
        "X-Ontrack-Token": "<token>"
      }
    }
  }
}
```

## Any other client

A client which speaks the Streamable HTTP transport, and either OAuth (the MCP authorization
specification) or custom headers, connects the same way - on the 2025 or the 2026-07-28 version of
the protocol (see [Protocol versions](index.md#protocol-versions)). The server is stateless: it gives
no `Mcp-Session-Id`, and every request is answered on its own.

A client running in a browser sends an `Origin` header, which the server checks: its origin must be
[allowed](index.md#allowed-origins).

A client which only speaks `stdio` uses the
[`yontrack-mcp`](https://github.com/yontrack/yontrack-mcp) sidecar instead.

## Clients

A client identifies itself to Yontrack in one of two ways, both on by default, whichever it supports:

- **Client ID Metadata Document** (CIMD) - its client ID is the `https` URL of a JSON document it
  publishes, with its name and its redirect URIs. Yontrack fetches the document - with a timeout and a
  size limit - checks it, and keeps it for what its cache headers say, at most a day
  (`cimd.max-cache`). **The backend must reach the host of the document**: a backend without access
  to the internet cannot accept such a client, which then falls back on registration if it can.
- **Dynamic Client Registration** (DCR, RFC 7591) - the client registers itself, `POST
  /oauth/register`, and gets a client ID. Only public clients - no secret - are registered. A
  registration which never leads to an approval is deleted after a day (`dcr.unused-retention`).

No administrator approves a client beforehand: every user approves it once, for themselves. A
redirect URI is an `https` URL, or a loopback `http://localhost` or `http://127.0.0.1` one for a
client on the machine of the user. The hosts of the redirect URIs can be restricted
(`allowed-redirect-hosts`), for clients and registrations alike.

## Authorized clients

The clients a user approved are listed in their profile - user menu, *User information* >
*User profile*, section *Authorized clients* - with, for each one:

- its name, and its client ID or the host it sends back to;
- when it was approved, and when it last called the MCP server (to within five minutes);
- a **Revoke** button.

Revoking a client cuts it off at once: its tokens are no longer accepted, and the approval is
forgotten - the next connection of the client asks again.

An administrator sees the same list for any account, in *System* > *Account management*, with
*Revoke* for one client and *Revoke all* for all the clients of the account. Disabling or deleting an
account revokes all its clients.

A client can also give up its own tokens, through the revocation end point (`POST /oauth/revoke`,
RFC 7009) - which is what a client does when the user disconnects it. Revoking its refresh token
revokes the client.

!!! note "Tokens"

    An access token is valid for an hour, and is renewed by the client with its refresh token, for
    as long as it is used: a refresh token is valid for 30 days, and replaced by a new one at each
    renewal. A refresh token used twice - the sign of a stolen one - revokes the client. Yontrack
    stores only a hash of each token.

## Configuration

The authorization server is part of the MCP server, and is on when the
[server is](index.md#enabling-the-server). Its settings are static configuration properties, which
need a restart, under `ontrack.config.extension.mcp.oauth`:

| Property | Default | What |
|---|---|---|
| `access-token-validity` | `1h` | How long an access token is valid |
| `refresh-token-validity` | `30d` | How long a refresh token is valid; a new one is given at each renewal |
| `code-validity` | `60s` | How long the authorization code, between the approval and the token, is valid |
| `cimd.enabled` | `true` | Whether clients may identify themselves by a [Client ID Metadata Document](#clients) |
| `cimd.max-cache` | `24h` | How long a client metadata document is kept at most, whatever its cache headers |
| `dcr.enabled` | `true` | Whether clients may [register](#clients) themselves (`POST /oauth/register`) |
| `dcr.unused-retention` | `24h` | How long a registration which never led to an approval is kept |
| `allowed-redirect-hosts` | empty - any host | Hosts the redirect URIs of the clients must be on |

For example, to accept only claude.ai and the clients on the machines of the users:

```yaml
ontrack:
  config:
    extension:
      mcp:
        oauth:
          allowed-redirect-hosts:
            - claude.ai
            - localhost
            - 127.0.0.1
```

or, as environment variables, `ONTRACK_CONFIG_EXTENSION_MCP_OAUTH_ALLOWED_REDIRECT_HOSTS_0=claude.ai`,
and so on - `ONTRACK_CONFIG_EXTENSION_MCP_OAUTH_ACCESS_TOKEN_VALIDITY=8h` for a validity. See the
[reference](../generated/configurations/net.nemerosa.ontrack.extension.mcp.MCPConfigProperties.md).

The consent page is on the UI, at the URL Yontrack is configured with (`ontrack.config.url`): the
metadata of the authorization server gives it as its authorization end point, the other end points
being on the backend.

## Troubleshooting

**The client cannot find the server, or its OAuth metadata** - `/mcp` and
`/.well-known/oauth-protected-resource/mcp` answer `404` while the MCP server is
[not enabled](index.md#enabling-the-server), or not covered by the licence. Behind a proxy, check
that `/mcp`, `/.well-known/oauth-protected-resource`, `/.well-known/oauth-authorization-server`,
`/oauth/register`, `/oauth/token` and `/oauth/revoke` are routed to the backend - and
`/oauth/authorize` to the UI.

**The consent page says that you may not use the MCP server** - your account does not hold the
`McpUse` function: an administrator gives you the **AI_ASSISTANT_USER** role, see
[Permission](index.md#permission). An agent cannot approve a client: the consent is given by a
person.

**The consent page says that the redirect host is not allowed** - the client sends you back to a host
outside `allowed-redirect-hosts`: an administrator adds it, if the client is to be used.

**The consent page says that the client is unknown** - its registration was deleted, unused, after
`dcr.unused-retention`, or the client relies on a metadata document Yontrack could not fetch or
accept. Remove the server from the client and add it again.

**The client is connected, but its calls are refused (`401`)** - its access was revoked, from a
profile, the account management or by a reused refresh token, or the account was disabled. Connect
it again.

**A token of the identity provider is refused on `/mcp`** - by design: `/mcp` accepts the tokens of
Yontrack, and `X-Ontrack-Token`, but no longer the access tokens of the identity provider.
