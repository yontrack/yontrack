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

## Re-specifying elicitation (2026-12-27)

The spike of #2306 ([comment](https://github.com/yontrack/yontrack/issues/2306#issuecomment-8124840261))
found that elicitation cannot run across replicas on the 2025 protocol with the MCP Java SDK 2.2.1
without in-memory state. A second session re-specified #2306 on the 2026-07-28 protocol and its
multi round-trip requests (MRTR). The outcome is
[ADR 0027](../../adr/0027-yontrack-serves-both-mcp-protocol-eras.md).

### Research

- **SDK.** 2.2.1 (the latest) ships a 2026-07-28 server stack (`io.modelcontextprotocol.modern.*`,
  `WebMvcModernServerTransport`) beside the 2025 one; no built-in dual-era router, but a router on
  the `Mcp-Method` header can send each request to its stack on one path. Per-request tool listing,
  resources, instructions and annotations are all there. `HmacRequestStateCodec` signs (does not
  encrypt) the state, binds it to a principal, the method and the tool, with a TTL; its default key
  is random per process. The 2026-07-28 API is marked unstable until 3.0.
- **Clients (2026-12).** On 2026-07-28 with a 2025 fallback: claude.ai, Claude Code (default),
  Copilot CLI, Windsurf/Devin, Goose, Python SDK 2.x, OpenAI Agents SDK. 2025 only: VS Code /
  Copilot Chat, Gemini CLI, Cline, Zed, TS SDK 1.x (and 2.x by default); Codex by default; Cursor
  only through the `-32022` path. claude.ai shows forms only on 2026-07-28; some of its connections
  use `initialize` without probing. The spec allows, and Anthropic's connector docs recommend, both
  eras on one endpoint.

### Decisions

| # | Topic | Decision |
|---|---|---|
| R1 | Issue | #2306 rewritten in place; the spike comment stays. |
| R2 | Approval path | The answer in the client goes through the same approve / reject logic as the page, owner check included. |
| R3 | Server wait | `elicitation-wait` and its polling dropped: the call returns the form at once. |
| R4 | Answers | Accept → approve and run, `executed` / `failed` in the same retry; decline → `REJECTED`; cancel → still `PENDING`, the `pending` response. |
| R5 | Who answers | The retry only when authenticated as the action's owner and matching its hash. |
| R6 | Agent accounts | No elicitation: the `pending` response, the owner approves in Yontrack. |
| R7 | Replay | A retry on a decided, expired or executed action returns its status; never runs twice. |
| R8 | Other clients | No form elicitation declared, or 2025: the behaviour of #2305, unchanged. |
| R9 | Form | Summary, tool, expiry, link; accept / decline; no free-form field. |
| R10 | Signing key | In the `ConfidentialStore`, generated on first use; when the store cannot hold one, elicitation is off, with a warning. |
| R11 | State | The pending action's id only, bound to the account id. |
| R12 | State lifetime | `agent-actions.expiry`. |
| R13 | Client name | `clientInfo` on 2026-07-28, `User-Agent` otherwise. |
| R14 | Tool layer | A protocol-neutral core, a thin adapter per era. |
| R15 | Validation | A no-op JSON Schema validator on 2026-07-28, as on 2025. |
| R16 | Eras | Both on `/mcp`; `server/discover` lists 2026-07-28. |
| R17 | Routing | `Mcp-Method` or `MCP-Protocol-Version: 2026-07-28` → 2026-07-28 stack, else 2025; licence (404) and `McpUse` (403) in front of both; `-32022` for an unsupported version. |
| R18 | SDK | The 2026-07-28 stack of 2.2.1 now, rework at 3.0 accepted. |
| R19 | Parity | Same tools, resource, instructions, annotations and write modes on both eras. |
| R20 | Tests | `*IT` with the SDK's 2026-07-28 client (accept, decline, cancel, replay, other account, expired, no capability, agent); a state sealed by one server opened by a fresh one; 2025 regression; KDSL accept end to end. |
| R21 | Records | ADR 0027 amending ADR 0026; this section. |
| R22 | User docs | Approval in the client needs a 2026-07-28 client with form elicitation; a dated list of clients; the page for the others. |
| R23 | Chart | yontrack-chart#224 drops the elicitation read timeout. |
| R24 | Done | Milestone 6.1; no demo seed; no mobile impact. |
