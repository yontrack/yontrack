package net.nemerosa.ontrack.kdsl.acceptance.tests.ai

import net.nemerosa.ontrack.kdsl.acceptance.tests.ACCProperties
import net.nemerosa.ontrack.kdsl.acceptance.tests.AbstractACCDSLTestSupport
import net.nemerosa.ontrack.kdsl.acceptance.tests.support.email
import net.nemerosa.ontrack.kdsl.acceptance.tests.support.uid
import net.nemerosa.ontrack.kdsl.spec.Event
import net.nemerosa.ontrack.kdsl.spec.Ontrack
import net.nemerosa.ontrack.kdsl.spec.admin.Account
import net.nemerosa.ontrack.kdsl.spec.admin.admin
import net.nemerosa.ontrack.kdsl.spec.dashboards.WidgetDefinition
import net.nemerosa.ontrack.kdsl.spec.dashboards.WidgetDefinitionContent
import net.nemerosa.ontrack.kdsl.spec.dashboards.createWidgetDefinitionDraft
import net.nemerosa.ontrack.kdsl.spec.dashboards.deleteWidgetDefinition
import net.nemerosa.ontrack.kdsl.spec.events
import net.nemerosa.ontrack.kdsl.spec.extension.ai.AIAssistantSession
import net.nemerosa.ontrack.kdsl.spec.extension.ai.AIAssistantSessionContext
import net.nemerosa.ontrack.kdsl.spec.extension.ai.AIAssistantSessionStep
import net.nemerosa.ontrack.kdsl.spec.extension.ai.aiAssistant
import net.nemerosa.ontrack.kdsl.spec.withToken
import org.junit.jupiter.api.AfterEach
import kotlin.test.assertNotNull
import kotlin.test.fail

/**
 * The AI assistant of the test stack (#2255): the `mock` provider, whose scripts are in
 * `compose/ai/mock-scripts.json`. A conversation replays the script its first message names with
 * `[mock:<name>]`, `{{input}}` in the script being the rest of that message.
 *
 * Every test works as accounts of its own, so that their sessions and their daily budgets are
 * theirs. The acceptance tests do not depend on `ontrack-model` nor on the extension: the IDs of
 * the role, of the assistant, of the licensed feature and of the event are spelled out here.
 */
abstract class AbstractACCDSLAIAssistantTestSupport : AbstractACCDSLTestSupport() {

    /**
     * What the tests leave behind, removed last in first out.
     */
    protected val cleanups = ArrayDeque<() -> Unit>()

    @AfterEach
    fun cleanup() {
        while (cleanups.isNotEmpty()) {
            runCatching(cleanups.removeLast())
        }
    }

    /**
     * A new account, and a client connected as it.
     *
     * @param globalRoles Global roles of the account - the assistant role by default
     */
    protected fun user(vararg globalRoles: String = arrayOf(AI_ASSISTANT_USER)): Pair<Account, Ontrack> {
        val account = ontrack.admin.createUser(email = email())
        globalRoles.forEach { ontrack.admin.grantGlobalRoleToAccount(account, it) }
        return account to ontrack.withToken(ACCProperties.getOrCreateToken(username = account.email))
    }

    /**
     * A client connected as a new account holding the assistant role.
     */
    protected fun assistantUser(): Ontrack = user().second

    /**
     * A new, empty draft of a widget definition of this account - what the designer page creates.
     */
    protected fun Ontrack.draft(): WidgetDefinition =
        createWidgetDefinitionDraft(WidgetDefinitionContent(name = uid("wd_"))).also { draft ->
            cleanups += { deleteWidgetDefinition(draft.id) }
        }

    /**
     * Starts the widget designer on a draft of this account.
     */
    protected fun Ontrack.designerSession(draft: WidgetDefinition = draft(), model: String? = null): AIAssistantSession =
        aiAssistant.startSession(
            assistant = WIDGET_DESIGNER,
            model = model,
            context = AIAssistantSessionContext(type = DRAFT_CONTEXT, id = draft.id),
        )

    /**
     * The model reply calling a tool.
     */
    protected fun AIAssistantSession.call(id: String) =
        steps.flatMap { it.toolCalls }.find { it.id == id }
            ?: fail("No tool call $id in the session: ${summary()}")

    /**
     * The result of a tool call.
     */
    protected fun AIAssistantSession.result(id: String): String =
        steps.flatMap { it.toolResults }.find { it.toolCallId == id }?.content
            ?: fail("No result of the tool call $id in the session: ${summary()}")

    protected fun AIAssistantSession.summary(): String =
        steps.joinToString("\n") { it.summary() }

    private fun AIAssistantSessionStep.summary() =
        "$turn/$number $kind ${text ?: ""} ${toolCalls.joinToString { it.id }} ${toolResults.joinToString { it.toolCallId }}"

    /**
     * The audit event of the end of a session.
     */
    protected fun sessionEndEvent(sessionId: String): Event =
        assertNotNull(
            ontrack.events(eventTypes = listOf(SESSION_END_EVENT), size = 100).items
                .find { it.values["SESSION"] == sessionId },
            "The end of the session $sessionId is recorded"
        )

    companion object {
        /** `AIRoleContributor.AI_ASSISTANT_USER` */
        const val AI_ASSISTANT_USER = "AI_ASSISTANT_USER"

        /** `Roles.GLOBAL_CREATOR`: creates projects */
        const val GLOBAL_CREATOR = "CREATOR"

        /** `WidgetDesignerAIAssistantDefinition.ID` */
        const val WIDGET_DESIGNER = "widget-designer"

        /** `WidgetDesignerAIAssistantDefinition.CONTEXT_TYPE` */
        const val DRAFT_CONTEXT = "widget-definition-draft"

        /** `AILicensedFeatureProvider.FEATURE_AI` */
        const val FEATURE_AI = "extension.ai"

        /** `AIAssistantEvents.AI_ASSISTANT_SESSION_END` */
        const val SESSION_END_EVENT = "ai_assistant_session_end"
    }
}
