# Configurable widgets and the AI assistant — issue breakdown

Breakdown of [README.md](README.md) into agent-sized issues, drafted on 2026-12-06; the issues were
created on 2026-12-19.

Two initiatives:

- `initiative: configurable-widgets` — issues **W1–W15**. Ships alone.
- `initiative: ai-assistant` — issues **A1–A15**. Depends on the first.

Unless stated otherwise, every issue carries its initiative label, `status:todo`, `ready-for-agent`
and `type: enhancement`, milestone `6.1`, repository `yontrack`, base `main`. A15 lives in
`yontrack-chart`, with `enhancement` and milestone `6.x`.

Dependencies are recorded as native GitHub dependencies and as a *Depends on* line at the top of
each body. The *Decisions* column names the sections of the README an issue implements.

## Initiative: configurable-widgets

| # | GitHub | Issue | Scope | Decisions | Depends on |
|---|--------|-------|-------|-----------|------------|
| W1 | [#2228](https://github.com/yontrack/yontrack/issues/2228) | CONTEXT.md: dashboard, widget, widget definition, view, block | Glossary entries, including the two existing terms that have none. Docs-only, `[skip ci]`. | Delivery | — |
| W2 | [#2229](https://github.com/yontrack/yontrack/issues/2229) | Widget definitions: model, storage, draft and published states, GraphQL | Entity with name, description, query, typed variables, view; private and shared scopes; a draft beside a published definition; automatic save of a draft; permissions on the three dashboard functions; name uniqueness rule. No validation of content yet. | The widget definition; Permissions and consistency | W1 |
| W3 | [#2230](https://github.com/yontrack/yontrack/issues/2230) | Block registry and the view schema | Backend block component (key, JSON schema of options), contributed by any extension; the binding model (JSON Pointer, repeat, named formatters and transforms); one aggregated JSON schema, exposed over GraphQL and on the Resources page. | The view | W1 |
| W4 | [#2231](https://github.com/yontrack/yontrack/issues/2231) | Publishing a definition: server-side validation of the query and the view | Query parses against the schema, is a query (no mutation, no subscription), is within the depth and complexity limits; view validates against the aggregated schema; variables used are declared. Also callable without publishing, for the designer and the assistant. | Running the query; The widget definition | W2, W3 |
| W5 | [#2232](https://github.com/yontrack/yontrack/issues/2232) | View renderer and the first blocks: stat, text, list, table, entity link | Frontend renderer with bindings, formatters and transforms; blocks loaded by key; placeholder for an unknown block. | The view | W3 |
| W6 | [#2233](https://github.com/yontrack/yontrack/issues/2233) | Chart blocks: line, bar, pie | On recharts, with the existing chart theme. | The view | W5 |
| W7 | [#2234](https://github.com/yontrack/yontrack/issues/2234) | Promotion and validation status badge blocks | Reusing the existing display primitives. | The view | W5 |
| W8 | [#2235](https://github.com/yontrack/yontrack/issues/2235) | The configurable widget on a dashboard | One generic widget whose config is a definition and its variable values; lists published definitions in "add widget"; form with typed inputs and entity selectors; runs the query as the viewer and refuses a non-query at render; configuration notice when values no longer match the variables. | The widget definition; Running the query; Permissions and consistency | W2, W5 |
| W9 | [#2236](https://github.com/yontrack/yontrack/issues/2236) | Dashboards and definitions stay consistent | A shared dashboard uses only shared definitions, and sharing offers to share them; a definition in use cannot be deleted, the refusal giving a count only. | Permissions and consistency | W8 |
| W10 | [#2237](https://github.com/yontrack/yontrack/issues/2237) | Widget library page | User menu entry; published definitions and own drafts; share, delete, open in the designer. | The designer page; Permissions and consistency | W2 |
| W11 | [#2238](https://github.com/yontrack/yontrack/issues/2238) | Designer page: manual editor with live preview | Tabs for query, variables and view; preview with sample variable values; validation messages from W4; automatic draft save; publish. Reached from the library and from "add widget → create new". | The designer page; The widget definition | W4, W8, W10 |
| W12 | [#2239](https://github.com/yontrack/yontrack/issues/2239) | Dashboard YAML export and import embed widget definitions | `dashboardAsYaml` embeds the definitions used, by name; `applyDashboards` creates or updates them. | Permissions and consistency | W4, W8 |
| W13 | [#2240](https://github.com/yontrack/yontrack/issues/2240) | KDSL: widget definitions and acceptance tests | KDSL client for definitions; scenarios for draft, publish, sharing, deletion refusal, export and import. | Testing, demo, mobile | W9, W12 |
| W14 | [#2241](https://github.com/yontrack/yontrack/issues/2241) | Demo seed: shared widget definitions on the demo dashboard | Two or three definitions, with fixed identifiers, placed on "Yontrack demo"; reset handles them. | Testing, demo, mobile | W6, W7, W13 |
| W15 | [#2242](https://github.com/yontrack/yontrack/issues/2242) | User documentation: configurable widgets | `ontrack-docs` page and nav entry: definitions, variables, blocks, bindings, the designer, export. Not `[skip ci]`. | — | W11, W12 |

W1 can start at once; W2 and W3 follow in parallel. W1 is docs-only (`[skip ci]`).

Mobile: every UI issue states "no mobile impact — there is no mobile dashboard".

## Initiative: ai-assistant

| # | GitHub | Issue | Scope | Decisions | Depends on |
|---|--------|-------|-------|-----------|------------|
| A1 | [#2243](https://github.com/yontrack/yontrack/issues/2243) | ADR: Yontrack hosts an LLM; CONTEXT.md: assistant, assistant session | Reverses the agentic-SDLC statement; records the deployer-only configuration, the read-only rule and the data sent to the provider. Docs-only, `[skip ci]`. | Shape; The assistant engine; Providers and configuration | — |
| A2 | [#2244](https://github.com/yontrack/yontrack/issues/2244) | Spike: Spring AI 2.1 on Boot 4.1 with Jackson 3 | Establishes the open points: which modules bring Jackson 2 and how it coexists with the single mapper (ADR 0016); whether token usage metrics come from Spring AI; programmatic construction of one chat model. Outcome written into A1's ADR or a dev-guide page. | Providers and configuration; Open points | — |
| A3 | [#2245](https://github.com/yontrack/yontrack/issues/2245) | `ontrack-extension-ai`: static configuration, provider interface, `mock` provider, licensed feature | `ontrack.config.extension.ai.*` (off by default, provider kind, endpoint, credentials, allowed models, default); our own thin interface; the scripted `mock` provider enabled by a property; the licensed feature; a GraphQL field telling the UI whether the assistant is available and which models are listed. | Providers and configuration; Shape | A1, A2 |
| A4 | [#2246](https://github.com/yontrack/yontrack/issues/2246) | Providers: `anthropic` (incl. Claude on Foundry), `bedrock`, `openai-compatible` | On Spring AI, selected by property; Claude on Foundry as a variant of `anthropic`; outbound HTTP conventions; tests with mocked HTTP. | Providers and configuration | A3 |
| A5 | [#2247](https://github.com/yontrack/yontrack/issues/2247) | Run as the current user, narrowed to read-only | A security helper for it, and the read-only status preserved across a queue hop. Core change, no dependency on the extension. | The assistant engine | — |
| A6 | [#2248](https://github.com/yontrack/yontrack/issues/2248) | Global function for using the assistant | New function, held by administrators and grantable through a role, not granted to all; denied in the agent and read-only token policies; exposed to the UI as an authorization. | Access, caps and audit | A3 |
| A7 | [#2249](https://github.com/yontrack/yontrack/issues/2249) | Assistant sessions: storage, queue per session, GraphQL | Flyway tables for sessions and turns; a queue processor keyed by session; start, send a turn, poll; owner-only visibility; choice of model when several are listed. | Sessions | A3, A5, A6 |
| A8 | [#2250](https://github.com/yontrack/yontrack/issues/2250) | Tool registry, assistant definitions and the turn loop | Tools and assistant definitions contributed by extensions (system prompt, tool selection, output schema); the tool-calling loop of a turn, each step stored as it happens; tools run read-only as the session owner. | The assistant engine | A7 |
| A9 | [#2251](https://github.com/yontrack/yontrack/issues/2251) | Caps, metrics, audit event and retention | Static caps (turns per session, tool calls per turn, tokens per turn, daily token budget per user); token metrics; one audit event per session without content; cleanup job after 30 days without a turn. | Access, caps and audit; Sessions | A8 |
| A10 | [#2252](https://github.com/yontrack/yontrack/issues/2252) | Core tools: explore the schema, look up an entity, run a query | Search types and fields, describe a type, entity lookup by name, in-process query execution with the limits applying and the result truncated to a size cap. | The assistant engine | A5, A8 |
| A11 | [#2253](https://github.com/yontrack/yontrack/issues/2253) | The widget-designer assistant | Its assistant definition; a tool listing the blocks; the proposal tool, validated exactly as a publication (W4); a session bound to a draft, starting from an existing definition when there is one; the conversation deleted at publication. | The assistant engine; Sessions | A10, W4 |
| A12 | [#2254](https://github.com/yontrack/yontrack/issues/2254) | Designer page: the conversation area | Shown when the licence, the function and the configuration allow it; polling with intermediate steps; accepting a proposal into the preview, which saves the draft; resuming a session; a fresh conversation seeded with the draft after expiry. | The designer page; Sessions | A11, W11 |
| A13 | [#2255](https://github.com/yontrack/yontrack/issues/2255) | KDSL and UI tests with the `mock` provider | The mock provider wired into the KDSL and UI test stacks; scripted scenarios from first turn to published definition; caps and access refusals. | Testing, demo, mobile | A9, A12 |
| A14 | [#2256](https://github.com/yontrack/yontrack/issues/2256) | User and deployment documentation: the assistant | `ontrack-docs`: enabling a provider, each provider kind, models, caps, permissions, and what data is sent to the provider. Not `[skip ci]`. | Providers and configuration; Access, caps and audit | A4, A12 |
| A15 | [yontrack-chart#222](https://github.com/yontrack/yontrack-chart/issues/222) | Chart: values for the AI assistant | In `yontrack-chart`: provider settings and the key read from a secret. Lands through that repository's own flow. | Providers and configuration | A4 |

A1, A2 and A5 can start at once, independently of the first initiative. A11 is the first issue that
needs it (W4), and A12 needs the designer page (W11).

Nothing is needed in `yontrack-infra-gitops`: the assistant stays disabled on the public demo.

## Decided when the issues were created

- A15 is kept: the chart gets explicit values for the assistant, disabled by default.
- A2, a spike with a written outcome, keeps `type: enhancement`.
- W12 also depends on W4: an imported definition goes through the publication checks.
- W2 settles a point the session left open: an entity-typed variable stores its value by name
  (project; project and branch; project, branch and name), so that an exported definition works on
  another instance.
