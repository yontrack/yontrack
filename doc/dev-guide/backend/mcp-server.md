# The MCP server: how a tool becomes an MCP tool

Yontrack serves MCP itself (ADR 0026, #2303): `ontrack-extension-mcp`, on the official MCP Java
SDK, a **stateless** server on the WebMVC Streamable HTTP transport, at `POST /mcp`. The user docs
are `ontrack-docs/docs/content/mcp/`.

## Layers

| Layer | Module | Classes |
|---|---|---|
| Tools | `ontrack-extension-ai` | `AITool` beans, `AIToolRegistry`, `AIToolExecutor.call` |
| The Yontrack tools (the sidecar's set) | `ontrack-extension-ai` | `tool/yontrack/*`, `YontrackToolSupport` |
| Write modes, write tools, agent actions (#2304) | `ontrack-extension-ai` | `agent/*` (`AgentWriteModeService`, `AgentActionService`), `AIWriteTool`, `AIWriteToolRegistry`, `tool/yontrack/YontrackWriteTools` |
| Confirm mode: pending actions, approval, expiry, audit (#2305) | `ontrack-extension-ai` | `AgentActionService.approve/reject/expire`, `AgentActionExpiryJob`, `AgentActionController`, `GetPendingActionYontrackTool`, `AgentActionsAudit`, `AgentChannelAvailability` |
| MCP adapter, transport, licence and permission | `ontrack-extension-mcp` | `MCPServerConfiguration`, `MCPToolAdapter`, `McpUse` |
| Authentication, discovery metadata | `ontrack-ui` | `WebSecurityConfig`, `OAuthProtectedResources`, `OAuthProtectedResource` (model) |

The tool layer is shared with the AI assistant ([AI engine](ai-engine.md)) and **works with
`ontrack.config.extension.ai.enabled=false`**: no bean it needs is `@ConditionalOnAIEnabled`. Keep it
so - `YontrackToolsIT` and `AIToolCallIT` run with the assistant disabled.

## Adding an MCP tool

1. Write the tool as an `AITool` bean in `ontrack-extension-ai` - read-only by contract, as for the
   assistant. A tool reading through GraphQL uses `YontrackToolSupport.query`, which runs the query
   in-process as the user narrowed to read-only, and fails with the messages of the GraphQL errors.
   Throw `AIToolException` for a failure the client is told about.
2. Add its name to `MCPToolAdapter.TOOLS`. The MCP server exposes only the tools listed there, not
   every registered `AITool`; a name not registered stops the startup.
3. Cover it in an `*IT` calling `AIToolExecutor.call` as a user narrowed to read-only - in
   `ontrack-ui` when it reads fields of other extensions - and add it to the list of `MCPServerHttpIT`.

The adapter gives the MCP tool the name, description and input schema of the `AITool`, and the
`readOnlyHint` annotation. A call:

- runs through `AIToolExecutor.call` - the input validated against the schema by `AIToolRegistry`
  (the SDK's validation is off), the `tool-timeout`, a virtual thread carrying the security context -
  inside `SecurityService.asReadOnly`, always;
- returns the JSON of the result, pretty-printed, as one text content, cut at
  `tool-result-max-size` characters; an `AIToolImage` result as an image content;
- returns a failure (`AIToolOutcome.Failure`) as an error result (`isError`) with its message.

The SDK runs the handlers on the request thread (`immediateExecution(true)`): the security context
set by the filters of the API is the caller's.

## Adding a write tool

1. Write it as an `AIWriteTool` bean in `ontrack-extension-ai` - not an `AITool`, which stays
   read-only by contract. It gives a `summarize(input)` for a human, the `project(input)` the
   action is about, and `destructive` for the MCP `destructiveHint`. A tool writing through GraphQL
   uses `YontrackToolSupport.mutate`, which runs the mutation **not** narrowed, and fails with the
   user errors of the payload.
2. Add its name to `MCPToolAdapter.WRITE_TOOLS`.
3. Cover it in `AgentActionIT` (an `EXECUTED` action, the entity created) and add it to
   `MCPServerWriteHttpIT`.

A write tool never runs directly: `MCPToolAdapter` hands every write call to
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

The tool list depends on the caller: the transport's context extractor resolves the effective mode
of the request (`MCPToolAdapter.CONTEXT_WRITE_MODE`) and its `User-Agent` (the client name of the
actions), and a tool filter (`MCPToolAdapter.isVisible`) hides the write tools unless the mode is
`CONFIRM` or `AUTO`. Nothing is kept between requests.

## Requests

`MCPServerConfiguration` exists only with `ontrack.config.extension.mcp.enabled=true`. Its router
function filters each request before the SDK: no `extension.ai` licence, `404`; no `McpUse`, `403`.
Authentication is the API's: an OIDC JWT, or an `X-Ontrack-Token` (agent session headers
included). `ReadOnlyTokenSecurityFilter` lets a read-only token `POST /mcp`, the tools being
read-only.

Nothing is held between requests (ADR 0021): no MCP session, no `tools/list_changed`. The write
modes filter the list per request.

## Discovery

Spring Security serves RFC 9728 metadata for any resource server, at
`/.well-known/oauth-protected-resource/**`. An extension contributes an `OAuthProtectedResource`
bean (path, availability) and `OAuthProtectedResources` in `ontrack-ui`:

- answers `404` for the metadata of no available resource - so where the MCP server is disabled or
  unlicensed, no metadata exists;
- sets `resource` (`<request base URL>/mcp`, for the bare path too) and `authorization_servers` (the
  configured issuer);
- writes the `WWW-Authenticate: Bearer` header of a `401`, with `resource_metadata` only for a
  request on an available resource.

## Dependencies

`io.modelcontextprotocol.sdk:mcp-core` and `mcp-json-jackson3` at the version
`org.springframework.ai:mcp-spring-webmvc` of the Spring AI BOM is built on (`mcpSdkVersion` in the
root `build.gradle.kts`): move them together with Spring AI. `mcp-json-jackson3` brings a
`json-schema-validator` lifting Jackson past the Spring Boot BOM: it is excluded, the build's own
being used. No `spring-ai-starter-*`, no `spring-ai-autoconfigure-*`.

## Tests

| Test | Module | What |
|---|---|---|
| `YontrackToolsIT`, `AIToolCallIT` | `ontrack-extension-ai` | The tools and their output shapes, the AI assistant disabled |
| `YontrackAgentContextToolsIT` | `ontrack-ui` | The agent-context tools, which read the slots and the change log of extensions `ontrack-extension-ai` does not ship |
| `MCPServerHttpIT`, `MCPServerJwtHttpIT`, `MCPServerDisabledHttpIT` | `ontrack-ui` | Over HTTP: transport, permission, licence, discovery, JWT, flag off |
| `AgentPolicyFunctionsTest`, `ReadOnlyTokenPolicyTest` | `ontrack-ui`, `ontrack-model` | `McpUse` allowed to agents and read-only tokens |
| `ACCDSLMCPServer` | `ontrack-kdsl-acceptance` | An MCP client against the KDSL stack, token and Keycloak JWT |
| `AgentWriteModeTest`, `AgentWriteModeIT`, `AgentWriteModeSettingsCascIT` | `ontrack-extension-ai` | Mode resolution, the modes through GraphQL, the ceiling through CasC |
| `AgentActionIT` | `ontrack-extension-ai` | Each write tool in `auto`, refusals, events, the purge |
| `MCPServerWriteHttpIT` | `ontrack-ui` | The write tools over HTTP: listing per mode, a write recorded, the ceiling lowered |
| `ACCDSLMCPWriteModes` | `ontrack-kdsl-acceptance` | The write modes against the KDSL stack |
| `AgentActionConfirmIT` | `ontrack-extension-ai` | Confirm mode: pending, approval once, owner only, rejection, expiry, mode lowered, failure, agents, `get_pending_action`, audit, history |
| `ACCDSLMCPConfirmMode` | `ontrack-kdsl-acceptance` | `promote_build` pending over MCP, approved through GraphQL, then executed |
| `agent-actions.spec.js`, `mobile.spec.js` | `ontrack-web-tests` | Approve and reject from the page, the badge, the mobile pending screen |
