package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.model.security.ReadOnlyStatus
import net.nemerosa.ontrack.model.security.SecurityService
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * Assistant definition of the tests, with no tool.
 *
 * Its system prompt is read by the turns, as the user running them: who that user is, and whether
 * it is read-only, is recorded for the tests to check.
 */
@Component
class TestAIAssistantDefinition(
    private val securityService: SecurityService,
) : AIAssistantDefinition {

    /**
     * Read-only status of the user running the last turn of each account, by account ID.
     */
    val turns = ConcurrentHashMap<Int, ReadOnlyStatus>()

    override val id: String = ID

    override val name: String = "Test assistant"

    override val scope: String = "testing the assistant engine"

    override val systemPrompt: String
        get() {
            val user = securityService.currentUser
            val accountId = user?.account?.id()
            val readOnly = user?.readOnly
            if (accountId != null && readOnly != null) {
                turns[accountId] = readOnly
            }
            return "You are a test assistant."
        }

    companion object {
        const val ID = "test"
    }
}
