# MCP server

Yontrack serves the [Model Context Protocol](https://modelcontextprotocol.io) (MCP) itself: an MCP
client - Claude, Claude Code, Cursor, any agent - connects to Yontrack and reads its projects,
branches, builds, promotions, validations, deployments and change logs **as the user who connects**,
with that user's rights and nothing more.

The server is **read-only by default**: its read tools run as the caller narrowed to read-only, and
a GraphQL mutation sent through `graphql_query` is always refused. Agents may also write - create
builds, record validations, promote - through dedicated write tools, under a
[write mode](write-modes.md) each user chooses, within a ceiling set by the administrators, every
write being recorded as an agent action.

!!! note "The `yontrack-mcp` sidecar"

    The [`yontrack-mcp`](https://github.com/yontrack/yontrack-mcp) sidecar remains, unchanged, for
    Yontrack 5 and for the clients which only speak `stdio`. The embedded server has the same tools,
    with the same names, inputs and outputs - but where the sidecar calls Yontrack with one shared
    token, the embedded server acts as each user.

## Enabling the server

The server is **off by default**. It is enabled by a static configuration property, which needs a
restart:

```yaml
ontrack:
  config:
    extension:
      mcp:
        enabled: true
```

or, as an environment variable, `ONTRACK_CONFIG_EXTENSION_MCP_ENABLED=true`. See the
[reference](../generated/configurations/net.nemerosa.ontrack.extension.mcp.MCPConfigProperties.md).

- The server calls no model: it is **independent of the [AI assistant](../ai-assistant/index.md)**,
  which can stay disabled, and needs no model provider.
- It is covered by the `extension.ai` feature of the [licence](../appendix/licensing.md). Without
  it, the server answers as if it were not enabled.
- The limits of the tool calls are those of the AI assistant:
  `ontrack.config.extension.ai.tool-timeout` (30 seconds by default) for a call to answer, and
  `ontrack.config.extension.ai.tool-result-max-size` for the size of its result.

When the server is enabled, the backend serves:

| Path | What |
|---|---|
| `POST /mcp` | The MCP server, on the Streamable HTTP transport |
| `GET /.well-known/oauth-protected-resource` and `GET /.well-known/oauth-protected-resource/mcp` | Its OAuth discovery metadata (RFC 9728) |
| `GET /.well-known/oauth-authorization-server` | The metadata of Yontrack as the [authorization server](clients.md) of the MCP clients (RFC 8414) |
| `POST /oauth/register` | The registration of a client (RFC 7591) |
| `POST /oauth/token` | The tokens of a client |
| `POST /oauth/revoke` | The revocation of a token (RFC 7009) |

and the UI serves the consent page, `/oauth/authorize`, where the user approves a client.

When it is not - or when the licence does not allow it - all are not found (`404`).

!!! note "Behind a proxy"

    These paths are on the backend, next to `/graphql`: a proxy or an Ingress in front of
    Yontrack must route them to it - `/oauth/authorize` excepted, which stays on the UI. The URL of the server given in its discovery metadata is the
    one of the request, as the backend sees it: behind a proxy, the backend must honour its
    `X-Forwarded-*` headers (`server.forward-headers-strategy`, which Spring Boot sets by default
    on Kubernetes).

The server is **stateless**: it keeps no MCP session, and any replica answers any request.

## Protocol versions

`POST /mcp` serves both eras of the MCP protocol, on the same path, with the same tools, resource and
instructions:

* the **2025** versions, for the clients which start with `initialize`;
* the **2026-07-28** version, for the clients which send the `Mcp-Method` header, or
  `MCP-Protocol-Version: 2026-07-28`. Such a client discovers the server with `server/discover`; a
  version the server does not speak is answered with the error `-32022` and the supported versions,
  so that the client falls back to `initialize`.

The two differ in one point only: on 2026-07-28, a client with form elicitation lets its user
approve a write of the confirm mode [in the client](agent-actions.md#approving-in-the-client).

## Permission

Using the server needs the `McpUse` global function, held by:

- the administrators;
- the accounts and groups given the **AI_ASSISTANT_USER** [role](../security/roles.md).

An authenticated caller without it gets a `403`.

`McpUse` is also allowed to:

- an [agent](../agents/index.md) whose owner holds it - what the agent reads is still bounded by
  its owner's rights and the agent policy;
- a [read-only token](../security/tokens.md) whose account holds it.

## Authentication

`/mcp` accepts:

- an **access token issued by Yontrack**, as `Authorization: Bearer <token>`. Yontrack is the
  OAuth 2.1 **authorization server** of its MCP clients: a client finds it through the
  **discovery** - a `401` from `/mcp` carries
  `WWW-Authenticate: Bearer resource_metadata="<backend>/.well-known/oauth-protected-resource/mcp"`,
  whose `authorization_servers` is Yontrack itself - identifies itself, and the user approves it on
  a Yontrack page, once. The identity provider of Yontrack signs the user in on that page, as for
  the UI, but has nothing registered for the MCP clients. See [Connecting a client](clients.md).
- a Yontrack **token**, as `X-Ontrack-Token: <token>` - the token of an account, a
  [read-only token](../security/tokens.md), or the token of an [agent](../agents/index.md). An agent
  may send its session headers, `X-Yontrack-Agent-Session` and `X-Yontrack-Agent-Session-Link`, as
  for any API call.

An access token of the **identity provider** (an OIDC JWT) is refused on `/mcp`, and the access
tokens of Yontrack are refused everywhere else: they are bound to `/mcp` (RFC 8707).

[Connecting a client](clients.md) shows both, for Claude, Claude Code and Cursor.

## Allowed origins

Against DNS rebinding - a web page making the browser of a user call a Yontrack it can reach - the
server checks the `Origin` header of each request, on both protocol eras:

- a request **without** `Origin` is accepted: it comes from a non-browser client - the connector
  backend of claude.ai, Claude Code, Cursor, an SDK, a CI script;
- a request **with** an `Origin` is accepted only when it is the UI URL (`ontrack.config.url`) or
  one of `ontrack.config.extension.mcp.allowed-origins`. Any other is forbidden (`403`).

The origins are compared on their scheme, host and port only: `https://yontrack.example.com/` and
`https://YONTRACK.example.com:443` are the same origin. The URL the request was sent to does not
count: under DNS rebinding, it is the foreign origin itself.

Add an origin only for an MCP client running **in a browser** - a web-based MCP inspector, an agent
UI calling Yontrack from the page - with the origin it is served from:

```yaml
ontrack:
  config:
    extension:
      mcp:
        allowed-origins:
          - https://inspector.example.com
          - http://localhost:6274
```

or, as environment variables, `ONTRACK_CONFIG_EXTENSION_MCP_ALLOWED_ORIGINS_0=https://inspector.example.com`,
and so on.

## Tools

| Tool | What it does |
|---|---|
| `list_projects` | Projects, optionally filtered by name |
| `list_branches` | Branches of a project |
| `list_builds` | Builds of a branch |
| `find_build` | A build by its project, branch and name |
| `get_build_duration` | Time from the creation of a build to its first promotion to a level |
| `list_validation_stamps` | Validation stamps of a branch |
| `get_validation_runs` | Validation runs of a build |
| `list_promotion_levels` | Promotion levels of a branch |
| `get_promotion_level_image` | Image of a promotion level |
| `get_promotion_runs` | Promotion runs of a build |
| `get_build_links` | Builds a build uses, and builds using it |
| `search`, `search_commits`, `search_issues` | Full-text search |
| `build_readiness` | Is a build ready for a promotion level or a slot, and what is missing |
| `changes_since_deployed` | Commits, issues and dependency changes since what is deployed |
| `deployments` | What is deployed where for a project |
| `dependency_builds_at_level` | Builds of a project at a promotion level |
| `agent_policy` | What the agent behind the token may do on a project |
| `graphql_query` | Any GraphQL query, read-only |
| `search_docs` | Searches the [documentation](#documentation) of this version by keywords |
| `read_doc` | Reads a page of the documentation, or one of its sections |

Every tool carries the MCP annotation `readOnlyHint`. The [write tools](write-modes.md#write-tools)
are listed only to the callers whose write mode allows writes. Links to pages of Yontrack in the
results use
the configured URL of the UI (`ontrack.config.url`).

The server also serves resources: `yontrack://schema`, the GraphQL schema of the instance, to
write the queries of `graphql_query`, and the pages of the [documentation](#documentation).

## Documentation

The server gives the agents the **documentation of the version of Yontrack it runs** - this
documentation, with its generated reference (events, properties, notifications, templating,
workflow nodes, CI configuration conditions, metrics, configuration properties). An agent asked how
to set up auto-versioning, or which templating functions a notification may use, reads the answer
rather than guessing it.

* `search_docs` searches the pages by keywords, and gives, for each hit, the path of its page, its
  title and breadcrumb, the section it is in, an excerpt and the URL of the published page.
* `read_doc` reads a page, or one of its sections, as Markdown. A page too long for one result is
  cut at a section boundary, the result listing the sections left out.
* Every page is also a resource, `yontrack://docs/<path>` - `yontrack://docs/content/mcp/index.md`
  for this one - of type `text/markdown`.

The documentation is part of the image of Yontrack: nothing is fetched from the internet, so it is
there on an air-gapped installation as well. The links of the results go to the published
documentation, `ontrack.config.extension.ai.docs.base-url` - see
[Deploying the assistant](../ai-assistant/deployment.md#documentation).
