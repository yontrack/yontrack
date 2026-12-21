package net.nemerosa.ontrack.extension.ai

import net.nemerosa.ontrack.extension.ai.license.AILicense
import net.nemerosa.ontrack.extension.ai.provider.AIConversation
import net.nemerosa.ontrack.extension.ai.provider.AIProvider
import net.nemerosa.ontrack.extension.ai.provider.AIReply
import net.nemerosa.ontrack.extension.ai.security.AssistantUse
import net.nemerosa.ontrack.model.security.SecurityService
import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Service

/**
 * The provider exists only when the assistant is enabled: this service exists in every case, so
 * that the UI can always ask whether the assistant is available.
 *
 * Every entry point checks, in this order: enabled, licensed, authorized ([AssistantUse]).
 */
@Service
class AIServiceImpl(
    private val config: AIConfigProperties,
    private val aiLicense: AILicense,
    private val aiProvider: ObjectProvider<AIProvider>,
    private val securityService: SecurityService,
) : AIService {

    override fun getAvailability(): AIAssistantAvailability =
        if (provider() != null && aiLicense.aiEnabled && securityService.isGlobalFunctionGranted(AssistantUse::class.java)) {
            AIAssistantAvailability(
                available = true,
                models = AIConfigValidation.allowedModels(config),
                defaultModel = AIConfigValidation.defaultModel(config),
                maxMessageLength = config.maxMessageLength,
                maxTurnsPerSession = config.maxTurnsPerSession,
            )
        } else {
            AIAssistantAvailability.UNAVAILABLE
        }

    override fun call(conversation: AIConversation, model: String?): AIReply {
        val provider = checkedProvider()
        val actualModel = resolveModel(model)
        return provider.call(actualModel, conversation)
    }

    override fun checkUse() {
        checkedProvider()
    }

    override fun resolveModel(model: String?): String {
        val actualModel = model?.trim()?.takeIf { it.isNotBlank() }
            ?: AIConfigValidation.defaultModel(config)
        if (actualModel !in AIConfigValidation.allowedModels(config)) {
            throw AIModelNotAllowedException(actualModel)
        }
        return actualModel
    }

    override fun <T> runTurn(code: (client: AIModelClient) -> T): T {
        val provider = checkedProvider()
        val client = AIModelClient { conversation, model ->
            provider.call(resolveModel(model), conversation)
        }
        return securityService.asReadOnly {
            code(client)
        }
    }

    /**
     * Enabled, licensed, authorized - in this order.
     */
    private fun checkedProvider(): AIProvider {
        val provider = provider() ?: throw AIDisabledException()
        aiLicense.checkAI()
        securityService.checkGlobalFunction(AssistantUse::class.java)
        return provider
    }

    private fun provider(): AIProvider? = aiProvider.ifAvailable
}
