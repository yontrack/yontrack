package net.nemerosa.ontrack.extension.ai.agent

import net.nemerosa.ontrack.repository.support.AbstractJdbcRepository
import org.springframework.stereotype.Repository
import javax.sql.DataSource

/**
 * Storage of the [write modes][AgentWriteMode] chosen by the accounts, one per account and
 * [channel][AgentChannel] (`AGENT_WRITE_MODES`), deleted with the account.
 *
 * No security check here: [AgentWriteModeService] checks who sets a mode.
 */
@Repository
class AgentWriteModeRepository(
    dataSource: DataSource,
) : AbstractJdbcRepository(dataSource) {

    /**
     * Mode of an account on a channel, null when it chose none
     */
    fun findMode(accountId: Int, channel: AgentChannel): AgentWriteMode? =
        namedParameterJdbcTemplate!!.query(
            "SELECT MODE FROM AGENT_WRITE_MODES WHERE ACCOUNT_ID = :accountId AND CHANNEL = :channel",
            mapOf("accountId" to accountId, "channel" to channel.name),
        ) { rs, _ -> AgentWriteMode.valueOf(rs.getString("MODE")) }.firstOrNull()

    /**
     * Sets the mode of an account on a channel
     */
    fun saveMode(accountId: Int, channel: AgentChannel, mode: AgentWriteMode) {
        namedParameterJdbcTemplate!!.update(
            """
                INSERT INTO AGENT_WRITE_MODES (ACCOUNT_ID, CHANNEL, MODE)
                VALUES (:accountId, :channel, :mode)
                ON CONFLICT (ACCOUNT_ID, CHANNEL) DO UPDATE SET MODE = :mode
            """.trimIndent(),
            mapOf("accountId" to accountId, "channel" to channel.name, "mode" to mode.name),
        )
    }
}
