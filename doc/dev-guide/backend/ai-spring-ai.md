# Spring AI in Yontrack: the spike (#2244)

The `ai-assistant` initiative calls a model from the backend
([ADR 0025](../../../docs/adr/0025-yontrack-calls-an-ai-model-itself.md)), through Spring AI behind a
thin interface of our own. This page records what a spike established by trying it on this codebase,
on 2026-12-20: Spring Boot 4.1.3, Kotlin 2.4.21 (stdlib; compiler plugin 2.3.21), JDK 25, and the
single Jackson 3 mapper of [ADR 0016](../../../docs/adr/0016-jackson-3-with-jackson-2-defaults-and-one-mapper.md).

## Since then: Spring AI 2.1 on Boot 4.2 (#2262)

The "2.0.x, not 2.1" recommendation below is history. #2262 moved the build to **Spring Boot 4.2.1**
(Spring Framework 7.1.1, Micrometer 1.18.1, Reactor 2026.0.1 / 3.9.1, Jackson 3.1.9 and Jackson 2
2.21.9, Kotlin 2.4.21 managed, and the Kotlin compiler plugin with it, from 2.3.21) and
**Spring AI 2.1.1**, with `anthropic-java-core` and
`anthropic-java-foundry` **3.18.0**. Spring AI 2.1 is built for Boot 4.2, so neither lifts the other
any more. Keep it that way: a Spring AI minor moves with the Boot minor it is built on.

What came with it:

- **No Spring AI code to adapt yet.** #2245 only declared the modules: the provider interface and the
  `mock` provider use no Spring AI type. The real providers (#2246) and the engine (#2250) are
  written against 2.1, so the 2.1 points of question 4 and 7 are the ones that apply: **one
  `Generation` per response** for Anthropic and Bedrock (reading every generation still works), the
  **message parts** (`TextPart`, `ToolCallPart`, `ToolResultPart`, `ReasoningPart`), the
  **legacy builder setters replace the parts of their type** (`content(...)`, `toolCalls(...)`,
  `ToolResponseMessage.responses(...)`): build a message once, never `mutate()` and append that way.
  `temperature`, `topP` and `topK` are gone from `AnthropicChatOptions` (discarded with a `WARN`),
  and SDK 3.x authenticates with `Authorization: Bearer` (question 7).
- **`spring-boot-starter-amqp` is the AMQP 1.0 starter since Boot 4.2**: the RabbitMQ (AMQP 0.9)
  support was renamed `spring-boot-rabbitmq`. `ontrack-rabbitmq` now declares
  `spring-boot-starter-rabbitmq`; the `spring.rabbitmq.*` properties are unchanged.
- **graphql-java 26** (Boot 4.2.1 manages 26.2, from 25) carries JSpecify nullness annotations,
  which `-Xjsr305=strict` enforces: `DataFetchingEnvironment.getObject()`, `getGraphQlContext()`
  values, `GraphQLSchema.getMutationType()`, `VariableDefinition.getName()` and `TypeName.getName()`
  are nullable, the `AbortExecutionException` message is not, and `GraphQLSchema.Builder.additionalTypes`
  takes named types. The Kotlin 2.3.21 compiler crashed on these (a `StackOverflowError` in the FIR
  substitutor, no source position); 2.4.21 reports them as errors, which is why the compiler moved too.
  The language version stays 2.3.
- Two CVE pins went, since Boot 4.2.1 manages fixed versions: the OpenTelemetry BOM (1.67.0; Boot
  manages 1.68.0) and `graphql-java` (25.2; Boot manages 26.2, which shades Guava 33.8.0-jre).
- `RestTemplate` and `RestTemplateBuilder` are deprecated by Framework 7.1 / Boot 4.2 (removal
  planned for Framework 8). Yontrack's REST clients (`ontrack-extension-support`, `ontrack-kdsl`)
  still build on them: the move to `RestClient` is a change of its own, not part of this upgrade.

## Verdict: go, on Spring AI 2.0.x

**Go.** Every question has an answer that works on this codebase. One change to the plan, though:

**Spring AI 2.1 is built for Spring Boot 4.2, not 4.1.** Its POMs ask for Spring Framework 7.1.1,
Micrometer 1.18.1, Reactor 3.9.1 and Jackson 3.1.9. The Spring Boot BOM is a plain Gradle
platform here, not an enforced one, so these versions win. Adding Spring AI 2.1.1 to the application
silently moves **all of Yontrack** from Spring Framework 7.0.11 to 7.1.1, and Micrometer and Reactor up
one minor each. Boot 4.1 does not support that. Boot 4.2.0 manages Framework 7.1.0, Micrometer 1.18.0
and Kotlin 2.4.21: 2.1 is its line.

**Spring AI 2.0.4** is built against Framework 7.0.12, Micrometer 1.17.4, Reactor 3.8.10 and
Jackson 3.1.9, which are the versions Boot 4.1.4 manages. On Boot 4.1.3 it lifts only patch versions.

So:

- **#2245 takes Spring AI 2.0.4** (declarations below), on Boot 4.1.
- **Spring AI 2.1 comes with the move to Boot 4.2**, as one change. The same spike test passes
  unchanged on 2.0.4 and on 2.1.1, so the code written against 2.0 moves over. The 2.0 to 2.1
  differences that matter to us are listed under question 4.
- Taking 2.1 now would mean moving to Boot 4.2 first. That is a minor upgrade, not a major, but it
  is a decision of its own and this spike does not take it.

**The cost: the backend image grows by about 132 MB**, from 126 MB to 258 MB of runtime jars. Two
vendor SDKs account for 120 MB of it: `openai-java-core` (71 MB, 37k classes) and
`anthropic-java-core` (39 to 49 MB depending on the version, 21k classes). The `openai-compatible`
kind alone costs 71 MB. See question 5.

## How it was tried

Everything was done on a throwaway branch, `claude/spring-ai-spike-scratch`, deleted afterwards:

- a scratch module with `spring-ai-model`, `spring-ai-anthropic`, `spring-ai-bedrock-converse`,
  `spring-ai-openai` and `anthropic-java-foundry`, and `runtimeOnly` from `ontrack-ui`, so that the
  application and its tests ran with Spring AI on the classpath;
- `resolveAndLockAll --write-locks` across the build, then `./gradlew test`, and
  `./gradlew :ontrack-ui:integrationTest` (216 tests in 44 classes, which boot the full application
  on its own IT stack), all green on 2.1.1 and again on 2.0.4. The only red was one `ontrack-web-core`
  Jest worker crashing with a SIGSEGV on the 2.0.4 run. It was a Node crash in the frontend tests,
  which do not touch the JVM classpath;
- `SpringAiSpikeTest`, five unit tests against a JDK `HttpServer` that answers scripted provider
  JSON. Each test builds a chat model programmatically and drives a two-step tool loop: a tool call,
  then a final answer. Between the two steps, the conversation is stored as JSON through
  `ObjectMapperFactory` and rebuilt from that JSON. The five tests cover Anthropic, Anthropic on
  Foundry with an API key, Anthropic on Foundry with a bearer token, OpenAI-compatible, and Bedrock
  Converse. They passed on 2.0.4 and on 2.1.1;
- `:ontrack-ui:thirdPartyNotices`, an OSV query for every new or changed coordinate, and the sources
  and POMs of the artefacts, read where the tests could not answer.

## Answers

### 1. Jackson 2, and the single Jackson 3 mapper

**Spring AI's own modules are on Jackson 3**: `spring-ai-model` depends on
`tools.jackson.core:jackson-databind` 3.1.9, and its JSON schema generation uses victools 5
(Jackson 3). **The vendor SDKs are on Jackson 2**:

| Artefact | Brings |
|---|---|
| `com.anthropic:anthropic-java-core` (via `spring-ai-anthropic`) | `jackson-core`, `jackson-databind`, `jackson-annotations`, `jackson-datatype-jdk8`, `jackson-datatype-jsr310`, `jackson-module-kotlin` |
| `com.openai:openai-java-core` (via `spring-ai-openai`) | the same |
| AWS SDK v2 (`bedrockruntime`, via `spring-ai-bedrock-converse`) | nothing: it shades its own `third-party-jackson-core` |

The fabric8 client already brings `jackson-core`, `jackson-databind` and `jackson-datatype-jsr310`
(ADR 0016, amendment of #2174). So the **new Jackson 2 jars are `jackson-datatype-jdk8` and
`jackson-module-kotlin` only**, at 2.21.8, the version the Spring Boot BOM manages
(`jackson-2-bom`).

**They coexist with the single mapper.** The SDKs build and use their own Jackson 2 mappers
internally. Nothing registers a Jackson 2 `ObjectMapper` bean or an MVC converter, and nothing in
Spring AI's core modules is auto-configured (see 2). With Spring AI on the application classpath,
the 28 `ontrack-ui` unit tests, the 6 `ontrack-docs` tests and the 216 `ontrack-ui` integration
tests pass unchanged. Those tests include the JSON a client reads over HTTP. `NoJackson2GuardTest`
is unaffected: it checks sources, and Yontrack code never needs a `com.fasterxml.jackson` import to
use Spring AI.

Two side effects to know about:

- Jackson 3 moves from 3.1.8 to 3.1.9, which both Spring AI lines ask for. Boot 4.1.4 manages
  3.1.9 anyway.
- `anthropic-java-core` declares victools 4.38 (Jackson 2) at runtime, and Spring AI declares
  victools 5.0 (Jackson 3) under the same coordinates. Gradle keeps 5.0. Only the SDK's own "schema
  from a Java class" helpers would need 4.x. Spring AI hands the SDK a JSON schema string, so
  nothing we call uses those helpers, and the tool loop works. Never call those SDK helpers
  directly.

### 2. One chat model, built programmatically, no auto-configuration

**Yes, by default.** Auto-configuration lives only in the `spring-ai-autoconfigure-model-*` and
`spring-ai-starter-*` artefacts. None of `spring-ai-model`, `spring-ai-anthropic`,
`spring-ai-openai`, `spring-ai-bedrock-converse`, the SDKs or `anthropic-java-foundry` ships an
`AutoConfiguration.imports` or a `spring.factories` (checked in the jars). **Depend on the model
modules, never on a starter**, and there is nothing to exclude and no `spring.ai.model.chat=none` to
set. The 216 integration tests booted the full application with these jars on the classpath. They
created no AI bean and logged no Spring AI warning.

Each model is built by its own builder, from our own properties:

```kotlin
// anthropic
AnthropicChatModel.builder()
    .options(AnthropicChatOptions.builder()
        .baseUrl(props.baseUrl).apiKey(props.apiKey)
        .model(props.model).maxTokens(props.maxTokens)
        .timeout(props.timeout).maxRetries(props.maxRetries)
        .build())
    .observationRegistry(observationRegistry)
    .build()

// openai-compatible: baseUrl ends with /v1, the model calls <baseUrl>/chat/completions
OpenAiChatModel.builder()
    .options(OpenAiChatOptions.builder().baseUrl(props.baseUrl).apiKey(props.apiKey).model(props.model).build())
    .build()

// bedrock: build both AWS clients ourselves (region, credentials, endpointOverride for tests)
BedrockProxyChatModel.builder()
    .bedrockRuntimeClient(syncClient)
    .bedrockRuntimeAsyncClient(asyncClient)
    .options(BedrockChatOptions.builder().model(props.model).build())
    .build()
```

Pitfalls for #2245 and #2246:

- **Always pass the endpoint and the credentials explicitly.** When `baseUrl` or `apiKey` is null,
  `AnthropicSetup` falls back to the `ANTHROPIC_BASE_URL`, `ANTHROPIC_API_KEY` and
  `ANTHROPIC_AUTH_TOKEN` environment variables. The OpenAI and AWS SDKs do the same with their
  variables and the default AWS credentials chain. ADR 0025 makes the `ontrack.config.extension.ai.*`
  properties the only source, so the provider code must refuse a missing value rather than pass a
  null.
- **The builders create an async client too**, for streaming, which we do not use. Anthropic and
  OpenAI build it from the options. Bedrock builds a Netty one unless one is supplied. Supply both
  clients, or accept the idle async client.
- An instance with the feature off must not build any model at all. The provider factory is
  conditional on `ontrack.config.extension.ai.enabled`, and it is the only place that calls these
  builders.

### 3. Token usage

**Both forms exist, and the engine needs both.**

- **Per call, on the response**: `ChatResponse.metadata.usage` gives `promptTokens`,
  `completionTokens` and `totalTokens`, plus cache read and write tokens, and the native SDK object
  through `nativeUsage`. The spike read the expected 12 + 30 input and 7 + 9 output tokens from the
  responses of all three providers. **The engine reads it here** for the per-user totals, the
  per-turn and daily caps, and the audit event: it is the only form that knows the user and the
  session.
- **As Micrometer metrics**: register `ChatModelMeterObservationHandler(meterRegistry)` on the
  `ObservationRegistry` given to the model builder. Each call then increments the counter
  `gen_ai.client.token.usage`, tagged `gen_ai.token.type` (`input`, `output`, `total`),
  `gen_ai.system` (`anthropic`, ...), `gen_ai.request.model`, `gen_ai.response.model` and
  `gen_ai.operation.name`. The spike checked that the counters held 42 input, 16 output and 58 total
  tokens after the loop. The tags have low cardinality and carry **no user**, which is right for a
  metric. Use them for "token usage is exposed as metrics" (#2251), or record our own counter with
  the assistant name added. Do not put the user in a tag.

### 4. A tool loop we drive ourselves

**Yes, with the three providers.** In 2.x, `ChatModel.call` does **not** execute tools: it sends the
tool definitions and returns the model's tool calls. The loop belongs to `ChatClient`'s advisors,
which we do not use. So one `ChatModel.call(Prompt(history, options))` is exactly one step, and we
can store it, apply the caps, and continue on another replica:

1. declare the tools as `ToolCallback`s whose `getToolDefinition()` gives a name, a description
   and a JSON schema. Spring AI never calls their `call()`: the spike's version throws, and it was
   never reached;
2. call the model and collect the tool calls (`AssistantMessage.toolCalls`: id, name, JSON
   arguments);
3. run the tools ourselves and store the step: the assistant message with its tool calls, then the
   tool results;
4. rebuild the history from storage: `SystemMessage`, `UserMessage`, an `AssistantMessage` built
   with `.content(text).toolCalls(...)`, and a `ToolResponseMessage` with
   `.responses(listOf(ToolResponse(id, name, json)))`. Then call again.

The spike checked the second request on the wire. Anthropic got `tool_use` then `tool_result` with
the same `toolu_*` id. OpenAI got `tool_calls`, then a `tool` message with the matching
`tool_call_id`. Bedrock got `toolUse`, then `toolResult` with the same `toolUseId`. All three came
from a history rebuilt from our own JSON, with no Spring AI type stored.

Rules for the engine (#2250):

- **Collect the text and the tool calls from every generation (`response.results`), never from
  `response.result` alone.** In 2.0.4 Bedrock returns the text of an answer and its tool calls as
  *separate* generations, and `getResult()` gives only the text, so a loop reading it stops early.
  2.1 merges them into one. Reading every generation works on both.
- **Store our own representation of a step**, not Spring AI's messages. 2.1 reworks messages into
  parts (`TextPart`, `ToolCallPart`, `ToolResultPart`, `ReasoningPart`, and an `OpaquePayload` for
  provider-specific data such as a signed thinking block) and deprecates
  `ToolResponseMessage.responses` for removal. If extended thinking is enabled one day, the signed
  reasoning must be stored and sent back with the tool calls of the same turn. Until then, text,
  tool calls and tool results are enough.
- The caps (A8, A9) count steps and tool calls in our loop, and tokens from
  `ChatResponse.metadata.usage`. Spring AI's `ToolCallLimits` belongs to its own tool loop and does
  not apply.

### 5. Footprint, licences, security

**Size.** Runtime classpath of `ontrack-ui`, which is what Jib puts in the image: **126.5 MB before,
258.4 MB after**, with 2.0.4 (258.6 MB with 2.1.1). 31 new modules and 41 version bumps:

| Module | Size |
|---|---|
| `com.openai:openai-java-core` | 71 MB (`openai-compatible`) |
| `com.anthropic:anthropic-java-core` | 39 MB (2.75.0) / 49 MB (3.18.0) |
| `com.knuddels:jtokkit` | 3.1 MB |
| `software.amazon.awssdk:bedrockruntime`, `sts`, `netty-nio-client`, `apache-client`, `aws-json-protocol` | 2.7 MB |
| Netty `codec-http`, `codec-http2`, `transport-classes-epoll` (for the Bedrock async client) | 1.3 MB |
| `httpclient` / `httpcore` 4.x | 1.1 MB |
| Spring AI modules | 1.3 MB |
| the rest: victools, ST4, antlr-runtime, swagger-annotations, Jackson 2 `jdk8` and `kotlin`, `standardwebhooks`, `anthropic-java-foundry` | about 1.3 MB |

The SDK jars are already compressed (gzip shrinks the two SDK jars by about 10%), so the
image layer grows by about as much. Classes load lazily, so only the classes a provider uses are
loaded; startup time and metaspace were not measured.
Making the `openai-compatible` kind optional would save 71 MB, but it is one of the three kinds of
the first version (grilling, *Providers and configuration*), so this page leaves it in and flags the
cost.

**Licences.** All permissive:

| Licence | Libraries |
|---|---|
| Apache-2.0 | Spring AI, `anthropic-java-core` and `anthropic-java-foundry` (which also ship a `LICENSE-MIT`), `openai-java-core`, AWS SDK v2, victools, swagger-annotations, httpclient 4 |
| MIT | `jtokkit`, `standardwebhooks` |
| BSD | `org.antlr:ST4` and `org.antlr:antlr-runtime` (StringTemplate, used by `spring-ai-template-st`) |

**`:ontrack-ui:thirdPartyNotices` fails** with them on the classpath. The two ANTLR jars package no
license file, and they declare licences that have no text under `ontrack-ui/src/notices/licenses/`:
`BSD licence` (antlr-runtime 3.5.3) and `BSD-4-Clause` (ST4 4.3.4, as the SBOM gives it). #2245
adds those texts, following [Third-party notices](../third-party-notices.md). Check ST4's licence
upstream first: ANTLR projects are BSD-3-Clause, and if `BSD-4-Clause` is wrong, write the
BSD-3-Clause text rather than copy the label.

**Security.** An OSV query (2026-12-20) of the new or changed coordinates, 72 with 2.0.4 and 73
with 2.1.1, found no advisory. Trivy, which is what CI runs on the backend image, was not run locally:
no image was built. The new modules are mainstream ones, and the Jackson 2 they bring follows the
Boot BOM, like fabric8's. The first image scan of #2245 or #2246 is the real check.

### 6. Kotlin 2.4 / JDK 25

**No incompatibility found.** The spike test compiled with the build's Kotlin compiler (plugin
2.3.21, language 2.3) against the Kotlin-built SDKs and Spring AI's Java API, and ran on the JDK 25
toolchain. Spring AI 2.x declares `kotlin-stdlib` / `kotlin-reflect` 2.4.21 as optional, the
version this build already uses. The SDKs ask for older Kotlin and Jackson versions, which conflict
resolution lifts. A small Kotlin wrinkle: an anonymous `ToolCallback` needs an explicit return type
on `getToolDefinition()` (a "recursive problem" error otherwise).

### 7. Claude on Microsoft Foundry

**Spring AI's Anthropic module can target Foundry, with the Anthropic SDK's Foundry backend plugged
underneath. No separate SDK path is needed.** `com.anthropic:anthropic-java-foundry` (14 kB, depends
on `anthropic-java-core` and Kotlin only) gives a `FoundryBackend`, which:

- builds the endpoint from a resource name, `https://<resource>.services.ai.azure.com/anthropic`,
  or takes a base URL;
- authenticates with an API key (`x-api-key`) **or** a `Supplier<String>` of bearer tokens, called
  for every request (`Authorization: Bearer ...`);
- leaves `model` in the body as the Foundry **deployment** name, and refuses the services Foundry
  does not have, such as batches and models.

`AnthropicSetup` always builds the Anthropic backend and re-applies it after the customizers, so
Foundry goes through our own client, given to `AnthropicChatModel`:

```kotlin
val backend = FoundryBackend.builder()
    .resource(props.foundryResource)   // or .baseUrl(...)
    .apiKey(props.apiKey)              // or .bearerTokenSupplier { token() }
    .build()
val http = SpringAiAnthropicHttpClient.builder()
    .backend(backend)
    .timeout(props.timeout)
    .observationRegistry(observationRegistry)
    .build()
val client = AnthropicClientImpl(
    ClientOptions.builder().httpClient(http).baseUrl(backend.baseUrl()).maxRetries(props.maxRetries).build()
)
AnthropicChatModel.builder()
    .anthropicClient(client)
    .options(AnthropicChatOptions.builder().model(props.deployment).maxTokens(props.maxTokens).build())
    .build()
```

The spike checked the request on the wire: `POST /anthropic/v1/messages` with `x-api-key`, or with
`Authorization: Bearer <token>` when a token supplier is used. The tool loop and the usage mapping
are the ones of the `anthropic` kind. Do not use the plain Anthropic setup with a Foundry base URL:
it would authenticate the Anthropic way, which is `x-api-key` with SDK 2.75 but
`Authorization: Bearer <key>` with SDK 3.18 (the spike saw both), and it would not refuse the
services Foundry lacks.

**Entra ID needs no Azure SDK in the backend.** The backend only needs a token supplier.
`com.azure:azure-identity` 1.18.2 would provide one (`DefaultAzureCredential`), but it costs
**19.3 MB and 30 new jars** on top of what is already there: azure-core, msal4j, reactor-netty,
Netty QUIC natives for five platforms, and JNA. Recommendation for #2246:

- **API key in the first version** (`ontrack.config.extension.ai.*`), which the grilling already
  allows;
- Entra ID, when it is wanted, through **our own supplier**: a client-credentials (or
  workload-identity federated token) request to `login.microsoftonline.com/<tenant>/oauth2/v2.0/token`,
  scope `https://cognitiveservices.azure.com/.default`, made with Spring's `RestClient` and the
  token cached until shortly before it expires. That is a few dozen lines and no new dependency.
  `azure-identity` remains possible if managed identity on Azure VMs is ever needed, at the cost
  above.

## Dependency declarations for #2245

On Spring AI **2.0.4**, Boot 4.1. In the root `build.gradle.kts`, beside the other platforms and
constraints:

```kotlin
val springAiVersion = "2.0.4"
// Anthropic SDK backend for Claude on Microsoft Foundry: the version of anthropic-java-core
// that spring-ai-anthropic brings (2.75.0 for Spring AI 2.0.4, 3.18.0 for 2.1.1). Move them together.
val anthropicSdkVersion = "2.75.0"

val platforms = listOf(
    // ...
    // Spring AI (#2245, ADR 0025). 2.0.x is the line built on Spring Framework 7.0 / Boot 4.1;
    // 2.1 is built on Framework 7.1 / Boot 4.2 and would lift the Framework past the Boot BOM.
    "org.springframework.ai:spring-ai-bom:$springAiVersion",
)

val versionConstraints = listOf(
    // ...
    "com.anthropic:anthropic-java-foundry:$anthropicSdkVersion",
)
```

In `ontrack-extension-ai/build.gradle.kts`. These are the model modules only, never a
`spring-ai-starter-*` or `spring-ai-autoconfigure-*`, and not `spring-ai-client-chat`, since
`ChatClient` is not used:

```kotlin
dependencies {
    implementation("org.springframework.ai:spring-ai-model")
    implementation("org.springframework.ai:spring-ai-anthropic")
    implementation("com.anthropic:anthropic-java-foundry")
    implementation("org.springframework.ai:spring-ai-bedrock-converse")
    implementation("org.springframework.ai:spring-ai-openai")
}
```

If the interface and the `mock` provider go in #2245 and the real providers in #2246, the four
provider artefacts can wait for #2246. Only `spring-ai-model` is needed for the interface.

**Lockfiles** (STRICT locking, #1752): run `./gradlew resolveAndLockAll --write-locks` and commit
what changes. In the spike that was the new module's own `gradle.lockfile` and
`buildscript-gradle.lockfile`, `ontrack-ui/gradle.lockfile`, and `ontrack-docs/gradle.lockfile`
(its test classpath includes `ontrack-ui`). Without the last one, `:ontrack-docs:test` fails on
"not part of the dependency lock state". Also in the same change:

- the licence texts for the two ANTLR jars (question 5), or `thirdPartyNotices` fails the image
  build;
- the new module in `settings.gradle.kts` and as `runtimeOnly` in `ontrack-ui`;
- ADR 0016 gains a line, as for fabric8: `anthropic-java-core` and `openai-java-core` bring Jackson 2
  (`jackson-datatype-jdk8` and `jackson-module-kotlin` are new to the runtime), and it stays until
  those SDKs move to Jackson 3.

**Moving to Spring AI 2.1 later**, together with Boot 4.2: bump `springAiVersion` to 2.1.x and
`anthropicSdkVersion` to the `anthropic-java-core` version its `spring-ai-anthropic` POM names
(3.18.0 for 2.1.1). Then re-lock, and re-check the message parts and the Anthropic authentication
header noted under questions 4 and 7.

## What was not established

- **No real provider was called.** Every answer about the wire format comes from scripted responses
  shaped like each provider's documented API. The first call to each real provider, made by hand
  with a real key, is part of #2246.
- **No image was built and scanned.** The sizes are those of the runtime classpath, and the
  security answer comes from OSV, not Trivy.
- **The support window of Spring AI 2.0.x was not checked.** If it ends before Boot 4.2 is adopted,
  the Boot 4.2 + Spring AI 2.1 move gets brought forward.
- **Streaming and extended thinking were not tried.** Neither is in the first version.
