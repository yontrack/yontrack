package net.nemerosa.ontrack.extension.ai.agent

import net.nemerosa.ontrack.extension.casc.AbstractCascTestSupport
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * The ceiling of the write modes through CasC (#2304).
 */
class AgentWriteModeSettingsCascIT : AbstractCascTestSupport() {

    @Test
    fun `The ceiling of the MCP channel through CasC`() {
        withCleanSettings<AgentWriteModeSettings> {
            assertEquals(
                AgentWriteMode.READ_ONLY,
                settingsService.getCachedSettings(AgentWriteModeSettings::class.java).mcp,
                "Read-only by default",
            )
            casc(
                """
                    ontrack:
                        config:
                            settings:
                                agent-write-modes:
                                    mcp: AUTO
                """.trimIndent()
            )
            assertEquals(AgentWriteMode.AUTO, settingsService.getCachedSettings(AgentWriteModeSettings::class.java).mcp)
        }
    }
}
