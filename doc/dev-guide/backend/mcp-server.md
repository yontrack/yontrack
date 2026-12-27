# The MCP server: how a tool becomes an MCP tool

Yontrack serves MCP itself (ADR 0026, #2303): `ontrack-extension-mcp`, on the official MCP Java
SDK, a **stateless** server on the WebMVC Streamable HTTP transport, at `POST /mcp`. The user docs
are `ontrack-docs/docs/content/mcp/`.

## Layers

| Layer | Module | Classes |
|---|---|---|
| Tools | `ontrack-extension-ai` | `AITool` beans, `AIToolRegistry`, `AIToolExecutor.call` |
| The Yontrack tools (the sidecar's set) | `ontrack-extension-ai` | `tool/yontrack/*`, `YontrackToolSupport` |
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

## Requests

`MCPServerConfiguration` exists only with `ontrack.config.extension.mcp.enabled=true`. Its router
function filters each request before the SDK: no `extension.ai` licence, `404`; no `McpUse`, `403`.
Authentication is the API's: an OIDC JWT, or an `X-Ontrack-Token` (agent session headers
included). `ReadOnlyTokenSecurityFilter` lets a read-only token `POST /mcp`, the tools being
read-only.

Nothing is held between requests (ADR 0021): no MCP session, the tool list the same for every
request, no `tools/list_changed`. A mode changing the tools per caller - the write modes - filters
the list per request.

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
