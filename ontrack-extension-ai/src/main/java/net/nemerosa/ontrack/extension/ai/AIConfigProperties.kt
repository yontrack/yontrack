package net.nemerosa.ontrack.extension.ai

import net.nemerosa.ontrack.common.api.APIDescription
import net.nemerosa.ontrack.common.api.APIName
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.convert.DurationUnit
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.temporal.ChronoUnit

/**
 * Static configuration of the AI assistant (ADR 0025).
 *
 * These properties are the only configuration of the assistant - no settings page, no CasC
 * context, nothing in the database: where Yontrack data may be sent is a boundary set by whoever
 * deploys Yontrack. Changing them needs a restart.
 *
 * Checked at startup by [AIConfigValidation] when [enabled] is true. The credentials of a provider
 * are secrets: they never appear in a log, in a GraphQL field, nor in an error message, and the
 * actuator endpoints which could show them (`env`, `configprops`) are not exposed - and mask
 * values even when they are.
 *
 * Only public, bindable properties here: every one of them is published by the generated
 * configuration documentation.
 */
@Component
@ConfigurationProperties(prefix = AIConfigProperties.PREFIX)
@APIName("AI assistant configuration")
@APIDescription(
    "Configuration of the AI assistant, which calls a model through the provider chosen by the " +
            "deployer. When it is enabled, prompts, messages and the results of the tools - real " +
            "Yontrack data - are sent to that provider."
)
class AIConfigProperties {

    @APIDescription(
        "Enables the AI assistant. Disabled by default: no provider is built and the assistant is " +
                "unavailable to everyone."
    )
    var enabled: Boolean = false

    @APIDescription(
        "Kind of the model provider: `anthropic` (the Anthropic API, or Claude on Microsoft Foundry), " +
                "`bedrock` (Amazon Bedrock, Converse API), `openai-compatible` (any Chat Completions API: " +
                "OpenAI, Azure/Foundry OpenAI, OpenRouter, LiteLLM, vLLM, Ollama...), or `mock`, which " +
                "replays scripted replies, for tests and demonstrations only. Only the provider of this " +
                "kind is built. Required when the assistant is enabled."
    )
    var provider: String = ""

    @APIDescription(
        "Models a user may choose from. A user chooses only when more than one is listed. " +
                "Required when the assistant is enabled."
    )
    var models: List<String> = emptyList()

    @APIDescription(
        "Model used when the user does not choose one. It must be one of `models`. When blank, " +
                "the only model of `models`; required when `models` lists several."
    )
    var defaultModel: String = ""

    @APIDescription(
        "Timeout of one call to the model, for the `anthropic`, `bedrock` and `openai-compatible` " +
                "providers. A call taking longer fails the turn."
    )
    @DurationUnit(ChronoUnit.SECONDS)
    var timeout: Duration = Duration.ofSeconds(120)

    @APIDescription(
        "Number of times the client of the provider retries a call which failed on a connection " +
                "error, a timeout, a rate limit or a server error, before the turn fails. 0 disables the " +
                "retries."
    )
    var maxRetries: Int = 2

    @APIDescription(
        "Maximum size, in characters, of the result of one tool call. A longer result is truncated " +
                "before it is stored and sent to the model, which is told so. The results of the tools " +
                "are real Yontrack data, sent to the provider."
    )
    var toolResultMaxSize: Int = 20_000

    @APIDescription(
        "Timeout of one tool call of the model. A call taking longer is abandoned, and the model is " +
                "told the tool did not answer in time, the turn carrying on: a tool which never returns " +
                "does not leave its session running. In seconds when no unit is given."
    )
    @DurationUnit(ChronoUnit.SECONDS)
    var toolTimeout: Duration = Duration.ofSeconds(30)

    @APIDescription(
        "Maximum length, in characters, of a message of the user. A longer message is refused before " +
                "anything is stored or sent to the model."
    )
    var maxMessageLength: Int = 4_000

    @APIDescription(
        "Maximum length, in characters, of the text of a reply of the model. A longer text is cut, " +
                "saying so, before it is stored and shown. The tool calls of a reply - a proposal - are " +
                "never cut."
    )
    var maxReplyLength: Int = 4_000

    @APIDescription(
        "Maximum number of turns of one session - a turn being a message of the user and everything done " +
                "to answer it. A message beyond it is answered with a step saying the limit is reached: the " +
                "user starts a new session."
    )
    var maxTurnsPerSession: Int = 50

    @APIDescription(
        "Maximum number of tool calls in one turn. Once it is reached, the turn stops with a step " +
                "saying so, before the next tool call."
    )
    var maxToolCallsPerTurn: Int = 25

    @APIDescription(
        "Maximum number of tokens, input and output, of the calls to the model in one turn. Once it is " +
                "reached, the turn stops with a step saying so, before the next call: the call which crosses " +
                "it is not cut short."
    )
    var maxTokensPerTurn: Long = 500_000

    @APIDescription(
        "Daily budget of tokens, input and output, of each user, across all their sessions. The day is " +
                "the UTC day: the budget is renewed at midnight UTC. Computed from the usage stored with each " +
                "call to the model, which deleting a session does not remove. Once it is used up, the turns " +
                "stop with a step saying so, before the next call to the model."
    )
    var dailyTokenBudget: Long = 2_000_000

    @APIDescription(
        "Sessions with no activity - no message, no step - for this long are deleted by a daily job, " +
                "which records their end in the events. In days when no unit is given."
    )
    @DurationUnit(ChronoUnit.DAYS)
    var sessionRetention: Duration = Duration.ofDays(30)

    @APIDescription(
        "A session left running with no activity - no message, no step - for this long, and which no " +
                "replica is processing, has its pending turns ended with an error, so that its user can " +
                "send a message again: its queue message was lost. Checked by a job every 5 minutes. A turn " +
                "being processed is never ended: this is the longest a message may wait for a replica to take " +
                "it - in a busy queue, or redelivered after a replica stopped. In minutes when no unit is given."
    )
    @DurationUnit(ChronoUnit.MINUTES)
    var turnTimeout: Duration = Duration.ofMinutes(10)

    @APIDescription(
        "Agent actions: the writes the agents asked for through the MCP server, recorded whatever the " +
                "write mode. Used with the AI assistant disabled as well."
    )
    var agentActions = AgentActionsProperties()

    @APIDescription(
        "The Yontrack documentation, which the chat and the MCP server search and read (`search_docs`, " +
                "`read_doc`). Used with the AI assistant disabled as well, by the MCP server."
    )
    var docs = DocsProperties()

    @APIDescription("Options of the `anthropic` provider")
    var anthropic = AnthropicProperties()

    @APIDescription("Options of the `bedrock` provider")
    var bedrock = BedrockProperties()

    @APIDescription("Options of the `openai-compatible` provider")
    var openaiCompatible = OpenAICompatibleProperties()

    @APIDescription("Options of the `mock` provider")
    var mock = MockProperties()

    /**
     * Agent actions (#2304, #2305).
     */
    class AgentActionsProperties {
        @APIDescription(
            "Agent actions older than this are deleted by a daily job. In days when no unit is given."
        )
        @DurationUnit(ChronoUnit.DAYS)
        var retention: Duration = Duration.ofDays(30)

        @APIDescription(
            "In the `confirm` write mode, how long an agent action waits for the approval of its owner. " +
                    "Past it, the action can no longer be approved, and a job marks it expired. In minutes " +
                    "when no unit is given."
        )
        @DurationUnit(ChronoUnit.MINUTES)
        var expiry: Duration = Duration.ofMinutes(10)
    }

    /**
     * The documentation corpus (#2313).
     */
    class DocsProperties {
        @APIDescription(
            "Directory of the documentation corpus: the markdown of the documentation of this version, " +
                    "with its `index.json`. The image ships it in `/app/docs`. When the directory has no " +
                    "corpus, the documentation tools say the documentation is not available."
        )
        var directory: String = "/app/docs"

        @APIDescription(
            "Base URL of the published documentation, which the links of the documentation tools start " +
                    "with: the path of a page, `content/start/getting-started.html`, is appended to it."
        )
        var baseUrl: String = "https://docs.yontrack.com/yontrack/ref/latest/"
    }

    /**
     * Where the `anthropic` provider calls Claude.
     */
    enum class AnthropicVariant {
        /** The Anthropic API */
        ANTHROPIC,

        /** Claude on Microsoft Foundry */
        FOUNDRY,
    }

    /**
     * Options of the `anthropic` provider.
     */
    class AnthropicProperties {
        @APIDescription(
            "Where Claude is called: `ANTHROPIC` for the Anthropic API, `FOUNDRY` for Claude on " +
                    "Microsoft Foundry. The Messages API, the tool calls and the token usage are the same."
        )
        var variant: AnthropicVariant = AnthropicVariant.ANTHROPIC

        @APIDescription(
            "API key. Required, but for Claude on Foundry with the Entra ID authentication. " +
                    "A secret: it never appears in a log nor in a message."
        )
        var apiKey: String = ""

        @APIDescription(
            "Base URL of the API. For the Anthropic API, `https://api.anthropic.com` when blank. For " +
                    "Claude on Foundry, the `/anthropic` endpoint of the resource " +
                    "(`https://<resource>.services.ai.azure.com/anthropic`), when `foundry.resource` is not set."
        )
        var baseUrl: String = ""

        @APIDescription("Maximum number of tokens of one reply, which the Messages API requires")
        var maxTokens: Int = 4096

        @APIDescription("Options of Claude on Microsoft Foundry, used when `variant` is `FOUNDRY`")
        var foundry = FoundryProperties()

        /**
         * Options of Claude on Microsoft Foundry.
         */
        class FoundryProperties {
            @APIDescription(
                "Name of the Foundry resource, giving the endpoint " +
                        "`https://<resource>.services.ai.azure.com/anthropic`. Exactly one of `resource` and " +
                        "`base-url` must be set. The models are the names of the deployments."
            )
            var resource: String = ""

            @APIDescription(
                "Authentication to Foundry: `API_KEY` sends `anthropic.api-key`, `ENTRA_ID` gets a token from " +
                        "Microsoft Entra ID for a service principal (client secret) or a workload identity " +
                        "(federated token file). Managed identities are not supported."
            )
            var authentication: FoundryAuthentication = FoundryAuthentication.API_KEY

            @APIDescription("Microsoft Entra ID, used when `authentication` is `ENTRA_ID`")
            var entraId = EntraIdProperties()
        }
    }

    /**
     * Authentication to Claude on Microsoft Foundry.
     */
    enum class FoundryAuthentication {
        /** API key of the resource */
        API_KEY,

        /** Token from Microsoft Entra ID */
        ENTRA_ID,
    }

    /**
     * Microsoft Entra ID: the client credentials flow, with a secret or a federated token.
     */
    class EntraIdProperties {
        @APIDescription("ID of the Entra ID tenant (directory)")
        var tenantId: String = ""

        @APIDescription("Client ID of the application (service principal) or of the workload identity")
        var clientId: String = ""

        @APIDescription(
            "Client secret of the application. Exactly one of `client-secret` and " +
                    "`federated-token-file` must be set. A secret: it never appears in a log nor in a message."
        )
        var clientSecret: String = ""

        @APIDescription(
            "Path to the federated token of a workload identity (on AKS, the value of " +
                    "`AZURE_FEDERATED_TOKEN_FILE`), read again at each token request"
        )
        var federatedTokenFile: String = ""

        @APIDescription("Entra ID authority host, for the sovereign clouds")
        var authorityHost: String = "https://login.microsoftonline.com"
    }

    /**
     * Options of the `bedrock` provider.
     */
    class BedrockProperties {
        @APIDescription(
            "AWS region of Bedrock, for example `eu-west-1`. Required. The credentials come from the " +
                    "standard AWS credentials chain: system properties, environment variables, web " +
                    "identity, profile, container and instance roles."
        )
        var region: String = ""

        @APIDescription(
            "Endpoint of the Bedrock runtime, to use instead of the one of the region (a VPC " +
                    "endpoint, for example). Optional."
        )
        var endpoint: String = ""

        @APIDescription("Maximum number of tokens of one reply")
        var maxTokens: Int = 4096
    }

    /**
     * Options of the `openai-compatible` provider.
     */
    class OpenAICompatibleProperties {
        @APIDescription(
            "Base URL of the Chat Completions API, the calls going to `<base-url>/chat/completions`: " +
                    "`https://api.openai.com/v1`, `https://<resource>.openai.azure.com/openai/v1`, " +
                    "`https://openrouter.ai/api/v1`, `http://localhost:11434/v1` for Ollama... Required."
        )
        var baseUrl: String = ""

        @APIDescription(
            "API key, sent as a bearer token. Optional: when blank, no `Authorization` header is sent " +
                    "(Ollama, vLLM or LiteLLM without a key). A secret: it never appears in a log nor in a message."
        )
        var apiKey: String = ""
    }

    /**
     * Options of the `mock` provider.
     */
    class MockProperties {
        @APIDescription(
            "Scripted replies, as a JSON array. Each reply has an optional `text`, optional " +
                    "`toolCalls` (`id`, `name`, `arguments`) and an optional `usage` " +
                    "(`inputTokens`, `outputTokens`). The reply to a call is the one whose index " +
                    "is the number of model replies already in the conversation. A JSON object of " +
                    "such arrays gives named scripts instead: a conversation replays the one its first " +
                    "message names with `[mock:<name>]`. `{{input}}`, in a text or in a string of the " +
                    "arguments, is replaced by that first message, without its marker. Exactly one of " +
                    "`script` and `script-file` must be set."
        )
        var script: String = ""

        @APIDescription("Path to a file holding the scripted replies, in the format of `script`")
        var scriptFile: String = ""
    }

    companion object {
        /** Prefix of the properties */
        const val PREFIX = "ontrack.config.extension.ai"

        /** Property switching the assistant on */
        const val ENABLED = "$PREFIX.enabled"

        /** Property naming the provider kind */
        const val PROVIDER = "$PREFIX.provider"

        /** Property listing the allowed models */
        const val MODELS = "$PREFIX.models"

        /** Property naming the default model */
        const val DEFAULT_MODEL = "$PREFIX.default-model"

        /** Property of the timeout of a call */
        const val TIMEOUT = "$PREFIX.timeout"

        /** Property of the number of retries of a call */
        const val MAX_RETRIES = "$PREFIX.max-retries"

        /** Property of the maximum size of a tool result */
        const val TOOL_RESULT_MAX_SIZE = "$PREFIX.tool-result-max-size"

        /** Property of the timeout of a tool call */
        const val TOOL_TIMEOUT = "$PREFIX.tool-timeout"

        /** Property of the maximum length of a message of the user */
        const val MAX_MESSAGE_LENGTH = "$PREFIX.max-message-length"

        /** Property of the maximum length of the text of a reply */
        const val MAX_REPLY_LENGTH = "$PREFIX.max-reply-length"

        /** Property of the maximum number of turns per session */
        const val MAX_TURNS_PER_SESSION = "$PREFIX.max-turns-per-session"

        /** Property of the maximum number of tool calls per turn */
        const val MAX_TOOL_CALLS_PER_TURN = "$PREFIX.max-tool-calls-per-turn"

        /** Property of the maximum number of tokens per turn */
        const val MAX_TOKENS_PER_TURN = "$PREFIX.max-tokens-per-turn"

        /** Property of the daily token budget per user */
        const val DAILY_TOKEN_BUDGET = "$PREFIX.daily-token-budget"

        /** Property of the retention of the idle sessions */
        const val SESSION_RETENTION = "$PREFIX.session-retention"
    }
}
