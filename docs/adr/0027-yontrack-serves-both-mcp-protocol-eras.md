# Yontrack serves both MCP protocol eras; approval in the client uses multi round-trip requests

[ADR 0026](0026-yontrack-hosts-an-mcp-server.md) made Yontrack's MCP server stateless and left
approval in the MCP client (elicitation) to a spike. The spike (#2306) found that the MCP Java SDK
2.2.1 cannot do it on the 2025 protocol without state: its stateless transport sends one response
per request and refuses the client's answer, and its stateful transport keeps the session and the
pending answers in one replica's memory, against ADR 0021.

The 2026-07-28 protocol replaces server-initiated requests with **multi round-trip requests**
(MRTR): a tool returns an `InputRequiredResult` with a form and an opaque, signed `requestState`,
and the client retries the same call with the answer — on any replica. But many clients still speak
only the 2025 protocol, and the SDK serves each era with a separate stack. The decisions are in
`docs/grilling/2026-12-embedded-mcp/README.md`, *Re-specifying elicitation*.

## Decisions

**`/mcp` serves both eras.** A 2025 client keeps its `initialize` handshake and the stateless
server of 6.1. A request carrying the `Mcp-Method` header or `MCP-Protocol-Version: 2026-07-28`
goes to the SDK's 2026-07-28 server, which answers `server/discover` and returns `-32022` with the
supported versions to a version it does not speak. One path, one OAuth discovery document, the
licence and `McpUse` checks in front of both.

**One tool layer, two thin adapters.** The tools, the resource, the instructions and the write
modes are defined once, protocol-neutral; each era has an adapter mapping them to its SDK types.
Both eras offer exactly the same thing — except approval in the client.

**Approval in the client is an MRTR round, never a wait.** In `confirm` mode a write first records
its `pending` agent action. When the client declares form elicitation, the call returns a form
(summary, tool, expiry, link; accept or decline) with the action's id as `requestState`, signed
with a key kept in the `ConfidentialStore` — the same on every replica — bound to the calling
account and expiring with the action. The retry goes through the approval path of ADR 0026: accept
runs the action and returns its result in that call, decline rejects it, cancel leaves it pending.
A replayed or late retry returns the action's status and never runs it again. Agent accounts,
2025 clients and clients without form elicitation get the `pending` response and approve in
Yontrack. Nothing waits on the server.

## Consequences

- ADR 0026 is amended on one point: the answer to an elicitation reaches Yontrack as an MRTR retry,
  on the 2026-07-28 protocol only; on 2025 there is no approval in the client.
- The 2026-07-28 API of the Java SDK is marked unstable until 3.0: its adapter is kept small and is
  expected to change with it.
- Which clients approve in the client depends on their 2026-07-28 support; the user docs keep a
  dated list. Every client can approve on the *Agent actions* page.
- The Helm chart's Ingress needs no long read timeout for elicitation.

## Considered options

- **Stateful 2025 elicitation with a session store in the database.** Rejected: a hand-written
  transport and session store, the whole server stateful, against ADR 0021 and 0026.
- **Serve 2026-07-28 only.** Rejected: VS Code / Copilot Chat, Gemini CLI, Cline, Zed, Codex by
  default, clients on TS SDK 1.x — and some claude.ai connections, which use `initialize` without
  probing — could no longer connect.
- **Serve 2025 only and drop elicitation.** Rejected: claude.ai shows forms only on 2026-07-28, and
  the protocol is moving there.
- **Wait for the Java SDK 3.0.** Rejected: the adapter is small, and claude.ai benefits now.
