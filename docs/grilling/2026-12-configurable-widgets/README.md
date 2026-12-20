# Configurable widgets and the AI assistant — grilling session

Grilling session of 2026-12-06 on two linked features for Yontrack 6.1: dashboard widgets that a user
defines on the fly (a GraphQL query plus a way to render its result), and the first use of an AI model
in Yontrack, as the assistant that helps author them. The breakdown into issues is drafted in
[issues.md](issues.md), with the issues created from it.

## The request

- A **configurable widget** is created by a user, given a name, and used in their own dashboards.
- Besides its name it consists of a GraphQL query, configurable with variables, and a way to represent
  the result of that query.
- It is authored with AI: the user explores the Yontrack data with an agent, whose outcome is the
  query, and uses this agent (or another) to create the representation.
- What is stored is deterministic: the query with its variables, and the representation. No model is
  involved when a widget is displayed.
- This is the first Yontrack feature to use an AI model. Provider, models and connection (API keys,
  Foundry, OpenRouter, Bedrock, ...) are completely configurable at deployment time.

## Research

### Dashboards and widgets today

- A widget is a Spring `@Component` extending `AbstractWidget` (`ontrack-model/.../dashboards/widgets/`):
  key, name, description, default config, preferred height. `WidgetServiceImpl` lists the beans; there
  is no other registry. The key is also the frontend path: `DashboardWidgetCellWrapper.js` loads
  `widgets/${key}Widget` and `widgets/${key}WidgetForm` through `Dynamic`.
- A dashboard is `{uuid, name, userScope, widgets}`; a widget instance is `{uuid, key, config: JSON,
  layout}`. Dashboards are stored in the generic `STORAGE` table, store `Dashboard`. The config is not
  validated on the server (`DashboardServiceImpl.kt:79`, a TODO).
- Scopes are `PRIVATE`, `SHARED` and `BUILT_IN`. Global functions: `DashboardEdition`,
  `DashboardSharing`, `DashboardGlobal`. Participants get the first two, and both are granted to all by
  default through `SecuritySettings`. Agents and read-only tokens are denied all three.
- Dashboards are exported and imported as YAML (`dashboardAsYaml`, `applyDashboards`).
- 22 core widgets and 6 extension widgets exist. None takes a free-form query or a template.
- There is no mobile dashboard, and `Dynamic` does not work under `/mobile`.
- The demo seed saves one shared dashboard, "Yontrack demo" (`DemoContent.kt`).
- `CONTEXT.md` has no entry for *dashboard* or *widget*; both appear only in "avoid" notes.

### GraphQL

- Spring for GraphQL serves `/graphql`. The schema snapshot (`ontrack-web-core/ontrack.graphql`) is
  14,835 lines: 127 root queries, 369 mutations. Most of it is built in code; introspection is enabled.
  There is no generated GraphQL documentation.
- Authorisation happens in the services, not per field: a query run as a user returns only what that
  user may see.
- `GraphQLLimitsInstrumentation` enforces aliases, directives, depth (25) and complexity (1000). There
  is no execution timeout, no persisted query and no maximum page size.
- `ReadOnlyTokenInstrumentation` rejects any document containing a mutation when the caller holds a
  read-only token.
- A query can be executed in-process through `ExecutionGraphQlService`, as the test fixture
  `GraphQLTestSupport.kt` does; every instrumentation applies. No production code does it today.
- `SecurityService` has no "current user, narrowed to read-only" helper.
  `AuthenticationUserService.createAuthenticatedUser(account, readOnlyTokenName)` can build such a
  principal. Read-only status is lost across a queue hop
  (`AuthenticationStorageServiceImpl.withAccountId`).
- The frontend reaches the backend through the Next.js route `/api/protected/graphql`, with the user's
  bearer token. GraphiQL is embedded at `pages/graphiql.js`.

### Rendering

- Frontend: recharts 2, DOMPurify (`SafeHTMLComponent`), react-ace (read-only uses), graphiql. No
  template, markdown or expression library; no `eval`, no `new Function`.
- The report-only CSP is heading towards `script-src 'self'`.
- The backend templating (`${context.field|filter}`) has no loops, no conditionals and no navigation
  into JSON: it cannot render a query result.
- External research compared four families:
  - Declarative JSON specs rendered by a catalogue of trusted components (Vercel `json-render`,
    Google A2UI, Adaptive Cards, Vega-Lite). `json-render` binds data with plain JSON Pointer keys
    and needs no expression engine.
  - Expression languages (JSONata, JMESPath, JSONPath, CEL), text template engines (LiquidJS,
    Handlebars, Nunjucks) and sandboxed iframes.
  - No template engine is a security sandbox by itself (Handlebars security guide, OWASP, PortSwigger).
  - The research reported code-execution advisories in 2024–2026 for each expression and template
    library it checked. Those were read second-hand and are **not verified**; the decision below does
    not rest on them.

### AI in Yontrack today

- No product code or dependency uses a model. `ontrack-extension-agents` governs external agents; it
  is not an AI client.
- The agentic-SDLC session (`docs/grilling/2026-10-agentic-sdlc/README.md`) states that Yontrack is
  "not an LLM host" (line 66) and defers "Yontrack using AI itself" as "a later and distinct story"
  (line 63). This session is that story.
- `yontrack-mcp` is a separate repository. It serves the whole schema as one resource and has a
  `graphql_query` tool whose mutation check is a regex.

### Configuration, licensing, runtime

- Three configuration mechanisms: static `ontrack.config.*` properties; settings stored in the
  database; named `Configuration`s with encrypted secrets, a CasC context and a generic UI
  (`SonarQubeConfiguration`, `HttpConfiguration`).
- ADR 0024 set a precedent for a security boundary: static properties only, off by default, set by the
  deployer, not widenable from the UI.
- Licensing: `LicensedFeatureProvider` on the backend, `useLicensedFeature` on the frontend.
- The backend is servlet MVC. There is no SSE, WebSocket or GraphQL subscription anywhere; the UI
  polls.
- ADR 0021: replicas share no state in memory. Multi-step work is stored in Postgres and advanced
  through a RabbitMQ `QueueProcessor` (the workflow-instance pattern).
- Outbound HTTP goes through `restTemplateBuilder()`. Tests mock third parties with
  `MockRestServiceServer`, and the KDSL stack uses in-backend mock modes switched by a property (Jira,
  the HTTP notification endpoint).
- Versions: Spring Boot 4.1.3, Kotlin 2.3/2.4, JDK 25, Jackson 3 with one mapper. `VERSION` on `main`
  is `6.0`.

### JVM libraries for models

| Library | Providers | Fit |
|---------|-----------|-----|
| Spring AI 2.1 | Anthropic, Bedrock Converse, OpenAI with a custom `base-url` (OpenAI, Azure/Foundry OpenAI, OpenRouter, LiteLLM, vLLM), Google GenAI/Vertex, Ollama | Built for Boot 4.1; chat models can be built programmatically; tool calling; JDBC session storage |
| LangChain4j 1.x | Comparable, plus Vertex Anthropic | Separate Boot 4 starters; Jackson 3 opt-in |
| Koog 1.4 | Fewer | Spring starter in beta, documented for Boot 3 |

- Spring AI does not document Claude on Vertex or Foundry; the Anthropic Java SDK supports both itself
  (a Foundry backend: the resource's `/anthropic` endpoint, an API key or an Entra ID token).
- Selecting one provider from a property is not a documented Spring AI pattern: the switch is ours.
- Spring AI streaming returns a Reactor `Flux`. Whether it works from a servlet MVC controller is
  **not confirmed**.
- The vendor SDKs depend on Jackson 2, which will sit on the classpath beside Jackson 3.
- **Not confirmed**: Micrometer token-usage metric names in Spring AI; which Spring AI modules use
  Jackson 3.

Sources: Spring AI releases, reference and upgrade notes; LangChain4j and Koog documentation; the
Anthropic Java SDK documentation; `vercel-labs/json-render`; the Handlebars security guide; the OWASP
server-side template injection cheat sheet; PortSwigger on client-side template injection.

## Decisions

### Shape

- **Two layers.** (a) The configurable widget itself — definition, storage, rendering, manual editor —
  works with no model configured. (b) The AI assistant sits on top and only produces a definition.
- **The stored artefact is deterministic**: a GraphQL query, its variable declarations and a view. No
  model runs at display time.
- **Yontrack becomes an LLM host**, reversing the agentic-SDLC statement. An ADR records it.
- **The widget is free; the assistant is licensed** (a licensed feature such as `extension.ai`).

### The widget definition

- **A library, separate from dashboards.** A *widget definition* is a first-class named entity: name,
  description, query, variables, view. Dashboards reference it through one generic widget whose
  instance config is `{definition, variable values}`. Editing a definition updates every dashboard
  using it.
- **Scopes** are private and shared, as for dashboards.
- **Variables** are typed and declared in the definition: string, number, boolean, choice, and Yontrack
  entity types (project, branch, promotion level, validation stamp) edited with the existing
  selectors. Each has an optional default; values are set per dashboard cell.
- **Two states: draft and published.**
  - A draft is private to its author, cannot be placed on a dashboard and never expires.
  - Publishing is the explicit validation step and runs the full server-side checks.
  - Editing a published definition opens a draft beside it; the published one keeps serving dashboards
    until that draft is published in its place.
  - A draft is saved automatically, on each accepted proposal and each manual edit. "Publish" is the
    only explicit action.
- **No version history** of definitions in the first version.

### The view

- **A declarative JSON spec** rendered by a catalogue of trusted *blocks*. Not a text template
  producing HTML, and not generated code in an iframe.
- **Binding without an expression language**: JSON Pointer paths into the query result, a
  repeat-over-array construct, and a fixed list of named formatters and transforms (date, duration,
  number, sort, limit, count, sum, group-by). Nothing user-written is evaluated. A missing computation
  is answered by a new transform in a later version, or by a better query.
- **The catalogue is extensible by later versions of Yontrack.** A block is registered like a widget:
  a backend component declaring its key and the JSON schema of its options, and a frontend component
  loaded by key. Any extension can contribute blocks.
- **One aggregated schema** validates definitions when saved and is what the model is given.
- **An unknown block renders a placeholder**; it does not fail the widget.
- **First catalogue**: stat, table, list, chart (line, bar, pie), text, entity link, promotion status
  badge, validation status badge.

### Running the query

- **At display time the query runs in the browser, as the viewer**, through the existing `/graphql`
  proxy. A shared widget shows each viewer only what they may see.
- **Queries only.** Mutations and subscriptions are rejected when a definition is saved and again when
  it is rendered.
- **Validation at save is server-side**: the query parses against the schema, is a query, and is
  within the existing depth and complexity limits.
- **No new GraphQL timeout or page-size cap** comes with this feature; a global timeout is its own
  issue.

### Permissions and consistency

- **No new function for definitions.** `DashboardEdition` creates and edits one's own private
  definitions; `DashboardSharing` shares one and edits a shared one; `DashboardGlobal` deletes someone
  else's shared one.
- **A shared dashboard uses only shared definitions.** Sharing a dashboard that uses private ones
  offers to share them in the same step.
- **A definition in use cannot be deleted.** The refusal gives the number of dashboards, never the
  names of other users' private dashboards.
- **When a definition's variables change**, cells holding values that are no longer valid show a
  configuration notice.
- **Export and import**: the dashboard YAML embeds the definitions it uses, identified by name, and
  `applyDashboards` creates or updates them. There is no CasC context for definitions.

### The assistant engine

- **Hosted by the backend**, in a new extension. Not a Next.js route, and not only an external agent.
  The external path remains: definitions are saved through ordinary GraphQL mutations that
  `yontrack-mcp` can call.
- **Reusable by later features.** The engine is four parts:
  1. the provider connection;
  2. persisted sessions;
  3. a registry of tools;
  4. *assistant definitions* contributed by extensions — a system prompt, a tool selection and an
     output schema.

  The widget designer is the first assistant definition. A later feature adds its own and leaves the
  engine untouched.
- **Tools always run as the calling user, narrowed to read-only.** This needs a way to narrow the
  current user, and the fix for read-only status being lost across a queue hop.
- **The assistant never saves.** Its only output is a proposed definition, validated on the server
  exactly as a save would be and loaded into the preview.
- **The model explores the schema through tools**: search types and fields, describe a type, look up
  an entity by name, run a query, list the available blocks. The whole schema is never put in the
  prompt.
- **Real query results are sent to the configured provider**, truncated to a size cap. This is
  documented as the consequence of enabling the feature.

### Providers and configuration

- **Static deployment properties only** (`ontrack.config.extension.ai.*`): provider kind, endpoint,
  credentials, allowed models and a default. Off by default; no settings page, no CasC context. This
  follows ADR 0024: where Yontrack data may be sent is a boundary set by the deployer. Changing a model
  or rotating a key needs a restart.
- **Spring AI 2.1 behind a thin interface of our own.**
- **Three provider kinds in the first version**: `anthropic`, `bedrock`, and `openai-compatible` (a
  base URL and a key: OpenAI, Azure/Foundry OpenAI, OpenRouter, LiteLLM, vLLM, Ollama). Gemini/Vertex
  and Claude on Vertex come later.
- **Claude on Microsoft Foundry is in the first version** (decided on 2026-12-20, reversing "later"),
  as a variant of the `anthropic` kind rather than a kind of its own: same Messages API, tool calls and
  usage mapping; what differs is the endpoint (the Foundry resource) and the authentication (an API
  key; Entra ID if the spike shows it needs no extra Azure SDK). If Spring AI's Anthropic module cannot
  target Foundry, that variant calls the Anthropic Java SDK directly, behind the same interface.
- **A user chooses a model only when the deployer lists more than one.**
- **Accepted cost**: Jackson 2 on the classpath beside Jackson 3.
- **A `mock` provider kind**, enabled only by a property, replays scripted responses.

### Sessions

- **A session and its turns are stored in Postgres.** Each turn is processed through a queue keyed by
  session, so any replica can take the next turn and a restart mid-turn loses nothing.
- **The UI polls** and shows intermediate steps as they are stored. No token streaming in the first
  version.
- **A session belongs to a draft** and is resumed from the designer page. A session can start from an
  existing definition.
- **Retention**: the draft's content is kept indefinitely. The conversation is deleted at publication,
  or after 30 days without a turn (the default). Resuming after that starts a new conversation seeded
  with the current draft.
- **Sessions are visible only to their owner.**

### Access, caps and audit

- **A new global function gates the assistant.** Administrators hold it and a role can grant it. It is
  not granted to everyone by default, and it is denied to agent accounts and read-only tokens.
- **Caps are static properties**: maximum turns per session, tool calls per turn, tokens per turn, and
  a daily token budget per user.
- **Token usage is exposed as metrics.**
- **One audit event per session**: who, which assistant, which model, token totals. No conversation
  content.

### The designer page

- **One dedicated page** for creating and editing a definition, with three areas: the conversation, a
  live preview of the widget with sample variable values, and editable tabs for the query, the
  variables and the view.
- **The same page is the manual editor** when no assistant is available: the conversation area is
  absent.
- **Entry points**: a "Widget library" item in the user menu, and "add widget → create new" on a
  dashboard.

### Testing, demo, mobile

- **Tests use the `mock` provider**: integration, KDSL and UI tests cover the engine and the designer
  with no real model in CI.
- **Demo seed**: two or three shared definitions, placed on the demo dashboard. The assistant stays
  disabled on the public demo instance.
- **No mobile impact**: there is no mobile dashboard, and nothing here touches a field the mobile UI
  reads.

### Delivery

- **Two initiatives, both in milestone 6.1.** The session first aimed at 7.0; the milestone was
  changed to 6.1 on 2026-12-12.
  - `configurable-widgets`: definitions, blocks, the designer page, export and import, the demo seed.
    It can ship alone.
  - `ai-assistant`: the engine, the providers, the widget-designer assistant. It depends on the first.
- **`CONTEXT.md` terms**: *widget definition*, *view*, *block*, *assistant*, *assistant session*.
- **The issues were created on 2026-12-19**, once `main` had opened 6.1.

## Open points for the issue breakdown

These are facts to establish while writing the issues, not decisions left to take.

- Whether Spring AI's Micrometer metrics cover token usage, or the engine records it itself.
- Which Spring AI modules bring Jackson 2, and how it coexists with the single Jackson 3 mapper
  (ADR 0016).
- The exact shape of the "current user, read-only" principal, and where the queue hop restores it.
- The YAML export identifies a definition by name, which needs a uniqueness rule across private and
  shared definitions.
