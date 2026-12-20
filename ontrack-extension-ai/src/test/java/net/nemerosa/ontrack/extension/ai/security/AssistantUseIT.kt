package net.nemerosa.ontrack.extension.ai.security

import net.nemerosa.ontrack.extension.ai.AIService
import net.nemerosa.ontrack.extension.ai.license.AILicensedFeatureProvider.Companion.FEATURE_AI
import net.nemerosa.ontrack.extension.ai.provider.AIConversation
import net.nemerosa.ontrack.extension.ai.provider.AIUserMessage
import net.nemerosa.ontrack.extension.license.DevLicenseService
import net.nemerosa.ontrack.extension.license.control.LicenseFeatureException
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.it.AgentTestSupport
import net.nemerosa.ontrack.model.security.AgentPolicyException
import net.nemerosa.ontrack.model.security.PermissionInput
import net.nemerosa.ontrack.model.security.PermissionTargetType
import net.nemerosa.ontrack.model.security.ReadOnlyTokenException
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.model.structure.TokenOptions
import net.nemerosa.ontrack.model.structure.TokensService
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.access.AccessDeniedException
import org.springframework.test.context.TestPropertySource
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Who may use the assistant: the holders of [AssistantUse] - the administrators, and the accounts
 * and groups given the [AIRoleContributor.AI_ASSISTANT_USER] role. Never an agent nor a read-only
 * token.
 */
@TestPropertySource(
    properties = [
        "ontrack.config.extension.ai.enabled=true",
        "ontrack.config.extension.ai.provider=mock",
        "ontrack.config.extension.ai.models=mock-small",
        "ontrack.config.extension.ai.mock.script=" +
                """[{"text": "Hello.", "usage": {"inputTokens": 3, "outputTokens": 2}}]""",
    ]
)
class AssistantUseIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var aiService: AIService

    @Autowired
    private lateinit var devLicenseService: DevLicenseService

    @Autowired
    private lateinit var tokensService: TokensService

    @Autowired
    private lateinit var agentTestSupport: AgentTestSupport

    private val conversation = AIConversation(
        systemPrompt = "You help.",
        messages = listOf(AIUserMessage("Hi")),
    )

    /**
     * The current user calls the model, sees the assistant available and is authorized to use it.
     */
    private fun assertAllowed() {
        assertEquals("Hello.", aiService.call(conversation).text)
        assertTrue(aiService.getAvailability().available, "Available")
        assertEquals(true to true, graphQLAvailableAndAuthorized())
    }

    /**
     * The current user is refused the model, the assistant is unavailable to it, and it is not
     * authorized to use it.
     */
    private fun assertNotAvailable() {
        assertFalse(aiService.getAvailability().available, "Not available")
        assertEquals(emptyList(), aiService.getAvailability().models)
        assertEquals(false to false, graphQLAvailableAndAuthorized())
    }

    private fun graphQLAvailableAndAuthorized(): Pair<Boolean, Boolean> {
        var result: Pair<Boolean, Boolean>? = null
        run("{ aiAssistant { available } authorizations { name action authorized } }") { data ->
            val available = data.path("aiAssistant").path("available").asBoolean()
            val authorized = data.path("authorizations").values().single {
                it.path("name").asString() == AIAuthorizationContributor.ASSISTANT &&
                        it.path("action").asString() == AIAuthorizationContributor.USE
            }.path("authorized").asBoolean()
            result = available to authorized
        }
        return result!!
    }

    @Test
    fun `The role holds the function only`() {
        val role = rolesService.getGlobalRole(AIRoleContributor.AI_ASSISTANT_USER).orElseThrow()
        assertEquals("AI assistant user", role.name)
        assertEquals(setOf(AssistantUse::class.java), role.globalFunctions)
        assertTrue(role.projectFunctions.isEmpty(), "No project function")
    }

    @Test
    fun `The administrators hold the function, no other built-in role does`() {
        assertTrue(
            AssistantUse::class.java in rolesService.getGlobalRole(Roles.GLOBAL_ADMINISTRATOR).orElseThrow().globalFunctions
        )
        listOf(
            Roles.GLOBAL_CREATOR,
            Roles.GLOBAL_AUTOMATION,
            Roles.GLOBAL_CONTROLLER,
            Roles.GLOBAL_PARTICIPANT,
            Roles.GLOBAL_READ_ONLY,
            Roles.GLOBAL_VALIDATION_MANAGER,
        ).forEach {
            assertFalse(AssistantUse::class.java in rolesService.getGlobalRole(it).orElseThrow().globalFunctions, it)
        }
    }

    @Test
    fun `Allowed to an administrator`() {
        asAccountWithGlobalRole(Roles.GLOBAL_ADMINISTRATOR) {
            assertAllowed()
        }
    }

    @Test
    fun `Allowed to an account given the role`() {
        asAccountWithGlobalRole(AIRoleContributor.AI_ASSISTANT_USER) {
            assertAllowed()
        }
    }

    @Test
    fun `Allowed to a participant whose group is given the role - roles add up`() {
        val account = asAdmin {
            val group = doCreateAccountGroupWithGlobalRole(AIRoleContributor.AI_ASSISTANT_USER)
            doCreateAccount(group).apply {
                accountService.saveGlobalPermission(
                    PermissionTargetType.ACCOUNT,
                    id(),
                    PermissionInput(Roles.GLOBAL_PARTICIPANT),
                )
            }
        }
        asFixedAccount(account).call {
            assertAllowed()
        }
    }

    @Test
    fun `Refused to a participant`() {
        asAccountWithGlobalRole(Roles.GLOBAL_PARTICIPANT) {
            val ex = assertThrows<AccessDeniedException> { aiService.call(conversation) }
            assertEquals("Global function 'AssistantUse' is not granted.", ex.message)
            assertNotAvailable()
        }
    }

    @Test
    fun `Refused to a user without any role`() {
        asUser {
            assertThrows<AccessDeniedException> { aiService.call(conversation) }
            assertNotAvailable()
        }
    }

    @Test
    fun `Refused to the agent of an administrator`() {
        val owner = asAdmin { doCreateAccountWithGlobalRole(Roles.GLOBAL_ADMINISTRATOR) }
        val agent = agentTestSupport.registerAgent(owner)
        agentTestSupport.withToken(agent.token) {
            val ex = assertThrows<AgentPolicyException> { aiService.call(conversation) }
            assertEquals("agent ${agent.account.email} may not AssistantUse (agent policy)", ex.message)
            assertNotAvailable()
        }
    }

    @Test
    fun `Refused to the read-only token of an administrator`() {
        val owner = asAdmin { doCreateAccountWithGlobalRole(Roles.GLOBAL_ADMINISTRATOR) }
        val token = asAdmin {
            tokensService.generateToken(owner.id(), TokenOptions(name = "ro", readOnly = true)).value
        }
        agentTestSupport.withToken(token) {
            val ex = assertThrows<ReadOnlyTokenException> { aiService.call(conversation) }
            assertEquals("read-only token 'ro' may not use AssistantUse", ex.message)
            assertNotAvailable()
        }
    }

    @Test
    fun `The licence is checked before the authorization`() {
        devLicenseService.setFeatureEnabled(FEATURE_AI, false)
        try {
            asAccountWithGlobalRole(Roles.GLOBAL_PARTICIPANT) {
                assertThrows<LicenseFeatureException> { aiService.call(conversation) }
            }
            asAccountWithGlobalRole(Roles.GLOBAL_ADMINISTRATOR) {
                assertThrows<LicenseFeatureException> { aiService.call(conversation) }
                assertNotAvailable()
            }
        } finally {
            devLicenseService.setFeatureEnabled(FEATURE_AI, true)
        }
    }
}
