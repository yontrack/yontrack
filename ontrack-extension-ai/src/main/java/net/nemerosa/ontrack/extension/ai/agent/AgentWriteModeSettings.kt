package net.nemerosa.ontrack.extension.ai.agent

import net.nemerosa.ontrack.common.api.APIDescription
import net.nemerosa.ontrack.extension.casc.context.settings.AbstractSubSettingsContext
import net.nemerosa.ontrack.model.annotations.APILabel
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.settings.AbstractSettingsManager
import net.nemerosa.ontrack.model.settings.CachedSettingsService
import net.nemerosa.ontrack.model.settings.SettingsManagerService
import net.nemerosa.ontrack.model.settings.SettingsProvider
import net.nemerosa.ontrack.model.support.SettingsRepository
import net.nemerosa.ontrack.model.support.getEnum
import net.nemerosa.ontrack.model.support.setEnum
import net.nemerosa.ontrack.model.support.values
import org.springframework.stereotype.Component

/**
 * Ceiling of the [write modes][AgentWriteMode], one per [channel][AgentChannel] (ADR 0026): no
 * account goes above it, whatever it chose. Lowering it takes effect at once for every account,
 * without rewriting their choices.
 *
 * @property mcp Ceiling of the MCP server
 * @property chat Ceiling of the AI chat of the UI (#2311)
 */
@APIDescription("Ceiling of the write modes of the agents, per channel: no account goes above it, whatever it chose.")
data class AgentWriteModeSettings(
    @APILabel("MCP server")
    @APIDescription("Highest write mode an account may use through the MCP server: READ_ONLY (the default), CONFIRM or AUTO.")
    val mcp: AgentWriteMode = DEFAULT,
    @APILabel("AI chat")
    @APIDescription("Highest write mode a user may use through the AI chat of the UI: READ_ONLY (the default), CONFIRM or AUTO.")
    val chat: AgentWriteMode = DEFAULT,
) {
    /**
     * Ceiling of a channel
     */
    fun ceiling(channel: AgentChannel): AgentWriteMode = when (channel) {
        AgentChannel.MCP -> mcp
        AgentChannel.CHAT -> chat
    }

    companion object {
        /** Ceiling of a channel when none is set */
        val DEFAULT = AgentWriteMode.READ_ONLY
    }
}

@Component
class AgentWriteModeSettingsProvider(
    private val settingsRepository: SettingsRepository,
) : SettingsProvider<AgentWriteModeSettings> {

    override val settings: AgentWriteModeSettings
        get() {
            val values = settingsRepository.values(AgentWriteModeSettings::class.java)
            return AgentWriteModeSettings(
                mcp = values.getEnum(AgentWriteModeSettings::mcp, AgentWriteModeSettings.DEFAULT),
                chat = values.getEnum(AgentWriteModeSettings::chat, AgentWriteModeSettings.DEFAULT),
            )
        }

    override val settingsClass: Class<AgentWriteModeSettings> get() = AgentWriteModeSettings::class.java
}

@Component
class AgentWriteModeSettingsManager(
    cachedSettingsService: CachedSettingsService,
    securityService: SecurityService,
    private val settingsRepository: SettingsRepository,
) : AbstractSettingsManager<AgentWriteModeSettings>(
    AgentWriteModeSettings::class.java,
    cachedSettingsService,
    securityService,
) {

    override fun doSaveSettings(settings: AgentWriteModeSettings) {
        settingsRepository.setEnum<AgentWriteModeSettings, AgentWriteMode>(settings::mcp)
        settingsRepository.setEnum<AgentWriteModeSettings, AgentWriteMode>(settings::chat)
    }

    override val id: String get() = ID

    override val title: String get() = "Agent write modes"

    companion object {
        /** ID of the settings, in the UI and in CasC */
        const val ID = "agent-write-modes"
    }
}

/**
 * CasC of the [ceiling of the write modes][AgentWriteModeSettings], under
 * `ontrack.config.settings.agent-write-modes`.
 */
@Component
class AgentWriteModeSettingsCasc(
    settingsManagerService: SettingsManagerService,
    cachedSettingsService: CachedSettingsService,
) : AbstractSubSettingsContext<AgentWriteModeSettings>(
    AgentWriteModeSettingsManager.ID,
    AgentWriteModeSettings::class,
    settingsManagerService,
    cachedSettingsService,
)
