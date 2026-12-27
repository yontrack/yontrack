package net.nemerosa.ontrack.extension.ai.agent

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.tool.AIToolExecutor
import net.nemerosa.ontrack.extension.ai.tool.AIToolOutcome
import net.nemerosa.ontrack.extension.ai.tool.AIWriteToolRegistry
import net.nemerosa.ontrack.model.events.EventPostService
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.structure.StructureService
import org.springframework.stereotype.Service
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.JsonNodeFactory
import java.security.MessageDigest
import java.time.LocalDateTime
import java.util.*

/**
 * Runs the writes of the agents as [agent actions][AgentAction].
 *
 * Not transactional: the action is committed before the write runs - on a thread of its own, in a
 * transaction of its own - so that a write never runs unrecorded, and its outcome is committed after.
 */
@Service
class AgentActionServiceImpl(
    private val writeToolRegistry: AIWriteToolRegistry,
    private val toolExecutor: AIToolExecutor,
    private val writeModeService: AgentWriteModeService,
    private val repository: AgentActionRepository,
    private val securityService: SecurityService,
    private val structureService: StructureService,
    private val eventPostService: EventPostService,
    private val config: AIConfigProperties,
) : AgentActionService {

    override fun run(
        channel: AgentChannel,
        tool: String,
        arguments: JsonNode,
        context: AgentActionContext,
    ): AgentActionResult {
        val writeTool = writeToolRegistry.findTool(tool)
            ?: return refused("No tool named `$tool`.")
        val account = securityService.currentUser?.account
            ?: return refused("Writes need an authenticated account.")
        // The mode, resolved on every call: it may have changed since the tools were listed
        val mode = writeModeService.getEffectiveMode(channel)
        if (!mode.writes) {
            return refused(notEnabledMessage(mode, account.isAgent))
        }
        val problems = writeToolRegistry.validateInput(tool, arguments)
        if (problems.isNotEmpty()) {
            return refused("Invalid input for the tool `$tool`: ${problems.joinToString("; ")}")
        }
        // Recording
        val project = writeTool.project(arguments)?.let { structureService.findProjectByNameIfAuthorized(it) }
        val agentSession = securityService.currentActor?.agentSession
        val now = Time.now()
        val action = AgentAction(
            id = UUID.randomUUID().toString(),
            accountId = account.id(),
            ownerId = account.owner?.id() ?: account.id(),
            channel = channel,
            tool = tool,
            arguments = arguments,
            hash = hash(tool, arguments),
            summary = writeTool.summarize(arguments).take(MAX_SUMMARY),
            clientName = context.clientName?.take(MAX_CLIENT_NAME),
            agentSession = agentSession?.id,
            agentSessionLink = agentSession?.link,
            projectId = project?.id(),
            // Approved by the auto mode itself, no one deciding
            status = AgentActionStatus.APPROVED,
            created = now,
            decided = now,
            decidedBy = null,
            executed = null,
            result = null,
            error = null,
        )
        repository.create(action)
        // Running, as the caller - not narrowed to read-only
        val outcome = toolExecutor.callWrite(writeTool, arguments)
        val executed = Time.now()
        val ran = when (outcome) {
            is AIToolOutcome.Success -> action.copy(
                status = AgentActionStatus.EXECUTED,
                executed = executed,
                result = truncate(outcome.result.toString()),
            )

            is AIToolOutcome.Failure -> action.copy(
                status = AgentActionStatus.FAILED,
                executed = executed,
                error = truncate(outcome.message),
            )
        }
        repository.markRun(ran.id, ran.status, executed, ran.result, ran.error)
        eventPostService.post(AgentActionEvents.run(ran, account.email, project))
        return AgentActionResult(outcome = outcome, actionId = action.id)
    }

    override fun purge(): Int = purge(Time.now())

    /**
     * Deletes the actions created before [now] minus the retention period
     */
    fun purge(now: LocalDateTime): Int =
        repository.deleteBefore(now.minus(config.agentActions.retention))

    private fun truncate(text: String): String = AIToolExecutor.truncate(text, config.toolResultMaxSize)

    private fun refused(message: String) = AgentActionResult(outcome = AIToolOutcome.Failure(message), actionId = null)

    companion object {

        private const val MAX_SUMMARY = 500
        private const val MAX_CLIENT_NAME = 200

        /**
         * What a caller whose mode does not allow writes is told
         */
        fun notEnabledMessage(mode: AgentWriteMode, agent: Boolean): String =
            "Writes are not enabled for your account on this channel (mode: ${mode.label}). " +
                    if (agent) {
                        "The owner of the agent changes it on the page of the agent in Yontrack."
                    } else {
                        "Change it in your Yontrack profile."
                    }

        /**
         * SHA-256 of the tool and of its canonical arguments, in hexadecimal
         */
        fun hash(tool: String, arguments: JsonNode): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("$tool\n${canonical(arguments)}".toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        /**
         * The JSON of a node, the keys of its objects sorted, at every level
         */
        fun canonical(node: JsonNode): String = sorted(node).toString()

        private fun sorted(node: JsonNode): JsonNode = when {
            node.isObject -> JsonNodeFactory.instance.objectNode().apply {
                node.propertyNames().sorted().forEach { set(it, sorted(node.get(it))) }
            }

            node.isArray -> JsonNodeFactory.instance.arrayNode().apply {
                node.values().forEach { add(sorted(it)) }
            }

            else -> node
        }
    }
}
