package net.nemerosa.ontrack.extension.ai

import net.nemerosa.ontrack.common.api.APIDescription
import net.nemerosa.ontrack.common.api.APIName

/**
 * Whether the AI assistant is available to the current user, and with which models.
 *
 * Never the endpoint nor the credentials of the provider.
 */
@APIName("AIAssistantAvailability")
@APIDescription("Whether the AI assistant is available to the current user, and with which models")
data class AIAssistantAvailability(
    @APIDescription("Whether the assistant is available to the current user: enabled by the deployer, allowed by the licence, and the user holds the AssistantUse function")
    val available: Boolean,
    @APIDescription("Models the user may choose from - empty when the assistant is not available. A user chooses only when there are several.")
    val models: List<String>,
    @APIDescription("Model used when the user does not choose one - null when the assistant is not available")
    val defaultModel: String?,
    @APIDescription("Maximum length, in characters, of a message of the user - null when the assistant is not available. A longer message is refused.")
    val maxMessageLength: Int?,
    @APIDescription("Maximum number of turns of a session - null when the assistant is not available. A client warns before it is reached.")
    val maxTurnsPerSession: Int?,
) {
    companion object {
        /** The assistant is not available */
        val UNAVAILABLE = AIAssistantAvailability(available = false, models = emptyList(), defaultModel = null, maxMessageLength = null, maxTurnsPerSession = null)
    }
}
