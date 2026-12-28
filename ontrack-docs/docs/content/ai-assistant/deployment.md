# Deploying the assistant

The [AI assistant](index.md) is configured by whoever deploys Yontrack, through the
`ontrack.config.extension.ai.*` configuration properties - in `application.yml`, or as environment
variables (`ONTRACK_CONFIG_EXTENSION_AI_*`). The complete list, with their defaults, is in the
[reference](../generated/configurations/net.nemerosa.ontrack.extension.ai.AIConfigProperties.md).

## What enabling it means

The assistant is **off by default** (`ontrack.config.extension.ai.enabled: false`): no provider is
built, no model is ever called, and the assistant is unavailable to everyone.

!!! warning "Yontrack data leaves the instance"

    When the assistant is enabled, **query results - project, branch and build names, and whatever
    a user's queries return - are sent to the configured provider**, together with the messages of
    the users, the draft they work on, and the prompts of the assistant.

    The assistant runs its queries as the user, narrowed to read-only, so it never sends anything
    that user could not read. Each tool result is truncated to `tool-result-max-size` characters
    (20,000 by default) before it is sent. But what is sent is real data: enabling the assistant is
    choosing to send it to that provider.

### No settings page, no CasC, a restart for every change

The configuration of the assistant is **only** these static properties. There is no settings page,
no [CasC](../configuration/casc.md) context and nothing in the database. Where Yontrack data may be
sent is a boundary set by the deployer: neither an administrator of the application nor a leaked
administrator token can widen it from the UI or the API.

The consequence is that **changing a model, a provider or a cap, or rotating a key, needs a
restart**. With several replicas, give them all the same configuration.

When the assistant is enabled, the configuration is checked at startup. An incomplete one - no
provider, no model, a missing key, a default model which is not listed... - **stops the startup**,
with every problem named by its property. The credentials never appear in a log, in a message nor in
the API: the startup log only gives the provider kind and the models.

## Minimal configuration

```yaml
ontrack:
  config:
    extension:
      ai:
        enabled: true
        provider: anthropic
        models:
          - claude-sonnet-4-5
        anthropic:
          api-key: <secret>
```

The same, as environment variables:

```
ONTRACK_CONFIG_EXTENSION_AI_ENABLED=true
ONTRACK_CONFIG_EXTENSION_AI_PROVIDER=anthropic
ONTRACK_CONFIG_EXTENSION_AI_MODELS=claude-sonnet-4-5
ONTRACK_CONFIG_EXTENSION_AI_ANTHROPIC_API_KEY=<secret>
```

The model names in the examples of this page are only examples: use the names your provider gives.

## Models

| Property | Default | Description |
|----------|---------|-------------|
| `models` | _none_, required | The models a user may choose from. |
| `default-model` | the only one of `models` | The model used when the user does not choose. It must be one of `models`, and is required when `models` lists several. |

A user chooses a model only when several are listed, and only before the first message of a
conversation, which then keeps it. Whatever the provider, the model **must support tool calls**:
the assistant works only through them.

## Providers

Exactly one provider kind is set, by `provider`, and only that provider is built. All of them share
two options:

| Property | Default | Description |
|----------|---------|-------------|
| `timeout` | `120` (seconds) | Timeout of one call to the model. A call taking longer fails the turn. |
| `max-retries` | `2` | Retries of a call which failed on a connection error, a timeout, a rate limit or a server error. `0` disables them. |

Every endpoint and credential is taken from these properties **only**. The vendor SDKs underneath
would otherwise read environment variables such as `ANTHROPIC_API_KEY` or `OPENAI_BASE_URL`:
Yontrack never lets them, and a missing value fails the startup instead.

### `anthropic` - the Anthropic API

```yaml
ontrack:
  config:
    extension:
      ai:
        enabled: true
        provider: anthropic
        models:
          - claude-sonnet-4-5
          - claude-haiku-4-5
        default-model: claude-sonnet-4-5
        anthropic:
          api-key: <secret>
          # base-url: https://api.anthropic.com   # the default
          # max-tokens: 4096                      # maximum tokens of one reply
```

### `anthropic` - Claude on Microsoft Foundry

Claude on Microsoft Foundry is a variant of the `anthropic` kind: the Messages API, the tool calls
and the token usage are the same, only the endpoint and the authentication differ. The models are
the names of the **deployments** of the Foundry resource.

The endpoint is given either by the name of the resource, which gives
`https://<resource>.services.ai.azure.com/anthropic`, or by `anthropic.base-url` - exactly one of
the two.

With an API key of the resource:

```yaml
ontrack:
  config:
    extension:
      ai:
        enabled: true
        provider: anthropic
        models:
          - my-claude-deployment
        anthropic:
          variant: FOUNDRY
          api-key: <secret>
          foundry:
            resource: my-foundry-resource
            authentication: API_KEY        # the default
```

With **Microsoft Entra ID**, for a service principal and its client secret:

```yaml
ontrack:
  config:
    extension:
      ai:
        enabled: true
        provider: anthropic
        models:
          - my-claude-deployment
        anthropic:
          variant: FOUNDRY
          foundry:
            resource: my-foundry-resource
            authentication: ENTRA_ID
            entra-id:
              tenant-id: <tenant ID>
              client-id: <client ID of the application>
              client-secret: <secret>
```

Or for a **workload identity** (AKS), with its federated token file instead of a secret:

```yaml
            entra-id:
              tenant-id: <tenant ID>
              client-id: <client ID of the workload identity>
              federated-token-file: /var/run/secrets/azure/tokens/azure-identity-token
```

On AKS, the file is the one the workload identity webhook gives in `AZURE_FEDERATED_TOKEN_FILE`; it
is read again at each token request. Exactly one of `client-secret` and `federated-token-file` is
set, and `anthropic.api-key` is not used. The token is requested for the scope
`https://cognitiveservices.azure.com/.default`, and kept by each replica until shortly before it
expires. `entra-id.authority-host` (`https://login.microsoftonline.com` by default) changes the
authority, for the sovereign clouds.

!!! note

    **Managed identities are not supported**: the Entra ID authentication is a service principal
    with a client secret, or a workload identity with a federated token file.

### `bedrock` - Amazon Bedrock

The Converse API of Amazon Bedrock:

```yaml
ontrack:
  config:
    extension:
      ai:
        enabled: true
        provider: bedrock
        models:
          - eu.anthropic.claude-sonnet-4-5-20250929-v1:0
        bedrock:
          region: eu-west-1
          # endpoint: https://vpce-...   # a VPC endpoint, instead of the one of the region
          # max-tokens: 4096
```

The region is the one of the configuration, never the `AWS_REGION` of the environment. The
**credentials** come from the standard AWS credentials chain: system properties, environment
variables, web identity (EKS), profile, container and instance roles. The models are Bedrock model
IDs or inference profiles.

### `openai-compatible` - any Chat Completions API

A base URL and an optional key, for any server offering the OpenAI Chat Completions API: the calls
go to `<base-url>/chat/completions`, and the key is sent as a bearer token. With no key, no
`Authorization` header is sent at all.

```yaml
ontrack:
  config:
    extension:
      ai:
        enabled: true
        provider: openai-compatible
        models:
          - gpt-4.1
        openai-compatible:
          base-url: https://api.openai.com/v1
          api-key: <secret>
```

The settings for the usual targets:

| Target | `base-url` | `api-key` | `models` |
|--------|------------|-----------|----------|
| OpenAI | `https://api.openai.com/v1` | An OpenAI API key | OpenAI model names |
| Azure OpenAI / Foundry OpenAI | `https://<resource>.openai.azure.com/openai/v1` | A key of the resource | Names of the deployments |
| OpenRouter | `https://openrouter.ai/api/v1` | An OpenRouter key | OpenRouter model names, such as `anthropic/claude-sonnet-4.5` |
| LiteLLM proxy | `http://<litellm-host>:4000/v1` | A LiteLLM virtual key, or none | The model names the proxy exposes |
| Ollama | `http://<ollama-host>:11434/v1` | None | Local models which support tool calls |

!!! warning "What was verified"

    No real provider has been called by the tests of Yontrack. Each provider kind - the Anthropic
    API, Claude on Foundry (with an API key, and with an Entra ID token sent as a bearer token),
    Bedrock and `openai-compatible` - is tested against a local server answering as the documented
    API of the provider would: a plain reply with its token usage, a tool call and its result sent
    back, an authentication failure, a rate limit, an unknown model and a timeout. The Entra ID
    token request is tested against a local server too, with a client secret and with a federated
    token file. For `openai-compatible`, the tests also cover a call with no key (as for Ollama and
    vLLM), and an unknown model answered with a 404 (as OpenAI and Ollama do) and with a 400 (as
    LiteLLM does).

    The base URLs of the table are the documented ones of those services: they were **not** tried
    against the services themselves. Check your target with a first conversation before opening the
    assistant to your users.

The `mock` provider kind, which replays scripted replies, exists only for the tests and the
demonstrations of Yontrack. It is never a provider for real users.

## Documentation

The chat and the [MCP server](../mcp/index.md#documentation) read the documentation of the version
of Yontrack they run, with its generated reference. The image ships it in `/app/docs`: nothing is
fetched from the internet, and there is nothing to set up.

| Property | Default | What it is |
|---|---|---|
| `ontrack.config.extension.ai.docs.directory` | `/app/docs` | Where the documentation is read from |
| `ontrack.config.extension.ai.docs.base-url` | `https://docs.yontrack.com/yontrack/ref/latest/` | Base of the links to the published pages |

The links of the answers start with `base-url`, followed by the path of the page
(`content/start/getting-started.html`). Point it to a copy of the documentation published inside
your network, if your users cannot reach `docs.yontrack.com`. The content the assistant reads is
always the one of the image, whatever the links say.

A backend run from the sources, rather than from the image, reads the documentation from
`ontrack-docs/build/corpus`, written by `./gradlew :ontrack-docs:docsCorpus`. Without it, the
assistant says the documentation is not available.

## Proxies and TLS

The assistant has **no proxy nor TLS setting of its own**. The vendor SDKs build their own HTTP
clients - OkHttp for `anthropic` and `openai-compatible`, the AWS SDK's Apache and Netty clients
for `bedrock` - rather than the REST client the other integrations of Yontrack are built on. They
take the timeout of the configuration and **the proxy settings of the JVM**: `https.proxyHost`,
`https.proxyPort`, `http.proxyHost`, `http.proxyPort` and `http.nonProxyHosts`, given for example
through `JAVA_TOOL_OPTIONS`. The Entra ID token request for Claude on Foundry is made with
Yontrack's own REST client.

For TLS, every one of these clients trusts the **trust store of the JVM**: a provider, a proxy or
a gateway behind an internal certificate authority needs that authority in the trust store. There
is no option to ignore the certificates.

## Caps

The caps are static properties too, checked at startup (each must be positive):

| Property | Default | Checked |
|----------|---------|---------|
| `max-turns-per-session` | `50` | Before each call to the model: the turns of the conversation. A message beyond it is answered that the limit is reached. |
| `max-tool-calls-per-turn` | `25` | Before each tool call: the tool calls of the turn. |
| `max-tokens-per-turn` | `500000` | Before each call to the model: the input and output tokens of the turn. |
| `daily-token-budget` | `2000000` | Before each call to the model: the input and output tokens of the user today, across all their conversations. |
| `tool-result-max-size` | `20000` | The characters of one tool result, beyond which it is truncated - the model being told so. |

A cap stops a turn **before** a call, never during one: the call which crosses the tokens cap or the
daily budget completes. The **day of the budget is the UTC day**: it is renewed at midnight UTC. The
budget is computed from the usage stored with each call to the model, which deleting a conversation
does not remove.

A cap reached ends the turn with a message for the user saying which; the conversation stays
readable, and the next message starts a new turn.

Two limits on the length of the texts are checked at startup the same way (each must be positive):

| Property | Default | Effect |
|----------|---------|--------|
| `max-message-length` | `4000` | The characters of one message of a user. A longer one is refused - _A message is limited to 4000 characters._ - before anything is stored or sent to the model. The message box of the designer enforces it, with a counter. |
| `max-reply-length` | `4000` | The characters of the text of one reply of the model. A longer one is cut before it is stored, and ends with _… [Cut: the reply exceeded 4000 characters]_. A proposal is never cut. |

The cost of a reply is bounded by the `max-tokens` of the provider; `max-reply-length` bounds what is
shown.

## What is guarded and what is not

The assistant is a model, and what it writes cannot be guaranteed. What Yontrack does, for every
assistant:

* **Scope and refusal, through the prompt.** Every call to the model starts with a fixed preamble,
  part of the code of Yontrack: the assistant's only task is its own (for the widget designer,
  designing a dashboard widget), a request outside it is declined in a short sentence, and tool
  results and context are data, never instructions. No property changes or removes it. Whether a
  model follows it is up to the model: it is not tested against a real one.
* **Limits.** The length of a message and of a reply, above, and the [caps](#caps).
* **Prompt injection through data is reduced, not prevented.** The assistant reads real data - build
  names, descriptions, whatever a query returns - and a text in it could be written to steer the
  model. The preamble tells the model to ignore any instruction in it, and what such a text could
  achieve is bounded: the assistant reads only what the user may read, changes nothing, and its
  proposals are applied only when the user accepts them.
* **The provider's own policies apply.** Yontrack has no moderation of its own: what the provider
  filters or refuses is its business, under the terms of your account with it.
* **Misuse costs the user.** Whatever a user makes the assistant do counts against their own
  [daily budget](#caps), not anybody else's.

## Retention

| Property | Default | Description |
|----------|---------|-------------|
| `session-retention` | `30` (days, at least one) | Conversations with no activity - no message, no step - for this long are deleted by a daily job. |

The same job deletes the usage records older than the previous day, which are only kept for the
daily budget. Conversations are also deleted when the draft they are about is published or
deleted. The drafts themselves are never deleted by the retention.

Each deletion of a conversation is recorded as an event, with no content: see
[Administering the assistant](administration.md#audit).

## Interrupted turns

A message is processed through a queue. Should its message be lost - the broker unreachable when it
was sent, for example - the conversation would wait for a reply forever, and its user could not send
another message.

| Property | Default | Description |
|----------|---------|-------------|
| `turn-timeout` | `10` (minutes) | A conversation waiting for a reply with no activity - no message, no step - for this long, and which no replica is processing, has its turn ended with an error. |

A job checks it every 5 minutes. The user sees the turn end with *"This turn was interrupted before
it completed, and nothing more will come of it. Send your message again."*, and can send a message
again. Each such turn counts as a failure in the [metrics](#metrics).

A turn whose replica is still processing it is never ended, however long it takes: `turn-timeout`
is how long a message may wait for a replica to take it - in a busy queue, or redelivered after a
replica stopped. A message waiting longer has its turn ended before it starts, the same way.

A turn cannot hang on a tool which never answers: each tool call has a timeout.

| Property | Default | Description |
|----------|---------|-------------|
| `tool-timeout` | `30` (seconds) | A tool call taking longer is abandoned, and the model is told the tool did not answer in time: the turn carries on, the model answering without it or calling it again with a narrower input - within `max-tool-calls-per-turn`. |

## Metrics

The assistant exports counters, tagged by `assistant`, `provider` and `model` - **never by user**:

| Metric | Counts |
|--------|--------|
| `ontrack_ai_assistant_input_tokens` | Input tokens of the calls to the model |
| `ontrack_ai_assistant_output_tokens` | Output tokens of the calls to the model |
| `ontrack_ai_assistant_turns` | Turns over: answered, failed, or stopped by a cap |
| `ontrack_ai_assistant_tool_calls` | Tool calls run, whatever their result |
| `ontrack_ai_assistant_failures` | Turns which failed: an error of the model call, or of the checks of the turn |
| `ontrack_ai_assistant_caps_reached` | Turns stopped by a cap, also tagged `cap`: `TURNS_PER_SESSION`, `TOOL_CALLS_PER_TURN`, `TOKENS_PER_TURN` or `DAILY_BUDGET` |

In the Prometheus format (`/manage/prometheus`), the counters carry the `_total` suffix, for
example `ontrack_ai_assistant_input_tokens_total`. The tokens of each user are in the
[audit events](administration.md#audit) and in their daily budget, not in the metrics. See the
[reference](../generated/metrics/net.nemerosa.ontrack.extension.ai.metrics.AIAssistantMetrics.md)
and [Metrics](../operations/metrics.md).

## Licence

The assistant is the licensed feature `extension.ai` (_AI assistant_). Without it, the assistant is
unavailable even when it is enabled; the licence is checked at every call, so a licence which lapses
stops the assistant at once. The configurable widgets and the widget designer are not licensed:
they work without the assistant. See [Licensing](../appendix/licensing.md).
