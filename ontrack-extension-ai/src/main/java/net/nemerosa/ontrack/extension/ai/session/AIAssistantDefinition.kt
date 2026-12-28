package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.extension.ai.agent.AgentChannel
import net.nemerosa.ontrack.extension.ai.tool.AIToolRegistry
import net.nemerosa.ontrack.extension.ai.tool.AIWriteToolRegistry
import net.nemerosa.ontrack.model.exceptions.InputException
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode

/**
 * Assistant definition: what an extension contributes to declare one AI assistant (ADR 0025).
 *
 * The engine has no built-in assistant: a definition gives the system prompt, the
 * [tools][net.nemerosa.ontrack.extension.ai.tool.AITool] the model may call, the schema of the final
 * answer if any, and what to tell the model about the context of the session.
 *
 * A definition is a Spring bean, the same on every replica: nothing about it is stored. Its members
 * are read on every call to the model, as the owner of the session narrowed to read-only.
 *
 * See `doc/dev-guide/backend/ai-engine.md`.
 */
interface AIAssistantDefinition {

    /**
     * Unique ID of the assistant, stored with its sessions. At most 100 characters.
     */
    val id: String

    /**
     * Display name of the assistant.
     */
    val name: String

    /**
     * Scope of the assistant: a short statement of its task, such as "designing a dashboard
     * widget". The engine puts a fixed preamble before the [system prompt][systemPrompt], which
     * quotes it and tells the model to decline anything else ([AIAssistantGuardrails]). Required:
     * at most 300 characters, never blank - checked at startup.
     */
    val scope: String

    /**
     * System prompt sent with every call to the model, after the preamble of the engine.
     */
    val systemPrompt: String

    /**
     * Names of the [tools][net.nemerosa.ontrack.extension.ai.tool.AITool] the model may call, in the
     * order they are declared to it. Each one must be a registered tool: checked at startup. A call
     * to any other tool is answered with an error.
     */
    val tools: List<String> get() = emptyList()

    /**
     * Channel the [write tools][writeTools] of the assistant go through (ADR 0026, #2311): its write
     * mode - the lowest of the ceiling and of the mode of the user - decides whether they are offered,
     * and whether a write waits for the approval of the user. Null for an assistant which never
     * writes.
     */
    val writeChannel: AgentChannel? get() = null

    /**
     * Names of the [write tools][net.nemerosa.ontrack.extension.ai.tool.AIWriteTool] the model may
     * call - declared to it after the [tools], only in a turn whose effective write mode on the
     * [writeChannel] allows writes (`confirm` or `auto`) at its start. Each one must be a registered
     * write tool, and needs a [writeChannel]: checked at startup.
     *
     * A call never runs the tool directly: it goes through the
     * [agent-action service][net.nemerosa.ontrack.extension.ai.agent.AgentActionService], as the owner
     * of the session not narrowed to read-only, which resolves the mode again and records the action.
     * In `confirm`, the turn ends on a [PENDING_ACTION][AIAssistantSessionStepKind.PENDING_ACTION] step,
     * and the decision of the user starts a follow-up turn.
     */
    val writeTools: List<String> get() = emptyList()

    /**
     * Path of the page showing a session in the UI, if any, such as `/ai/chat/<id>`: the
     * [agent actions][net.nemerosa.ontrack.extension.ai.agent.AgentAction] of its writes link to it.
     *
     * @param sessionId ID of the session
     */
    fun sessionPath(sessionId: String): String? = null

    /**
     * JSON schema the final answer of the model must follow, if any.
     */
    val outputSchema: JsonNode? get() = null

    /**
     * Hook receiving the context the session was started with, to tell the model what the session
     * is about - for example the current content of a draft. Called on every call to the model, so
     * that what it returns is up to date.
     *
     * @param context Context of the session
     * @return Text added to the [system prompt][systemPrompt], or null for none
     */
    fun contextPrompt(context: AIAssistantSessionContext): String? = null

    /**
     * Whether a user has at most one session of this assistant about a given context. When true,
     * starting a session about a context the user already has a session about resumes that session
     * instead: it is returned as it is, with its model.
     */
    val oneSessionPerContext: Boolean get() = false

    /**
     * Hook checking the context a session is started with, as the user starting it, before anything
     * is stored - for example, that it is about something the user may see. Not called when an
     * existing session is resumed ([oneSessionPerContext]).
     *
     * @param context Context the session is started with, if any
     * @throws net.nemerosa.ontrack.model.exceptions.InputException When the session cannot be about it
     */
    fun checkContext(context: AIAssistantSessionContext?) {}

    /**
     * Hook checking the context a message is sent with, as the user sending it, before anything is
     * stored - for example, the page the user is on (#2309). The context of a message replaces the
     * context of the session for the turn of the message only: [contextPrompt] is called with it.
     *
     * By default, a message takes no context.
     *
     * @param context Context the message is sent with
     * @throws net.nemerosa.ontrack.model.exceptions.InputException When the message cannot be about it
     */
    fun checkMessageContext(context: AIAssistantSessionContext) {
        throw AIAssistantMessageContextException(id)
    }
}

/**
 * The assistant definitions contributed by the extensions.
 */
@Component
class AIAssistantDefinitionRegistry(
    definitions: List<AIAssistantDefinition>,
    toolRegistry: AIToolRegistry,
    writeToolRegistry: AIWriteToolRegistry,
) {

    private val index: Map<String, AIAssistantDefinition> = definitions.associateBy { it.id }.also {
        check(it.size == definitions.size) {
            "Several assistant definitions have the same ID: ${definitions.groupBy { d -> d.id }.filterValues { l -> l.size > 1 }.keys}"
        }
        definitions.forEach { definition ->
            AIAssistantGuardrails.checkScope(definition)
            val unknown = definition.tools.filter { toolRegistry.findTool(it) == null }
            check(unknown.isEmpty()) {
                "The assistant definition `${definition.id}` uses unknown tools: $unknown"
            }
            val unknownWrites = definition.writeTools.filter { writeToolRegistry.findTool(it) == null }
            check(unknownWrites.isEmpty()) {
                "The assistant definition `${definition.id}` uses unknown write tools: $unknownWrites"
            }
            check(definition.writeTools.isEmpty() || definition.writeChannel != null) {
                "The assistant definition `${definition.id}` has write tools but no write channel."
            }
        }
    }

    /**
     * Gets a definition by its ID.
     *
     * @throws AIAssistantNotFoundException When there is no such definition
     */
    fun getDefinition(id: String): AIAssistantDefinition =
        index[id] ?: throw AIAssistantNotFoundException(id)
}

/**
 * No assistant definition has this ID.
 */
class AIAssistantNotFoundException(id: String) : InputException(
    "No AI assistant has the ID `$id`."
)

/**
 * The assistant takes no context with a message.
 */
class AIAssistantMessageContextException(id: String) : InputException(
    "A message to the AI assistant `$id` takes no context."
)
