package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.extension.ai.provider.AIAssistantMessage
import net.nemerosa.ontrack.extension.ai.provider.AIMessage
import net.nemerosa.ontrack.extension.ai.provider.AIToolCall
import net.nemerosa.ontrack.extension.ai.provider.AIToolResult
import net.nemerosa.ontrack.extension.ai.provider.AIToolResultMessage
import net.nemerosa.ontrack.extension.ai.provider.AIUserMessage
import net.nemerosa.ontrack.json.asJson

/**
 * From the stored steps of a session to what the engine does next.
 */
object AIAssistantSessionMessages {

    /**
     * Messages sent to the model, from the stored steps, in order. The errors, the caps reached and
     * the pending actions are not sent; the outcome of an action is, as a message from Yontrack
     * (#2311).
     *
     * The result of each tool call is stored as a step of its own: the results of the calls of a
     * model reply are sent as **one** message, in the order of the calls, as the providers expect.
     * A call with no stored result - a turn which failed or was stopped while running its tools -
     * is answered with an error, for the conversation sent to stay valid.
     */
    fun toMessages(steps: List<AIAssistantSessionStep>): List<AIMessage> {
        val messages = mutableListOf<AIMessage>()
        var index = 0
        while (index < steps.size) {
            val step = steps[index++]
            when (step.kind) {
                AIAssistantSessionStepKind.USER_MESSAGE -> messages += AIUserMessage(step.text ?: "")
                AIAssistantSessionStepKind.MODEL_REPLY -> {
                    messages += AIAssistantMessage(text = step.text, toolCalls = step.toolCalls)
                    // The results which follow the reply
                    val results = mutableListOf<AIToolResult>()
                    while (index < steps.size && steps[index].kind == AIAssistantSessionStepKind.TOOL_RESULTS) {
                        results += steps[index++].toolResults
                    }
                    if (step.toolCalls.isNotEmpty()) {
                        val byId = results.associateBy { it.toolCallId }
                        messages += AIToolResultMessage(
                            step.toolCalls.map { call -> byId[call.id] ?: notRun(call) }
                        )
                    }
                }
                // Results without a reply calling the tools: not sent
                AIAssistantSessionStepKind.TOOL_RESULTS -> {}
                AIAssistantSessionStepKind.ERROR -> {}
                // A cap reached is for the user, not for the model
                AIAssistantSessionStepKind.CAP_REACHED -> {}
                // The tool result of the write says it is pending
                AIAssistantSessionStepKind.PENDING_ACTION -> {}
                // What became of a pending write: its text is written by Yontrack
                AIAssistantSessionStepKind.ACTION_OUTCOME -> messages += AIUserMessage(step.text ?: "")
            }
        }
        return messages
    }

    /**
     * Tool calls of the last model reply of a turn which have no stored result yet.
     *
     * @param turnSteps Stored steps of the turn, in order
     */
    fun pendingToolCalls(turnSteps: List<AIAssistantSessionStep>): List<AIToolCall> {
        val lastReply = turnSteps.indexOfLast { it.kind == AIAssistantSessionStepKind.MODEL_REPLY }
        if (lastReply < 0) {
            return emptyList()
        }
        val done = turnSteps.drop(lastReply + 1)
            .filter { it.kind == AIAssistantSessionStepKind.TOOL_RESULTS }
            .flatMap { it.toolResults }
            .map { it.toolCallId }
            .toSet()
        return turnSteps[lastReply].toolCalls.filter { it.id !in done }
    }

    private fun notRun(call: AIToolCall) = AIToolResult(
        toolCallId = call.id,
        name = call.name,
        content = mapOf("error" to "The tool was not run.").asJson().toString(),
    )
}
