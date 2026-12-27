# Yontrack hosts an MCP server; agent writes are recorded and optionally confirmed

Until 6.1, an MCP client reached Yontrack only through `yontrack-mcp`, a sidecar calling the GraphQL
API with **one** token (`YONTRACK_TOKEN`) behind a shared server password: whoever connected acted
as that single account. [ADR 0025](0025-yontrack-calls-an-ai-model-itself.md) kept that path for
external agents, and made the in-app assistant read-only.

The `embedded-mcp` initiative (6.1) moves the MCP server into Yontrack, and lets agents write
through it under a mode chosen per user. The decisions are in
`docs/grilling/2026-12-embedded-mcp/README.md`.

## Decisions

**Yontrack hosts an MCP server.** A new extension, `ontrack-extension-mcp`, serves the Streamable
HTTP transport at `POST /mcp`, **stateless** (no MCP session held by a replica, ADR 0021). It is off
by default, behind its own static property `ontrack.config.extension.mcp.enabled` - distinct from
`ontrack.config.extension.ai.enabled`, since it calls no model - and covered by the `extension.ai`
licence. Its callers are the users themselves: an OIDC JWT obtained through the OAuth discovery
the endpoint publishes, or an `X-Ontrack-Token` (agent tokens included, with their session
headers). Access is the global function `McpUse`. `yontrack-mcp` stays, unchanged, for Yontrack 5
and for `stdio` clients.

**Read-only by default; writes are a mode.** For each account and each *channel* (`mcp` now,
`chat` later), the mode is `read-only`, `confirm` or `auto`. An administrator sets a ceiling (a
global setting, CasC included, default `read-only`); a user chooses within it (default
`read-only`); the owner of an agent account chooses for it. A read-only token is always
`read-only`. In no mode does an agent get more than its caller's permissions - and an agent's
are bounded by `AgentPolicy`.

**Reads and writes are distinct kinds of tool.** `AITool` stays read-only by contract, run under
`asReadOnly`, and `graphql_query` with it, in every mode: an arbitrary mutation cannot be summarised
for a human to confirm. A write tool is a separate kind, with a summary of the action it would
take; it is offered only when the mode allows writes, and runs as the caller without the read-only
narrowing.

**Every agent write is an agent action.** In `auto` mode, the write runs and is recorded as
`executed` (or `failed`). In `confirm` mode it is recorded as `pending`, bound to the hash of the
tool and its arguments, single-use, expiring, approvable by its requester only (the owner, for an
agent); **Yontrack**, not the model, runs the stored call on approval. The model can never approve:
an approval is a user's action in the UI, or an answer to an MCP elicitation that goes through the
same approval path, in the database. Transitions post events; records are kept 30 days.

**The engine is shared with a future in-app chat.** Mode resolution, the write-tool kind and the
agent-action store live in `ontrack-extension-ai`, usable with the AI assistant disabled. A chat
would add a channel and a way to suspend a turn while an action is pending, not a second
confirmation mechanism.

## Consequences

- ADR 0025 stands for the assistant, which stays read-only; it is amended on one point: external
  agents may now write through Yontrack's own MCP server, not only through `yontrack-mcp` and the
  GraphQL mutations.
- Approving from a phone is a use case: the pending actions have a mobile page.
- Elicitation cannot run on a stateless MCP server as such; correlating the client's answer through
  the database is its own piece of work.

## Considered options

- **Keep the sidecar only.** Rejected: one shared identity for every user, an OAuth layer of its own
  losing its tokens on restart, and a second schema to keep in step.
- **Rely on the client's own approval prompt** (tool annotations). Rejected as the confirmation:
  clients can auto-approve. The annotations are still set.
- **A two-step `propose` / `confirm` tool pair.** Rejected: the model could call both.
- **One flag with the AI assistant.** Rejected: the assistant's flag requires a model provider,
  which an MCP-only instance has no use for.
