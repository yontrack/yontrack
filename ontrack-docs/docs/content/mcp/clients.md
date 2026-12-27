# Connecting a client

An MCP client connects to the [MCP server](index.md) of Yontrack at the `/mcp` path of the
**backend** - `https://yontrack.example.com/mcp` below - on the Streamable HTTP transport. It
authenticates in one of two ways:

- **OAuth** - the client discovers the identity provider of Yontrack from the server, signs the user
  in, and sends the user's access token. It needs a client registered at the identity provider:
  see [Registering an OIDC client](oidc.md). Each user then acts as themselves, without any token to
  copy.
- **A Yontrack token** in the `X-Ontrack-Token` header - a token of the user, a read-only token, or
  the token of an [agent](../agents/index.md). Generated from the user menu, *Tokens*, or by the
  `generateToken` mutation.

Either way, the user needs the `McpUse` function: see [Permission](index.md#permission).

The exact screens and options of each client change with its versions: check its own
documentation for the current ones.

## claude.ai

claude.ai connects to remote MCP servers as *custom connectors*:

1. In *Settings*, *Connectors*, add a custom connector, with `https://yontrack.example.com/mcp` as
   its URL.
2. In its advanced settings, give the **client ID** (and the client secret, for a confidential
   client) of the client [registered for it](oidc.md). Its redirect URI is
   `https://claude.ai/api/mcp/auth_callback`.
3. *Connect* signs you in at the identity provider of Yontrack.

claude.ai connects from the internet: the backend of Yontrack must be reachable from it.

## Claude Code

With OAuth, add the server, then sign in from the `/mcp` command of Claude Code:

```bash
claude mcp add --transport http yontrack https://yontrack.example.com/mcp \
  --client-id <client ID> --callback-port 8765
```

The client registered for Claude Code is a public client, whose redirect URI is
`http://localhost:8765/callback` - the port of `--callback-port`.

With a token:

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

In `~/.cursor/mcp.json` (or `.cursor/mcp.json` in a project), with a token:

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

Without the `headers`, Cursor uses OAuth, through the discovery. The client registered for it is a
public client whose redirect URI is `cursor://anysphere.cursor-mcp/oauth/callback`.

## Any other client

A client which speaks the Streamable HTTP transport, and either OAuth with a pre-registered client
or custom headers, connects the same way - on the 2025 or the 2026-07-28 version of the protocol
(see [Protocol versions](index.md#protocol-versions)). The server is stateless: it gives no
`Mcp-Session-Id`, and every request is answered on its own.

A client running in a browser sends an `Origin` header, which the server checks: its origin must be
[allowed](index.md#allowed-origins).

A client which only speaks `stdio` uses the
[`yontrack-mcp`](https://github.com/yontrack/yontrack-mcp) sidecar instead.
