package net.nemerosa.ontrack.extension.ai

import net.nemerosa.ontrack.common.api.APIDescription
import net.nemerosa.ontrack.common.api.APIName
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.stereotype.Component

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
        "Kind of the model provider. `mock` replays scripted replies, for tests and demonstrations " +
                "only. Required when the assistant is enabled."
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

    @APIDescription("Options of the `mock` provider")
    var mock = MockProperties()

    /**
     * Options of the `mock` provider.
     */
    class MockProperties {
        @APIDescription(
            "Scripted replies, as a JSON array. Each reply has an optional `text`, optional " +
                    "`toolCalls` (`id`, `name`, `arguments`) and an optional `usage` " +
                    "(`inputTokens`, `outputTokens`). The reply to a call is the one whose index " +
                    "is the number of model replies already in the conversation. Exactly one of " +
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
    }
}
