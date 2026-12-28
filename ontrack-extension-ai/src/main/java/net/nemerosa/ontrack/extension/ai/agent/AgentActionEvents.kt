package net.nemerosa.ontrack.extension.ai.agent

import net.nemerosa.ontrack.model.events.Event
import net.nemerosa.ontrack.model.events.EventFactory
import net.nemerosa.ontrack.model.events.EventType
import net.nemerosa.ontrack.model.events.SimpleEventType
import net.nemerosa.ontrack.model.events.eventContext
import net.nemerosa.ontrack.model.events.eventProject
import net.nemerosa.ontrack.model.events.eventValue
import net.nemerosa.ontrack.model.structure.Project
import net.nemerosa.ontrack.model.support.StartupService
import org.springframework.stereotype.Component

/**
 * Events of the [agent actions][AgentAction] (ADR 0026): one per transition, on the project of the
 * action when there is one. No subscription is configured by default.
 *
 * The arguments of the action are not in the events: its summary says what it does.
 */
object AgentActionEvents {

    const val EVENT_ACTION = "ACTION"
    const val EVENT_ACCOUNT = "ACCOUNT"
    const val EVENT_CHANNEL = "CHANNEL"
    const val EVENT_TOOL = "TOOL"
    const val EVENT_SUMMARY = "SUMMARY"
    const val EVENT_ERROR = "ERROR"
    const val EVENT_DECIDED_BY = "DECIDED_BY"

    private val COMMON_CONTEXT = arrayOf(
        eventProject("Project of the action, when the arguments resolve to one - otherwise, no project"),
        eventValue(EVENT_ACTION, "ID of the agent action"),
        eventValue(EVENT_ACCOUNT, "Account which asked for the action - the agent, or the person - by its email"),
        eventValue(EVENT_CHANNEL, "Channel of the action: MCP or CHAT"),
        eventValue(EVENT_TOOL, "Name of the write tool"),
        eventValue(EVENT_SUMMARY, "What the action does, for a human"),
    )

    val AGENT_ACTION_EXECUTED: EventType = SimpleEventType(
        id = "agent_action_executed",
        template = $$"""
            Agent action of ${$$EVENT_ACCOUNT} through ${$$EVENT_CHANNEL} executed: ${$$EVENT_SUMMARY}.
        """.trimIndent(),
        description = "When a write an agent asked for through a channel - the MCP server or the AI chat - has run and succeeded.",
        context = eventContext(*COMMON_CONTEXT),
    )

    val AGENT_ACTION_FAILED: EventType = SimpleEventType(
        id = "agent_action_failed",
        template = $$"""
            Agent action of ${$$EVENT_ACCOUNT} through ${$$EVENT_CHANNEL} failed: ${$$EVENT_SUMMARY}. ${$$EVENT_ERROR}
        """.trimIndent(),
        description = "When a write an agent asked for through a channel - the MCP server or the AI chat - has run and failed: " +
                "refused by the permissions or the agent policy, invalid, or not answering in time.",
        context = eventContext(
            *COMMON_CONTEXT,
            eventValue(EVENT_ERROR, "Why the action failed"),
        ),
    )

    val AGENT_ACTION_APPROVED: EventType = SimpleEventType(
        id = "agent_action_approved",
        template = $$"""
            Agent action of ${$$EVENT_ACCOUNT} through ${$$EVENT_CHANNEL} approved by ${$$EVENT_DECIDED_BY}: ${$$EVENT_SUMMARY}.
        """.trimIndent(),
        description = "When the owner of a write an agent asked for through a channel, in the confirm mode, " +
                "approves it: Yontrack runs it next.",
        context = eventContext(
            *COMMON_CONTEXT,
            eventValue(EVENT_DECIDED_BY, "Account which approved the action, by its email"),
        ),
    )

    val AGENT_ACTION_REJECTED: EventType = SimpleEventType(
        id = "agent_action_rejected",
        template = $$"""
            Agent action of ${$$EVENT_ACCOUNT} through ${$$EVENT_CHANNEL} rejected by ${$$EVENT_DECIDED_BY}: ${$$EVENT_SUMMARY}.
        """.trimIndent(),
        description = "When the owner of a write an agent asked for through a channel, in the confirm mode, " +
                "rejects it: it never runs.",
        context = eventContext(
            *COMMON_CONTEXT,
            eventValue(EVENT_DECIDED_BY, "Account which rejected the action, by its email"),
        ),
    )

    val AGENT_ACTION_EXPIRED: EventType = SimpleEventType(
        id = "agent_action_expired",
        template = $$"""
            Agent action of ${$$EVENT_ACCOUNT} through ${$$EVENT_CHANNEL} expired: ${$$EVENT_SUMMARY}.
        """.trimIndent(),
        description = "When a write an agent asked for through a channel, in the confirm mode, was not " +
                "decided in time: it never runs.",
        context = eventContext(*COMMON_CONTEXT),
    )

    /**
     * Event of a decision on a pending action, or of its expiry
     *
     * @param action The action, as decided
     * @param accountName Email of the account which asked for it
     * @param project Project of the action, if any
     * @param decidedBy Email of the account which decided, null for an expiry
     */
    fun decided(action: AgentAction, accountName: String, project: Project?, decidedBy: String?): Event {
        val type = when (action.status) {
            AgentActionStatus.APPROVED -> AGENT_ACTION_APPROVED
            AgentActionStatus.REJECTED -> AGENT_ACTION_REJECTED
            AgentActionStatus.EXPIRED -> AGENT_ACTION_EXPIRED
            else -> error("No decision event for the status ${action.status}")
        }
        val builder = common(Event.of(type), action, accountName, project)
        if (decidedBy != null && type != AGENT_ACTION_EXPIRED) {
            builder.with(EVENT_DECIDED_BY, decidedBy)
        }
        return builder.build()
    }

    private fun common(builder: Event.EventBuilder, action: AgentAction, accountName: String, project: Project?): Event.EventBuilder {
        if (project != null) {
            builder.withProject(project)
        }
        return builder
            .with(EVENT_ACTION, action.id)
            .with(EVENT_ACCOUNT, accountName)
            .with(EVENT_CHANNEL, action.channel.name)
            .with(EVENT_TOOL, action.tool)
            .with(EVENT_SUMMARY, action.summary)
    }

    /**
     * Event for an action which ran
     *
     * @param action The action, as it ran
     * @param accountName Email of the account which asked for it
     * @param project Project of the action, if any
     */
    fun run(action: AgentAction, accountName: String, project: Project?): Event {
        val builder = Event.of(
            if (action.status == AgentActionStatus.EXECUTED) AGENT_ACTION_EXECUTED else AGENT_ACTION_FAILED
        )
        if (project != null) {
            builder.withProject(project)
        }
        builder
            .with(EVENT_ACTION, action.id)
            .with(EVENT_ACCOUNT, accountName)
            .with(EVENT_CHANNEL, action.channel.name)
            .with(EVENT_TOOL, action.tool)
            .with(EVENT_SUMMARY, action.summary)
        if (action.status == AgentActionStatus.FAILED) {
            builder.with(EVENT_ERROR, action.error)
        }
        return builder.build()
    }
}

/**
 * Registration of the [agent action events][AgentActionEvents].
 */
@Component
class AgentActionEventsRegistration(
    private val eventFactory: EventFactory,
) : StartupService {

    override val name: String get() = "Registration of the agent action events"

    override fun startupOrder(): Int = StartupService.JOB_REGISTRATION

    override fun start() {
        eventFactory.register(AgentActionEvents.AGENT_ACTION_EXECUTED)
        eventFactory.register(AgentActionEvents.AGENT_ACTION_FAILED)
        eventFactory.register(AgentActionEvents.AGENT_ACTION_APPROVED)
        eventFactory.register(AgentActionEvents.AGENT_ACTION_REJECTED)
        eventFactory.register(AgentActionEvents.AGENT_ACTION_EXPIRED)
    }
}
