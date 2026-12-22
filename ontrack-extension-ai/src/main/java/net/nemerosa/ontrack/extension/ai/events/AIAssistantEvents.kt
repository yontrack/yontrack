package net.nemerosa.ontrack.extension.ai.events

import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionEnd
import net.nemerosa.ontrack.model.events.Event
import net.nemerosa.ontrack.model.events.EventFactory
import net.nemerosa.ontrack.model.events.EventType
import net.nemerosa.ontrack.model.events.SimpleEventType
import net.nemerosa.ontrack.model.events.eventContext
import net.nemerosa.ontrack.model.events.eventValue
import net.nemerosa.ontrack.model.support.StartupService
import org.springframework.stereotype.Component

/**
 * Events of the AI assistant: one per session, at its end. They are about no project entity, and
 * appear in the events audit.
 *
 * **No conversation content**: neither the messages, nor the replies, nor the tool calls and their
 * results, nor what the session is about.
 */
object AIAssistantEvents {

    const val EVENT_SESSION = "SESSION"
    const val EVENT_OWNER = "OWNER"
    const val EVENT_ASSISTANT = "ASSISTANT"
    const val EVENT_MODEL = "MODEL"
    const val EVENT_TURNS = "TURNS"
    const val EVENT_INPUT_TOKENS = "INPUT_TOKENS"
    const val EVENT_OUTPUT_TOKENS = "OUTPUT_TOKENS"
    const val EVENT_END = "END"

    val AI_ASSISTANT_SESSION_END: EventType = SimpleEventType(
        id = "ai_assistant_session_end",
        template = $$"""
            Assistant session of ${$$EVENT_OWNER} with ${$$EVENT_ASSISTANT} (${$$EVENT_MODEL}) ended (${$$EVENT_END}): ${$$EVENT_TURNS} turns, ${$$EVENT_INPUT_TOKENS} input and ${$$EVENT_OUTPUT_TOKENS} output tokens.
        """.trimIndent(),
        description = "When an AI assistant session ends: deleted by its owner (DELETED), deleted by the " +
                "feature it belongs to (CLOSED), or deleted by the retention, having been idle for too long " +
                "(EXPIRED). The user of the event is who deleted it - the owner is a value. No content of the " +
                "conversation is recorded.",
        context = eventContext(
            eventValue(EVENT_SESSION, "ID of the session"),
            eventValue(EVENT_OWNER, "Name of the account owning the session - its email, as for the user of an event"),
            eventValue(EVENT_ASSISTANT, "ID of the assistant"),
            eventValue(EVENT_MODEL, "Model of the session"),
            eventValue(EVENT_TURNS, "Number of turns of the session"),
            eventValue(EVENT_INPUT_TOKENS, "Total of the input tokens of the calls to the model"),
            eventValue(EVENT_OUTPUT_TOKENS, "Total of the output tokens of the calls to the model"),
            eventValue(EVENT_END, "How the session ended: DELETED, CLOSED or EXPIRED"),
        ),
    )

    /**
     * Event for the end of a session.
     */
    fun sessionEnd(end: AIAssistantSessionEnd): Event =
        Event.of(AI_ASSISTANT_SESSION_END)
            .with(EVENT_SESSION, end.session.id)
            .with(EVENT_OWNER, end.ownerName)
            .with(EVENT_ASSISTANT, end.session.assistant)
            .with(EVENT_MODEL, end.session.model)
            .with(EVENT_TURNS, end.session.lastTurn.toString())
            .with(EVENT_INPUT_TOKENS, end.session.inputTokens.toString())
            .with(EVENT_OUTPUT_TOKENS, end.session.outputTokens.toString())
            .with(EVENT_END, end.reason.name)
            .build()
}

/**
 * Registration of the [assistant events][AIAssistantEvents].
 */
@Component
class AIAssistantEventsRegistration(
    private val eventFactory: EventFactory,
) : StartupService {

    override val name: String get() = "Registration of the AI assistant events"

    override fun startupOrder(): Int = StartupService.JOB_REGISTRATION

    override fun start() {
        eventFactory.register(AIAssistantEvents.AI_ASSISTANT_SESSION_END)
    }
}
