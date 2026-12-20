package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.model.exceptions.InputException
import org.springframework.stereotype.Component

/**
 * Assistant definition: what an extension contributes to declare one AI assistant (ADR 0025).
 *
 * Only what a session needs for now: its ID and its system prompt. The tools it may call and the
 * schema of its output come with the engine loop (#2250).
 *
 * A definition is a Spring bean, the same on every replica: nothing about it is stored.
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
     * System prompt sent with every call to the model.
     */
    val systemPrompt: String
}

/**
 * The assistant definitions contributed by the extensions.
 */
@Component
class AIAssistantDefinitionRegistry(
    definitions: List<AIAssistantDefinition>,
) {

    private val index: Map<String, AIAssistantDefinition> = definitions.associateBy { it.id }.also {
        check(it.size == definitions.size) {
            "Several assistant definitions have the same ID: ${definitions.groupBy { d -> d.id }.filterValues { l -> l.size > 1 }.keys}"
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
