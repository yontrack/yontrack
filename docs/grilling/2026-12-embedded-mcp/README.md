# Embedded MCP server — grilling session

Grilling session of 2026-12-27 on moving the MCP server of `yontrack-mcp` into Yontrack, behind a
flag, read-only by default with an optional write mode — with confirmation (the default) or
automatic — designed so that a future in-app chat reuses the same modes. The outcome is
[ADR 0026](../../adr/0026-yontrack-hosts-an-mcp-server.md) and the `initiative: embedded-mcp`
issues: four in `yontrack/yontrack` (milestone 6.1) and one in `yontrack/yontrack-chart`
(milestone 6.x), whose bodies are the specification.

## The request

`yontrack/yontrack-mcp` (TypeScript, MCP SDK) is a sidecar: it calls the GraphQL API with one
`YONTRACK_TOKEN` (`src/client.ts`), behind an OAuth layer checking a shared server password
(`src/auth.ts`), tokens in memory, clients in a JSON file. Everyone connected acts as one account.
It probes the schema to tell Yontrack 5 from 6, and guards `graphql_query` by refusing queries that
*start with* `mutation`.

## Research

- **Flags.** `ontrack.config.extension.ai.enabled` (static, off by default) plus the `extension.ai`
  licence plus `AssistantUse` gate the assistant. Enabling it requires a `provider` and `models`
  at startup (`AIConfigValidationTest`).
- **Tools.** `AIToolRegistry` collects `AITool` beans, "read-only by contract, and cannot opt out",
  run under `SecurityService.asReadOnly`, with `tool-timeout` and `tool-result-max-size`.
- **Authentication.** `WebSecurityConfig.apiWebSecurity`: stateless, OIDC JWT resource server
  (Keycloak, Auth0, Entra documented), then `TokenSecurityFilter` (`X-Ontrack-Token`),
  `ReadOnlyTokenSecurityFilter`, `WebSecurityFilter`. A read-only token is bounded by
  `ReadOnlyTokenPolicy`.
- **Agents.** `Account.kind` is `HUMAN` or `AGENT`; an agent has an `owner`; its rights are the
  owner's intersected with `AgentPolicy.allowedFunctions`. `AssistantUse` is denied to agents and
  read-only tokens. Agent session headers: `X-Yontrack-Agent-Session(-Link)`.
- **Preferences.** `Preferences` is a fixed data class of UI choices, saved by the frontend.
- **SDK.** No MCP SDK in the build; Spring AI 2.1.1 is used without starters.
- **Notifications.** Channels are driven by event subscriptions; there is no per-user inbox.
- **Chart.** The Ingress routes `/graphql`, `/hook`, … to the backend and `/` to the frontend.

## Decisions

| # | Question | Decision |
|---|---|---|
| Q1 | Scope | An initiative of 4 issues in 6.1 (read-only server; modes and auto writes; confirm mode; elicitation), plus a chart issue. |
| Q2 | The sidecar | Kept unchanged in 6.1, for Yontrack 5 and `stdio`. Deprecation revisited when 5 is out of support. |
| Q3 | Tool parity | Same names, inputs and outputs as the sidecar, Yontrack 6 behaviour only (no probing). |
| Q4 | `graphql_query` | Always under `asReadOnly`, in every mode. Writes only through dedicated write tools. |
| Q5 | Mode granularity | An admin ceiling and a per-user choice, **per channel** (`mcp` now, `chat` later); user default `read-only`. |
| Q6 | Confirmation surfaces | Baseline: a pending-actions page and an approval mutation. Elicitation on top, in its own issue. |
| Q7 | Expiry, notification | 10 minutes by default, configurable. A top-bar count of the user's pending actions; no mail or Slack in 6.1. |
| Q8 | Write tools | The sidecar's: `create_project`, `create_branch`, `create_build`, `create_validation_stamp`, `create_validation_run`, `create_promotion_level`, `promote_build`, `set_build_links`. |
| Q9 | Outcome for the model | A write in `confirm` mode returns `{status: "pending", id, summary, url, expiresAt}`; a read tool `get_pending_action(id)` returns the status and, once run, the result or error. |
| Q10 | Running an approved action | Yontrack runs the stored call with the stored arguments, as the requester, at approval; a failure is recorded as `failed`. Only the requester approves. |
| Q11 | Audit | One store of *agent actions* for both modes (`auto` records `executed`/`failed`); 30-day retention, purged by a cluster job. |
| Q12 | UI | User menu *Agent actions*: *Pending* (summary, tool, arguments, client, agent session link, expiry, Approve/Reject) and *History* (7 days, filtered by status). Badge in the top bar. |
| Q13 | Transport | Stateless Streamable HTTP; tool list computed per request from the mode; no `tools/list_changed`; a write no longer allowed is refused with a clear message. |
| Q14 | Elicitation and replicas | The pending action is always created first; an elicitation answer, on any replica, goes through the same approval path; the waiting call polls the database up to a timeout, then returns the result or `pending`. |
| Q15 | Events | One per transition (approved, rejected, expired, executed, failed), on the project when there is one. No notification configured by default. |
| Q16 | ADR | ADR 0026, amending ADR 0025 on the external-agent path only. |
| Q17 | Ceiling | A global setting, editable in the UI and through CasC, default `read-only`. |
| Q18 | Licence | Covered by the `extension.ai` licence. |
| Q19 | Module | `ontrack-extension-mcp` for the transport and the MCP adapters; the tool layer (registry, write-tool kind, mode resolution, agent-action store) in `ontrack-extension-ai`, working with the AI assistant disabled. |
| Q20 | Identities | OIDC JWT through OAuth discovery (`/.well-known/oauth-protected-resource`, pointing at the configured IdP; documented client registration per IdP) and `X-Ontrack-Token` (agent session headers kept). A read-only token is always `read-only`. |
| Q21 | Agent accounts | The owner sets the agent's mode, within the ceiling, on the agent's admin page; the owner approves its pending actions. `AgentPolicy` still applies. |
| Q22 | Storing the mode | A dedicated store (account × channel) and mutation, not `Preferences`; chosen on the profile page. |
| Q23 | Protocol library | The official MCP Java SDK, stateless server with the WebMVC transport, at the version aligned with the Spring AI BOM, without Spring AI MCP starters. The elicitation issue starts with a spike. |
| Q24 | Endpoint, limits | `POST /mcp` on the backend; `tool-timeout` and `tool-result-max-size` reused; `yontrack://schema` resource served. A follow-up issue in `yontrack-chart`. |
| Q25 | Mobile | A mobile pending-actions page (Approve/Reject, no history) and the same badge, in the confirm-mode issue. |
| Q26 | Demo seed | The seed enables the server (ceiling `confirm`) and calls it with an agent token: some auto actions in the history, one left pending. The public demo instance keeps the ceiling at `read-only`. |
| Q27 | Admin audit | A read-only view of everyone's agent actions behind a new global function `AgentActionsAudit`, granted to administrators. |
| Q28 | Flag | A distinct static property `ontrack.config.extension.mcp.enabled`, off by default, not requiring a model provider. |
| Q29 | `off` ceiling | Dropped: the distinct flag, off by default, already prevents a surprise on upgrade. The ceiling is `read-only` / `confirm` / `auto`. |
| Q30 | Permission | A new global function `McpUse`, granted by `AI_ASSISTANT_USER` and Administrator, allowed by `AgentPolicy` and `ReadOnlyTokenPolicy`. |
| Q31 | Module layout | Confirmed as in Q19, behind `ontrack.config.extension.mcp.enabled`. |
| Q32 | Chart issue | `mcp.enabled` value, Ingress routes for `/mcp` and `/.well-known/oauth-protected-resource`, `mcp.ceiling` through CasC, an optional `yontrack-mcp` Keycloak client (public, PKCE), a README section on connecting clients. Depends on the read-only server issue. |
| Q33 | Breakdown | 1 read-only server → 2 modes and auto writes → 3 confirm mode → 4 elicitation, as native dependencies; chart issue depending on 1. The in-app chat has no issue yet. |
