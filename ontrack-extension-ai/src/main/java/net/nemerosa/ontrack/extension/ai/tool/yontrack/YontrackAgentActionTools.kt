package net.nemerosa.ontrack.extension.ai.tool.yontrack

import net.nemerosa.ontrack.extension.ai.agent.AgentActionRecord
import net.nemerosa.ontrack.extension.ai.agent.AgentActionService
import net.nemerosa.ontrack.extension.ai.agent.AgentActionStatus
import net.nemerosa.ontrack.extension.ai.tool.AIToolException
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import java.time.format.DateTimeFormatter

/**
 * `get_pending_action` (#2305): what became of a write the caller asked for in the `confirm` mode -
 * its status, its decision and, once run, its result or its error. A read tool, listed in every mode:
 * the model checks with it whether the user approved the action. Only the actions the caller asked
 * for - for an agent, those it asked for itself.
 *
 * The agent-action service is looked up lazily: it runs the write tools through the tool executor,
 * which lists this tool.
 */
@Component
class GetPendingActionYontrackTool(
    private val agentActionService: ObjectProvider<AgentActionService>,
) : AbstractYontrackTool(
    name = "get_pending_action",
    description = "Status of a write you asked for which waits for the approval of the user (status \"pending\"), " +
            "by the id the write returned: pending, approved, rejected, expired, executed or failed - with who " +
            "decided and when, and once it ran, its result or its error. You cannot approve it: the user does, in Yontrack.",
    schema = objectSchema(
        stringProperty("id", "ID of the agent action, as returned by the write"),
        "id",
    ),
) {
    override fun execute(input: JsonNode): JsonNode {
        val id = input.path("id").asString()
        val record = agentActionService.getObject().findRequestedAction(id)
            ?: throw AIToolException("No agent action `$id` asked for by you.")
        return toJson(record)
    }

    companion object {

        private fun date(value: java.time.LocalDateTime?): String? = value?.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

        /**
         * The JSON returned for an action
         */
        fun toJson(record: AgentActionRecord): JsonNode {
            val action = record.action
            return buildMap {
                put("id", action.id)
                put("status", action.status.name.lowercase())
                put("summary", action.summary)
                put("tool", action.tool)
                put("requestedAt", date(action.created))
                if (action.status == AgentActionStatus.PENDING) {
                    put("expiresAt", date(action.expires))
                }
                if (action.decided != null) {
                    put(
                        "decision", mapOf(
                            "by" to (record.decidedBy ?: if (action.status == AgentActionStatus.EXPIRED) null else "the write mode (auto)"),
                            "at" to date(action.decided),
                        )
                    )
                }
                if (action.executed != null) {
                    put("executedAt", date(action.executed))
                }
                action.result?.let { result ->
                    put("result", runCatching { result.parseAsJson() }.getOrElse { result })
                }
                action.error?.let { put("error", it) }
            }.asJson()
        }
    }
}
