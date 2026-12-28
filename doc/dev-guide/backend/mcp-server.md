# The MCP server: how a tool becomes an MCP tool

Yontrack serves MCP itself (ADR 0026, #2303): `ontrack-extension-mcp`, on the official MCP Java
SDK, on the WebMVC Streamable HTTP transport, at `POST /mcp` - **both protocol eras** (ADR 0027,
#2306), each on a stateless stack of the SDK. The user docs are `ontrack-docs/docs/content/mcp/`.

## Layers

| Layer | Module | Classes |
|---|---|---|
| Tools | `ontrack-extension-ai` | `AITool` beans, `AIToolRegistry`, `AIToolExecutor.call` |
| The Yontrack tools (the sidecar's set) | `ontrack-extension-ai` | `tool/yontrack/*`, `YontrackToolSupport` |
| Write modes, write tools, agent actions (#2304) | `ontrack-extension-ai` | `agent/*` (`AgentWriteModeService`, `AgentActionService`), `AIWriteTool`, `AIWriteToolRegistry`, `tool/yontrack/YontrackWriteTools` |
| Confirm mode: pending actions, approval, expiry, audit (#2305) | `ontrack-extension-ai` | `AgentActionService.approve/reject/expire`, `AgentActionExpiryJob`, `AgentActionController`, `GetPendingActionYontrackTool`, `AgentActionsAudit`, `AgentChannelAvailability` |
| Protocol-neutral tool layer of MCP | `ontrack-extension-mcp` | `MCPTools` (definitions, calls, `MCPToolResult`, the answer to an approval) |
| One adapter per protocol era | `ontrack-extension-mcp` | `MCP2025Adapter`; `modern/MCP2026Adapter`, `modern/MCPRequestStateCodec` |
| Transports, routing, licence and permission | `ontrack-extension-mcp` | `MCPServerConfiguration`, `McpUse` |
| Authentication, discovery metadata | `ontrack-ui` | `WebSecurityConfig`, `OAuthProtectedResources`, `OAuthProtectedResource` (model) |

The tool layer is shared with the AI assistant ([AI engine](ai-engine.md)) and **works with
`ontrack.config.extension.ai.enabled=false`**: no bean it needs is `@ConditionalOnAIEnabled`. Keep it
so - `YontrackToolsIT` and `AIToolCallIT` run with the assistant disabled.

## Adding an MCP tool

1. Write the tool as an `AITool` bean in `ontrack-extension-ai` - read-only by contract, as for the
   assistant. A tool reading through GraphQL uses `YontrackToolSupport.query`, which runs the query
   in-process as the user narrowed to read-only, and fails with the messages of the GraphQL errors.
   Throw `AIToolException` for a failure the client is told about.
2. Add its name to `MCPTools.TOOLS`. The MCP server exposes only the tools listed there, not
   every registered `AITool`; a name not registered stops the startup.
3. Cover it in an `*IT` calling `AIToolExecutor.call` as a user narrowed to read-only - in
   `ontrack-ui` when it reads fields of other extensions - and add it to the list of `MCPServerHttpIT`.

`MCPTools` gives the MCP tool the name, description and input schema of the `AITool`, and the
`readOnlyHint` annotation - each era's adapter maps them to its SDK types. A call:

- runs through `AIToolExecutor.call` - the input validated against the schema by `AIToolRegistry`
  (the SDK's validation is off), the `tool-timeout`, a virtual thread carrying the security context -
  inside `SecurityService.asReadOnly`, always;
- returns the JSON of the result, pretty-printed, as one text content, cut at
  `tool-result-max-size` characters; an `AIToolImage` result as an image content;
- returns a failure (`AIToolOutcome.Failure`) as an error result (`isError`) with its message.

Both SDK stacks run the handlers on the request thread - `immediateExecution(true)` on 2025; on
2026-07-28, the transport's blocking dispatch, as long as a handler returns `McpSyncResponse.result`,
never `streaming` - so that the security context set by the filters of the API is the caller's.

## Adding a write tool

1. Write it as an `AIWriteTool` bean in `ontrack-extension-ai` - not an `AITool`, which stays
   read-only by contract. It gives a `summarize(input)` for a human, the `project(input)` the
   action is about, and `destructive` for the MCP `destructiveHint`. A tool writing through GraphQL
   uses `YontrackToolSupport.mutate`, which runs the mutation **not** narrowed, and fails with the
   user errors of the payload.
2. Add its name to `MCPTools.WRITE_TOOLS`.
3. Cover it in `AgentActionIT` (an `EXECUTED` action, the entity created) and add it to
   `MCPServerWriteHttpIT`.

A write tool never runs directly: `MCPTools` hands every write call to
`AgentActionService.run`, the only entry point. It resolves the effective mode (`min(ceiling,
account mode)`, `READ_ONLY` for a read-only caller) on every call, refuses the write when the mode
is `READ_ONLY` - recording nothing. In `AUTO`, it records the action `APPROVED` (by the mode,
`DECIDED_BY` null), runs it through `AIToolExecutor.callWrite` (the timeout of the read tools, not
narrowed), marks it `EXECUTED` or `FAILED` and posts its event. It is not transactional: the record
is committed before the write runs.

In `CONFIRM` (#2305), it records the action `PENDING`, with its `EXPIRES` (`agent-actions.expiry`)
and the `ACTOR` of the call (V119), runs nothing, and returns `AgentActionPending` as the outcome -
the adapter adds the instructions for the model as a second text content. `approve(id)`:

- refuses an agent, a read-only caller, anyone but the owner (`OWNER_ID`) - an administrator too;
- refuses an expired action, marking it `EXPIRED` at once, and a requester now in `READ_ONLY`
  (resolved as the requester), leaving it `PENDING`;
- decides with a conditional `UPDATE ... WHERE STATUS = 'PENDING' AND EXPIRES > now`, so that two
  replicas never both decide - single use;
- checks the stored hash, then runs the stored call through `AuthenticationStorageService.withAccountId`,
  as the requester with its stored actor (an agent: its owner's grants, narrowed by `AgentPolicy`).

`AgentActionExpiryJob` (every minute, a cluster job) marks the overdue ones `EXPIRED`. Every
transition posts its event: `agent_action_approved`, `_rejected`, `_expired`, `_executed`, `_failed`.

`get_pending_action` is an `AITool` - read-only, in every mode - returning an action the caller asked
for itself (`ACCOUNT_ID`). It looks the service up through an `ObjectProvider`: the service runs the
write tools through the tool executor, which lists the tools.

The pages, their menu entries and the badge show only while an `AgentChannelAvailability` bean says
its channel is available - `MCPChannelAvailability`, in `ontrack-extension-mcp`: the flag and the
licence.

The tool list depends on the caller: the transports' context extractor (`MCPTools.transportContext`)
resolves the effective mode of the request (`MCPTools.CONTEXT_WRITE_MODE`), the caller's account and
whether it is an agent, and its `User-Agent`; `MCPTools.isVisible` hides the write tools unless the
mode is `CONFIRM` or `AUTO` - the tool filter on 2025, `McpSyncToolRepository.list` on 2026-07-28.
A hidden write tool is still found by a call, which `AgentActionService` refuses. The client name of
the actions is the `clientInfo` of the request's `_meta` on 2026-07-28, the `User-Agent` otherwise.
Nothing is kept between requests.

## Two protocol eras, one tool layer

`MCPTools` is protocol-neutral: the tool definitions (`MCPToolDefinition`), the calls returning an
`MCPToolResult` (text or image contents, error, the pending action of a confirm write), the
truncation, the `pending` response, the schema resource, and `answer` - the decision of a pending
action from the client. Each era has a thin adapter, and a tool is never defined twice:

| Era | Adapter | SDK stack |
|---|---|---|
| 2025 (`initialize`) | `MCP2025Adapter` | `io.modelcontextprotocol.server.McpServer.sync`, `WebMvcStatelessServerTransport` |
| 2026-07-28 | `modern/MCP2026Adapter` | `io.modelcontextprotocol.modern.server.McpServer`, `WebMvcModernServerTransport` |

The 2026-07-28 API of the SDK is marked unstable until its 3.0: keep it in the `modern` package, and
expect to rework it then (ADR 0027). Its `ToolsFeature` gets a no-op `JsonSchemaValidator` - the
input is validated by the tool layer, as `validateToolInputs(false)` does on 2025 - and its transport
`ServerHttpHeaderValidator.NOOP`: the `Origin` is checked in front of both eras (see *Requests*), and
the SDK's default validator would refuse any `Origin` and check the `Host`.

`MCPServerConfiguration.mcpRouterFunction` routes each `POST /mcp`: the `Mcp-Method` header or
`MCP-Protocol-Version: 2026-07-28` to the 2026-07-28 router function, anything else to the 2025 one;
the licence, `Origin` and `McpUse` filter stands in front of both. The 2026-07-28 server answers
`server/discover` (listing `2026-07-28`) and `-32022` to another version.

## Approval in the client (2026-07-28)

In `CONFIRM`, a write always first records its `PENDING` action (`AgentActionService.run`, whose
result carries the `AgentActionPending`). Then `MCP2026Adapter`, **only** when the request declares
form elicitation (`ctx.clientCapabilities().supportsElicitationForm()` - the SDK turns an
elicitation to a client without it into `-32603`), the caller is not an agent and
`MCPRequestStateCodec.available`, returns an `InputRequiredResult`: one form elicitation, key
`approval` - summary, tool, expiry, link; no field - with the action's id as `requestState`. Anything
else - 2025, no capability, an agent - gets the `pending` response.

The retry (`ctx.isRetry()`, the request state opened by the SDK) goes to `MCPTools.answer`: the
action must be the caller's (`findRequestedAction`) with the same tool and arguments hash; accept is
`AgentActionService.approve`, decline `reject`, cancel the `pending` response again (`findPending`);
an action no longer pending gives its status as `get_pending_action` does. The conditional update of
#2305 is the single-use guarantee: the codec has no replay protection.

`MCPRequestStateCodec` wraps the SDK's `HmacRequestStateCodec`: the key under
`mcp.request-state.hmac` in the `ConfidentialStore`, generated on first use (the precedent is the
instance key of the audit trail), bound to `MCPTools.CONTEXT_ACCOUNT_ID`, its TTL
`agent-actions.expiry`. With the read-only `secret` store and no key, it is not `available`: the
approval in the client is off, with a warning logged once, the store asked again every minute.

Nothing waits on the server: no polling, no session.

## Requests

`MCPServerConfiguration` exists only with `ontrack.config.extension.mcp.enabled=true`. Its router
function filters each request before either SDK stack, in this order: no `extension.ai` licence,
`404`; an `Origin` not allowed, `403` with a JSON-RPC error (`-32600`, `id` null); no `McpUse`, `403`.

The `Origin` check (`MCPOrigins`, #2306) is the MCP specification's defence against DNS rebinding:
no `Origin` is accepted (a non-browser client); a present one must equal, normalised to
`scheme://host[:port]` (lower case, default port dropped, path ignored), the UI URL
(`ontrack.config.url`) or an entry of `ontrack.config.extension.mcp.allowed-origins`. The `Host` is
not checked. There is no configured backend URL, and the base URL of the request is deliberately
not an allowed origin: under DNS rebinding, it is the attacker's origin - an operator adds the
backend URL to `allowed-origins` if a browser client is served from it. It is one filter rather
than the SDK's `DefaultServerTransportSecurityValidator` on each transport: that validator compares
exact strings and also checks the `Host` - the 2025 transport keeps its default, a no-op
`ServerTransportSecurityValidator`. The
`/.well-known/oauth-protected-resource*` metadata is not concerned.
Authentication is an access token Yontrack issued as the authorization server of its MCP clients
(ADR 0028, see *Authorization server* below), or an `X-Ontrack-Token` (agent session headers
included) - never a JWT of the identity provider. `ReadOnlyTokenSecurityFilter` lets a read-only token `POST /mcp`, the tools being
read-only.

Nothing is held between requests (ADR 0021): no MCP session, no `tools/list_changed`. The write
modes filter the list per request.

## Discovery

Spring Security serves RFC 9728 metadata for any resource server, at
`/.well-known/oauth-protected-resource/**`. An extension contributes an `OAuthProtectedResource`
bean (path, availability) and `OAuthProtectedResources` in `ontrack-ui`:

- answers `404` for the metadata of no available resource - so where the MCP server is disabled or
  unlicensed, no metadata exists;
- sets `resource` (`<request base URL>/mcp`, for the bare path too) and `authorization_servers`
  (the request base URL: Yontrack itself, ADR 0028);
- keeps the bearer token of a request on the path of a resource from the JWT decoder
  (`bearerTokenResolver`): `OAuthAccessTokenFilter` gives it to the `OAuthAccessTokenAuthenticator`
  of the extension, and answers `401` `invalid_token` when it refuses it;
- writes the `WWW-Authenticate: Bearer` header of a `401`, with `resource_metadata` only for a
  request on an available resource.

## Authorization server

`ontrack-extension-mcp`, package `oauth` (#2314, ADR 0028):

| Piece | Class |
|---|---|
| Metadata, registration, token, revocation (unauthenticated chain of their own, `404` unless enabled and licensed) | `MCPOAuthController`, `MCPOAuthWebSecurity` |
| Validation, approval and denial of an authorization request, codes, tokens, rotation, grants | `MCPOAuthService(Impl)` |
| Storage, hashes only (`MCP_OAUTH_CLIENTS`, `_GRANTS`, `_CODES`, `_TOKENS`) | `MCPOAuthRepository` |
| `/mcp` access tokens to an authentication (`ActorVia.OAUTH`), last use every 5 minutes | `MCPOAuthAccessTokenAuthenticator` |
| CIMD fetch (overall deadline, 64 KiB, no redirect, no private address) and validation; DCR validation | `MCPOAuthCIMDFetcher`, `MCPOAuthClientMetadata` |
| Redirect URIs, allow-list | `MCPOAuthRedirectUris` |
| Hourly purge of codes, tokens, dead grants, unused registrations, expired documents | `MCPOAuthPurgeJob` |
| GraphQL of the consent page and of the grant lists | `extension-mcp.graphqls`, `MCPOAuthGraphQLController`, `GQLTypeMCPOAuthGrant` |

`/oauth/authorize` is the consent page of the Next UI, which calls `mcpOAuthAuthorizationCheck` and
`approveMCPOAuthAuthorization` / `denyMCPOAuthAuthorization`. The GraphQL is there whatever the
flags: with the MCP server disabled, the grants are an empty list and a request is refused with
`temporarily_unavailable`. The settings are `ontrack.config.extension.mcp.oauth.*`
(`MCPConfigProperties.OAuthProperties`); `cimd.allow-http` and `cimd.allow-private-addresses` exist
for the tests only. `mcpOAuthAvailable` tells the UI whether the authorization server is served.
Switching `dcr.enabled` or `cimd.enabled` off cuts the clients of that kind off at once: their
refresh tokens are refused and their access tokens no longer authenticate.

## Dependencies

`io.modelcontextprotocol.sdk:mcp-core` and `mcp-json-jackson3` at the version
`org.springframework.ai:mcp-spring-webmvc` of the Spring AI BOM is built on (`mcpSdkVersion` in the
root `build.gradle.kts`): move them together with Spring AI. `mcp-json-jackson3` brings a
`json-schema-validator` lifting Jackson past the Spring Boot BOM: it is excluded, the build's own
being used. No `spring-ai-starter-*`, no `spring-ai-autoconfigure-*`.

`ontrack-ui` has both on its test classpath, with the same exclusion, for the SDK's 2026-07-28
client of `MCPServerModernHttpIT`. The KDSL acceptance tests speak the protocol themselves.

## Tests

| Test | Module | What |
|---|---|---|
| `YontrackToolsIT`, `AIToolCallIT` | `ontrack-extension-ai` | The tools and their output shapes, the AI assistant disabled |
| `YontrackAgentContextToolsIT` | `ontrack-ui` | The agent-context tools, which read the slots and the change log of extensions `ontrack-extension-ai` does not ship |
| `MCPServerHttpIT`, `MCPServerJwtHttpIT`, `MCPServerDisabledHttpIT` | `ontrack-ui` | Over HTTP: transport, permission, licence, discovery, IdP JWT refused, flag off |
| `MCPOAuthTokensTest`, `MCPOAuthRedirectUrisTest`, `MCPOAuthClientMetadataTest` | `ontrack-extension-mcp` | PKCE, hashing, redirect URIs and allow-list, CIMD documents and their cache |
| `MCPOAuthServiceIT`, `MCPOAuthDisabledIT` | `ontrack-extension-mcp` | Authorization through GraphQL, codes, rotation and replay, revocation, grants, cascade, purge |
| `MCPOAuthHttpIT` | `ontrack-ui` | The full flow over HTTP: metadata, DCR, CIMD served by the test, token, `/mcp`, revocation |
| `AgentPolicyFunctionsTest`, `ReadOnlyTokenPolicyTest` | `ontrack-ui`, `ontrack-model` | `McpUse` allowed to agents and read-only tokens |
| `ACCDSLMCPServer` | `ontrack-kdsl-acceptance` | An MCP client against the KDSL stack, token and Keycloak JWT |
| `AgentWriteModeTest`, `AgentWriteModeIT`, `AgentWriteModeSettingsCascIT` | `ontrack-extension-ai` | Mode resolution, the modes through GraphQL, the ceiling through CasC |
| `AgentActionIT` | `ontrack-extension-ai` | Each write tool in `auto`, refusals, events, the purge |
| `MCPServerWriteHttpIT` | `ontrack-ui` | The write tools over HTTP: listing per mode, a write recorded, the ceiling lowered |
| `ACCDSLMCPWriteModes` | `ontrack-kdsl-acceptance` | The write modes against the KDSL stack |
| `AgentActionConfirmIT` | `ontrack-extension-ai` | Confirm mode: pending, approval once, owner only, rejection, expiry, mode lowered, failure, agents, `get_pending_action`, audit, history |
| `ACCDSLMCPConfirmMode` | `ontrack-kdsl-acceptance` | `promote_build` pending over MCP, approved through GraphQL, then executed |
| `MCPRequestStateCodecTest`, `MCPRequestStateCodecIT` | `ontrack-extension-mcp` | The request state: key generated and shared through the store, bound to the account and tool, expiry, the read-only store |
| `MCPOriginsTest`, `MCPServerOriginHttpIT` | `ontrack-extension-mcp`, `ontrack-ui` | The `Origin` check: normalisation, and over HTTP on both eras - none, the UI URL, a configured origin accepted; a foreign one `403` |
| `MCPServerModernHttpIT` | `ontrack-ui` | The 2026-07-28 era with the SDK's modern client: discovery, tools per mode, accept / decline / cancel, replay, another account, expiry, no capability, agents, `-32022`, the checks in front |
| `ACCDSLMCPApprovalInClient` | `ontrack-kdsl-acceptance` | A 2026-07-28 client: `promote_build` form, accepted, executed in the retry |
| `agent-actions.spec.js`, `mobile.spec.js` | `ontrack-web-tests` | Approve and reject from the page, the badge, the mobile pending screen |
