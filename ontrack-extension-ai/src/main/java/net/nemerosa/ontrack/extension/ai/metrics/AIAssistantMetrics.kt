package net.nemerosa.ontrack.extension.ai.metrics

import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Tags
import net.nemerosa.ontrack.common.api.APIDescription
import net.nemerosa.ontrack.common.api.APIName
import net.nemerosa.ontrack.common.doc.MetricsDocumentation
import net.nemerosa.ontrack.common.doc.MetricsMeterDocumentation
import net.nemerosa.ontrack.common.doc.MetricsMeterTag
import net.nemerosa.ontrack.common.doc.MetricsMeterType
import net.nemerosa.ontrack.extension.ai.session.AIAssistantCap
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSession
import net.nemerosa.ontrack.model.docs.DocumentationIgnore
import org.springframework.stereotype.Component

/**
 * Metrics of the AI assistant. Tagged by assistant, provider and model - never by user: the use of
 * each user is in the events (one per session) and in their daily budget.
 */
@Suppress("ConstPropertyName")
@MetricsDocumentation
@APIName("AI assistant metrics")
@APIDescription(
    "Metrics of the AI assistant: the tokens of the calls to the model, the turns, the tool calls, the " +
            "failures and the caps reached. Tagged by assistant, provider and model, never by user. Counted " +
            "once the step is stored, so that a turn resumed on another replica is not counted twice."
)
object AIAssistantMetrics {

    @APIDescription("Input tokens of the calls to the model")
    @MetricsMeterDocumentation(
        type = MetricsMeterType.COUNT,
        tags = [
            MetricsMeterTag(Tags.ASSISTANT, "ID of the assistant"),
            MetricsMeterTag(Tags.PROVIDER, "Kind of the provider"),
            MetricsMeterTag(Tags.MODEL, "Model called"),
        ]
    )
    const val inputTokens = "ontrack_ai_assistant_input_tokens"

    @APIDescription("Output tokens of the calls to the model")
    @MetricsMeterDocumentation(
        type = MetricsMeterType.COUNT,
        tags = [
            MetricsMeterTag(Tags.ASSISTANT, "ID of the assistant"),
            MetricsMeterTag(Tags.PROVIDER, "Kind of the provider"),
            MetricsMeterTag(Tags.MODEL, "Model called"),
        ]
    )
    const val outputTokens = "ontrack_ai_assistant_output_tokens"

    @APIDescription("Turns over: answered, failed, or stopped by a cap")
    @MetricsMeterDocumentation(
        type = MetricsMeterType.COUNT,
        tags = [
            MetricsMeterTag(Tags.ASSISTANT, "ID of the assistant"),
            MetricsMeterTag(Tags.PROVIDER, "Kind of the provider"),
            MetricsMeterTag(Tags.MODEL, "Model of the session"),
        ]
    )
    const val turns = "ontrack_ai_assistant_turns"

    @APIDescription("Tool calls run, whatever their result")
    @MetricsMeterDocumentation(
        type = MetricsMeterType.COUNT,
        tags = [
            MetricsMeterTag(Tags.ASSISTANT, "ID of the assistant"),
            MetricsMeterTag(Tags.PROVIDER, "Kind of the provider"),
            MetricsMeterTag(Tags.MODEL, "Model of the session"),
        ]
    )
    const val toolCalls = "ontrack_ai_assistant_tool_calls"

    @APIDescription("Turns which failed: an error of the model call, or of the checks of the turn")
    @MetricsMeterDocumentation(
        type = MetricsMeterType.COUNT,
        tags = [
            MetricsMeterTag(Tags.ASSISTANT, "ID of the assistant"),
            MetricsMeterTag(Tags.PROVIDER, "Kind of the provider"),
            MetricsMeterTag(Tags.MODEL, "Model of the session"),
        ]
    )
    const val failures = "ontrack_ai_assistant_failures"

    @APIDescription("Turns stopped by a cap")
    @MetricsMeterDocumentation(
        type = MetricsMeterType.COUNT,
        tags = [
            MetricsMeterTag(Tags.ASSISTANT, "ID of the assistant"),
            MetricsMeterTag(Tags.PROVIDER, "Kind of the provider"),
            MetricsMeterTag(Tags.MODEL, "Model of the session"),
            MetricsMeterTag(
                Tags.CAP,
                "Cap reached: TURNS_PER_SESSION, TOOL_CALLS_PER_TURN, TOKENS_PER_TURN or DAILY_BUDGET"
            ),
        ]
    )
    const val capsReached = "ontrack_ai_assistant_caps_reached"

    @DocumentationIgnore
    object Tags {
        const val ASSISTANT = "assistant"
        const val PROVIDER = "provider"
        const val MODEL = "model"
        const val CAP = "cap"
    }
}

/**
 * Where a metric of the assistant comes from: its tags.
 */
data class AIAssistantMetricsSource(
    val assistant: String,
    val provider: String,
    val model: String,
) {
    companion object {
        /**
         * Source of the metrics of the turns of a session.
         *
         * @param session The session
         * @param provider Kind of the provider, as configured
         */
        fun of(session: AIAssistantSession, provider: String) = AIAssistantMetricsSource(
            assistant = session.assistant,
            provider = provider.trim(),
            model = session.model,
        )
    }
}

/**
 * Records the [metrics of the assistant][AIAssistantMetrics].
 */
@Component
class AIAssistantMeters(
    private val meterRegistry: MeterRegistry,
) {

    fun tokens(source: AIAssistantMetricsSource, input: Long, output: Long) {
        if (input > 0) {
            count(AIAssistantMetrics.inputTokens, source, input.toDouble())
        }
        if (output > 0) {
            count(AIAssistantMetrics.outputTokens, source, output.toDouble())
        }
    }

    fun turn(source: AIAssistantMetricsSource) = count(AIAssistantMetrics.turns, source)

    fun toolCall(source: AIAssistantMetricsSource) = count(AIAssistantMetrics.toolCalls, source)

    fun failure(source: AIAssistantMetricsSource) = count(AIAssistantMetrics.failures, source)

    fun capReached(source: AIAssistantMetricsSource, cap: AIAssistantCap) =
        count(AIAssistantMetrics.capsReached, source, extra = Tags.of(AIAssistantMetrics.Tags.CAP, cap.name))

    private fun count(name: String, source: AIAssistantMetricsSource, amount: Double = 1.0, extra: Tags = Tags.empty()) {
        meterRegistry.counter(
            name,
            Tags.of(
                AIAssistantMetrics.Tags.ASSISTANT, source.assistant,
                AIAssistantMetrics.Tags.PROVIDER, source.provider,
                AIAssistantMetrics.Tags.MODEL, source.model,
            ).and(extra)
        ).increment(amount)
    }
}
