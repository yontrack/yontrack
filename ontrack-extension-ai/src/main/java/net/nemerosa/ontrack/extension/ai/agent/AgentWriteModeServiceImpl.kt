package net.nemerosa.ontrack.extension.ai.agent

import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.AgentService
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.settings.CachedSettingsService
import net.nemerosa.ontrack.model.structure.ID
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class AgentWriteModeServiceImpl(
    private val repository: AgentWriteModeRepository,
    private val cachedSettingsService: CachedSettingsService,
    private val securityService: SecurityService,
    private val agentService: AgentService,
) : AgentWriteModeService {

    override fun getCeiling(channel: AgentChannel): AgentWriteMode =
        cachedSettingsService.getCachedSettings(AgentWriteModeSettings::class.java).ceiling(channel)

    @Transactional(readOnly = true)
    override fun getEffectiveMode(channel: AgentChannel): AgentWriteMode {
        val user = securityService.currentUser ?: return AgentWriteMode.READ_ONLY
        val account = user.account ?: return AgentWriteMode.READ_ONLY
        if (account.isAgent && !channel.agents) {
            return AgentWriteMode.READ_ONLY
        }
        return AgentWriteMode.effective(
            ceiling = getCeiling(channel),
            account = repository.findMode(account.id(), channel),
            readOnly = user.readOnly != null,
        )
    }

    @Transactional(readOnly = true)
    override fun getWriteModes(agentId: Int?): List<AgentWriteModeInfo> {
        val account = target(agentId, setting = false)
        // An agent has a mode only for the channels agents use
        return AgentChannel.entries
            .filter { it.agents || !account.isAgent }
            .map { info(account, it, current = agentId == null) }
    }

    override fun setWriteMode(channel: AgentChannel, mode: AgentWriteMode, agentId: Int?): AgentWriteModeInfo {
        val account = target(agentId, setting = true)
        if (account.isAgent && !channel.agents) {
            throw AgentWriteModeAgentChannelException(channel)
        }
        val ceiling = getCeiling(channel)
        if (mode > ceiling) {
            throw AgentWriteModeAboveCeilingException(channel, mode, ceiling)
        }
        repository.saveMode(account.id(), channel, mode)
        return info(account, channel, current = agentId == null)
    }

    /**
     * The account whose modes are read or set: the current user, or an agent it manages.
     */
    private fun target(agentId: Int?, setting: Boolean): Account {
        securityService.checkAuthenticated()
        val current = securityService.currentUser?.account
            ?: throw IllegalStateException("No account for the current user")
        return if (agentId == null) {
            if (setting && current.isAgent) {
                throw AgentWriteModeSelfAgentException()
            }
            current
        } else {
            // Owner or administrator only - and never an agent managing an agent
            agentService.findAgent(ID.of(agentId))
                ?.takeIf { !current.isAgent }
                ?: throw AgentWriteModeAgentNotFoundException(agentId)
        }
    }

    private fun info(account: Account, channel: AgentChannel, current: Boolean): AgentWriteModeInfo {
        val ceiling = getCeiling(channel)
        val mode = repository.findMode(account.id(), channel) ?: AgentWriteMode.READ_ONLY
        return AgentWriteModeInfo(
            channel = channel,
            mode = mode,
            ceiling = ceiling,
            effectiveMode = AgentWriteMode.effective(
                ceiling = ceiling,
                account = mode,
                readOnly = current && securityService.currentUser?.readOnly != null,
            ),
        )
    }
}
