package net.nemerosa.ontrack.extension.ai.agent

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.security.AgentActionsAudit
import net.nemerosa.ontrack.extension.ai.tool.AIToolExecutor
import net.nemerosa.ontrack.extension.ai.tool.AIToolOutcome
import net.nemerosa.ontrack.extension.ai.tool.AIWriteToolRegistry
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.events.EventPostService
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.AccountService
import net.nemerosa.ontrack.model.security.AuthenticationStorageService
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.Project
import net.nemerosa.ontrack.model.structure.StructureService
import net.nemerosa.ontrack.model.support.OntrackConfigProperties
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Service
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.JsonNodeFactory
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.*

/**
 * Runs the writes of the agents as [agent actions][AgentAction].
 *
 * Not transactional: the action is committed before the write runs - on a thread of its own, in a
 * transaction of its own - so that a write never runs unrecorded, and its outcome is committed after.
 * A decision is a conditional update of its row, so that two replicas never both decide an action.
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
    private val accountService: AccountService,
    private val authenticationStorageService: AuthenticationStorageService,
    private val ontrackConfigProperties: OntrackConfigProperties,
    private val decisionListeners: ObjectProvider<AgentActionDecisionListener>,
) : AgentActionService {

    private val logger = LoggerFactory.getLogger(AgentActionServiceImpl::class.java)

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
        val actor = securityService.currentActor
        val actorSession = actor?.agentSession
        val now = Time.now()
        val confirm = mode == AgentWriteMode.CONFIRM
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
            // The session the channel knows of, else the one the agent gave
            agentSession = (context.agentSession ?: actorSession?.id)?.take(MAX_AGENT_SESSION),
            agentSessionLink = (if (context.agentSession != null) context.agentSessionLink else actorSession?.link)
                ?.take(MAX_AGENT_SESSION_LINK),
            projectId = project?.id(),
            // Confirm: waiting for its owner. Auto: approved by the mode itself, no one deciding
            status = if (confirm) AgentActionStatus.PENDING else AgentActionStatus.APPROVED,
            created = now,
            decided = if (confirm) null else now,
            decidedBy = null,
            executed = null,
            result = null,
            error = null,
            expires = if (confirm) now.plus(config.agentActions.expiry) else null,
            actor = actor,
        )
        repository.create(action)
        if (confirm) {
            return pending(action)
        }
        // Running, as the caller - not narrowed to read-only
        val outcome = execute(action, account.email, project)
        return AgentActionResult(outcome = outcome, actionId = action.id)
    }

    override fun approve(id: String): AgentActionRecord {
        val (action, decider) = decidable(id)
        // The requester, as it was when it asked: its effective mode must still allow writes
        val requester = securityService.asAdmin { accountService.getAccount(ID.of(action.accountId)) }
        var mode = AgentWriteMode.READ_ONLY
        asRequester(action, requester) { mode = writeModeService.getEffectiveMode(action.channel) }
        if (!mode.writes) {
            throw AgentActionWritesNotEnabledException(mode)
        }
        val now = Time.now()
        if (!repository.decide(id, AgentActionStatus.APPROVED, now, decider.id())) {
            throw notDecidable(id)
        }
        val project = project(action)
        val approved = action.copy(status = AgentActionStatus.APPROVED, decided = now, decidedBy = decider.id())
        eventPostService.post(AgentActionEvents.decided(approved, requester.email, project, decider.email))
        // What was approved is what runs
        if (hash(action.tool, action.arguments) != action.hash) {
            val executed = Time.now()
            val error = "The arguments of the action do not match what was asked for: it is not run."
            repository.markRun(id, AgentActionStatus.FAILED, executed, null, error)
            eventPostService.post(
                AgentActionEvents.run(
                    approved.copy(status = AgentActionStatus.FAILED, executed = executed, error = error),
                    requester.email,
                    project,
                )
            )
        } else {
            asRequester(action, requester) { execute(approved, requester.email, project) }
        }
        return decided(id)
    }

    override fun reject(id: String): AgentActionRecord {
        val (action, decider) = decidable(id)
        val now = Time.now()
        if (!repository.decide(id, AgentActionStatus.REJECTED, now, decider.id())) {
            throw notDecidable(id)
        }
        val requester = securityService.asAdmin { accountService.getAccount(ID.of(action.accountId)) }
        eventPostService.post(
            AgentActionEvents.decided(
                action.copy(status = AgentActionStatus.REJECTED, decided = now, decidedBy = decider.id()),
                requester.email,
                project(action),
                decider.email,
            )
        )
        return decided(id)
    }

    /**
     * The action once decided, the [listeners][AgentActionDecisionListener] told of it
     */
    private fun decided(id: String): AgentActionRecord {
        val record = repository.findRecordById(id) ?: throw AgentActionNotFoundException(id)
        decisionListeners.orderedStream().forEach { listener ->
            try {
                listener.onDecided(record)
            } catch (any: Exception) {
                logger.error("The listener ${listener::class.java.name} failed on the decision of the agent action $id", any)
            }
        }
        return record
    }

    override fun expire(): Int = expire(Time.now())

    /**
     * Marks expired the pending actions past their expiry at [now]
     */
    fun expire(now: LocalDateTime): Int =
        repository.findExpired(now).count { expireOne(it, now) }

    private fun expireOne(action: AgentAction, now: LocalDateTime): Boolean {
        val expired = repository.expire(action.id, now)
        if (expired) {
            val requester = securityService.asAdmin { accountService.getAccount(ID.of(action.accountId)) }
            eventPostService.post(
                AgentActionEvents.decided(
                    action.copy(status = AgentActionStatus.EXPIRED, decided = now),
                    requester.email,
                    project(action),
                    decidedBy = null,
                )
            )
        }
        return expired
    }

    override fun findRequestedAction(id: String): AgentActionRecord? {
        val account = securityService.currentUser?.account ?: return null
        return repository.findRecordById(id)?.takeIf { it.action.accountId == account.id() }
    }

    override fun findPending(id: String): AgentActionResult? =
        findRequestedAction(id)
            ?.action
            ?.takeIf { it.status == AgentActionStatus.PENDING }
            ?.let { pending(it) }

    override fun getPendingActions(): List<AgentActionRecord> {
        val account = currentAccount() ?: return emptyList()
        return repository.findRecords(account.id(), account.isAgent, pendingAt = Time.now())
    }

    override fun getPendingCount(): Int {
        val account = currentAccount() ?: return 0
        return repository.countPending(account.id(), account.isAgent, Time.now())
    }

    override fun getHistory(status: AgentActionStatus?): List<AgentActionRecord> {
        val account = currentAccount() ?: return emptyList()
        return repository.findRecords(
            accountId = account.id(),
            agent = account.isAgent,
            status = status,
            since = Time.now().minusDays(HISTORY_DAYS),
        )
    }

    override fun audit(filter: AgentActionAuditFilter, offset: Int, size: Int): AgentActionPage {
        securityService.checkGlobalFunction(AgentActionsAudit::class.java)
        return repository.audit(filter, offset.coerceAtLeast(0), size.coerceIn(1, MAX_AUDIT_SIZE))
    }

    override fun purge(): Int = purge(Time.now())

    /**
     * Deletes the actions created before [now] minus the retention period
     */
    fun purge(now: LocalDateTime): Int =
        repository.deleteBefore(now.minus(config.agentActions.retention))

    private fun currentAccount(): Account? = securityService.currentUser?.account

    /**
     * The action, if the current user may decide it now - its owner, a person, not read-only - and
     * the current account
     */
    private fun decidable(id: String): Pair<AgentAction, Account> {
        securityService.checkAuthenticated()
        val user = securityService.currentUser ?: throw AgentActionNotFoundException(id)
        val account = user.account ?: throw AgentActionNotFoundException(id)
        if (account.isAgent || user.readOnly != null) {
            throw AgentActionDecisionByAgentException()
        }
        val action = repository.findById(id)
            ?.takeIf { it.ownerId == account.id() }
            ?: throw AgentActionNotFoundException(id)
        if (action.status != AgentActionStatus.PENDING) {
            throw AgentActionAlreadyDecidedException(action.status)
        }
        val now = Time.now()
        if (action.expires != null && action.expires <= now) {
            // Refused even before the job marks it
            expireOne(action, now)
            throw AgentActionExpiredException()
        }
        return action to account
    }

    /**
     * Why a conditional decision did not apply: decided by someone else meanwhile, or expired
     */
    private fun notDecidable(id: String): Exception {
        val status = repository.findById(id)?.status ?: return AgentActionNotFoundException(id)
        return if (status == AgentActionStatus.PENDING) {
            AgentActionExpiredException()
        } else {
            AgentActionAlreadyDecidedException(status)
        }
    }

    /**
     * Runs some code as the requester of an action, with the actor it called with
     */
    private fun asRequester(action: AgentAction, requester: Account, code: () -> Unit) {
        authenticationStorageService.withAccountId(requester.email, action.actor, code)
    }

    /**
     * Runs an approved action as the current user - not narrowed to read-only - records its outcome
     * and posts its event
     */
    private fun execute(action: AgentAction, accountName: String, project: Project?): AIToolOutcome {
        val writeTool = writeToolRegistry.findTool(action.tool)
        val outcome = if (writeTool == null) {
            AIToolOutcome.Failure("No tool named `${action.tool}`.")
        } else {
            toolExecutor.callWrite(writeTool, action.arguments)
        }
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
        eventPostService.post(AgentActionEvents.run(ran, accountName, project))
        return outcome
    }

    private fun project(action: AgentAction): Project? =
        action.projectId?.let { securityService.asAdmin { structureService.findProjectByID(ID.of(it)) } }

    private fun pending(action: AgentAction): AgentActionResult {
        val url = actionUrl(action.id)
        val pending = AgentActionPending(
            status = "pending",
            id = action.id,
            summary = action.summary,
            url = url,
            expiresAt = action.expires!!.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
        )
        return AgentActionResult(
            outcome = AIToolOutcome.Success(pending.asJson()),
            actionId = action.id,
            pending = true,
            instructions = pendingInstructions(url),
            pendingAction = pending,
        )
    }

    /**
     * Page of the agent actions in the UI, on this action
     */
    private fun actionUrl(id: String): String =
        "${ontrackConfigProperties.url.trimEnd('/')}$ACTIONS_PAGE?id=$id"

    private fun truncate(text: String): String = AIToolExecutor.truncate(text, config.toolResultMaxSize)

    private fun refused(message: String) = AgentActionResult(outcome = AIToolOutcome.Failure(message), actionId = null)

    companion object {

        private const val MAX_SUMMARY = 500
        private const val MAX_CLIENT_NAME = 200
        private const val MAX_AGENT_SESSION = 255
        private const val MAX_AGENT_SESSION_LINK = 1000
        private const val HISTORY_DAYS = 7L
        private const val MAX_AUDIT_SIZE = 200

        /**
         * Path of the page of the agent actions in the UI
         */
        const val ACTIONS_PAGE = "/extension/ai/agent-actions"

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
         * What the model is told of a pending action
         */
        fun pendingInstructions(url: String): String =
            "This write was not run: it waits for the approval of the user, in Yontrack. " +
                    "Ask the user to approve it at $url before it expires, then check it with the " +
                    "`get_pending_action` tool, giving its id. You cannot approve it yourself."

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
