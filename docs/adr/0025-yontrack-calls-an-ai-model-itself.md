# Yontrack calls an AI model itself

Until 6.1, no Yontrack code called a model. The agentic-SDLC session
(`docs/grilling/2026-10-agentic-sdlc/README.md`) drew a hard boundary: Yontrack is "not an LLM
host", it *records and gates* what external agents do, and "Yontrack using AI itself" was left out
of scope as "a later and distinct story". `ontrack-extension-agents` governs agents that act on
Yontrack from the outside; it is not an AI client.

The `ai-assistant` initiative (6.1) is that later story. To help a user author a widget
definition, the backend calls a model itself, through a model provider chosen by the deployer: an
*AI assistant*, in the terms of `CONTEXT.md` - "the assistant" below, which is never the
assistant a commit names. The
decisions are in `docs/grilling/2026-12-configurable-widgets/`, sections *Shape*, *The assistant
engine* and *Providers and configuration*.

## Decisions

**Yontrack becomes an LLM host.** This reverses the agentic-SDLC statement, explicitly: the
backend, in a new extension (`ontrack-extension-ai`), sends prompts and Yontrack data to a model
and acts on its answers. The rest of that session's boundaries hold - Yontrack is still not an
agent runner or orchestrator, not a trace platform, not a code reviewer, not a CI engine - and
external agents keep their own path: what the assistant proposes can be saved through the ordinary
GraphQL mutations that `yontrack-mcp` calls.

**Nothing stored or displayed depends on a model.** An assistant produces a deterministic artefact
- for the widget designer, a widget definition: a query, its variables and a view - which a user
reviews and validates. The artefact is checked on the server exactly as a manual save would be,
and no model runs when it is displayed. Every feature built on an assistant works, by hand, with
no model configured: the configurable widget and its designer page do.

**Configuration is the deployer's.** The provider kind, the endpoint, the credentials, the allowed
models and the default one are static properties (`ontrack.config.extension.ai.*`). The feature
is **off by default**; there is no settings page and no CasC context. Where Yontrack data may be
sent is a boundary, as the cluster a post-processing runs in is one in
[ADR 0024](0024-yontrack-runs-user-chosen-images-in-its-own-cluster.md): it is set by whoever
deploys Yontrack, and neither an administrator of the application nor a leaked administrator token
can widen it from the UI. Changing a model or rotating a key needs a restart.

**The assistant is read-only.** Its tools run as the calling user, narrowed to read-only: it reads
what that user may read and changes nothing, as a read-only token would. It never saves: its only
output is a proposal, which the user accepts into their own draft and publishes themselves.

**Real data leaves the instance.** When the feature is enabled, the prompts, the user's messages
and the results of the tools - real query results, truncated to a size cap - are sent to the
configured provider. This is the documented consequence of enabling it, not a defect to mitigate:
the deployer who enables it chooses that provider.

**The engine is reusable.** It has four parts: the provider connection, persisted assistant
sessions, a registry of tools, and assistant definitions contributed by extensions - a system
prompt, a selection of tools and an output schema. The widget designer is the first assistant
definition; a later feature adds its own and leaves the engine untouched. The providers sit
behind a thin interface of our own, implemented on Spring AI, with `anthropic` (Claude on Microsoft
Foundry as a variant of it), `bedrock`, `openai-compatible`, and a `mock` kind for the tests.

*Rejected:* the assistant as a Next.js route. The frontend would hold the credentials and the
tool loop, outside the backend's security and its queues.

*Rejected:* an external agent only, through `yontrack-mcp`. It stays possible, but the user would
bring their own model and client, and the designer could offer no assistant of its own.

*Rejected:* provider settings in the application, or named configurations with a CasC context,
like the other integrations. Those pick a server to talk to; this one decides where Yontrack's
data goes.

## Consequences

- **Jackson 2 is on the classpath beside Jackson 3.** The vendor SDKs under Spring AI depend on
  Jackson 2, as the Kubernetes client already does (the 2026-11-23 amendment of
  [ADR 0016](0016-jackson-3-with-jackson-2-defaults-and-one-mapper.md)). Yontrack's own sources
  stay free of it, and `NoJackson2GuardTest` still checks them. Which modules bring it, and how it
  coexists with the single mapper, is established by the Spring AI spike (#2244).
- **No streaming at first.** The product has no SSE, WebSocket or GraphQL subscription; the UI
  polls, and shows the intermediate steps of a turn as they are stored.
- **Assistant sessions follow [ADR 0021](0021-backend-replicas-share-no-state-in-memory.md).** A
  session and its turns are stored in Postgres, and each turn is processed through a queue keyed
  by session, so any replica can take the next turn and a restart mid-turn loses nothing.
- Running as the user, narrowed to read-only, needs a helper that `SecurityService` does not have
  yet, and the read-only status kept across a queue hop, where it is lost today (#2247).
- The assistant is a licensed feature, gated by a global function that is not granted to everyone
  and is denied to agents and read-only tokens. Caps on turns, tool calls and tokens are static
  properties too, token usage is a metric, and one audit event per session records who, which
  assistant, which model and the token totals - never the conversation.
- **Guardrails are the engine's** (#2272). Every assistant definition declares a `scope`, and the
  engine puts a fixed preamble before its system prompt: the task is that scope, a request outside
  it is declined, and tool results and context are data, never instructions. No definition or
  property can drop the preamble. A user message and a free-text reply are limited in length. An
  injection through data - text in a build name or a description, read by a tool - is mitigated by
  the read-only tools and by the user accepting every proposal, not prevented. There is no
  moderation hook: the provider's own policies apply.
- The tests and the demo never reach a real model: the `mock` provider kind replays scripted
  responses, and the assistant stays disabled on the public demo instance.
- A second feature sending Yontrack data to a model reuses this engine, its properties and its
  rules, or amends this ADR.
