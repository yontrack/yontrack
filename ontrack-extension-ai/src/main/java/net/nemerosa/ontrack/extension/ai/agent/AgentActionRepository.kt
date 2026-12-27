package net.nemerosa.ontrack.extension.ai.agent

import net.nemerosa.ontrack.repository.support.AbstractJdbcRepository
import net.nemerosa.ontrack.repository.support.readLocalDateTime
import net.nemerosa.ontrack.repository.support.readLocalDateTimeNotNull
import org.springframework.stereotype.Repository
import tools.jackson.databind.node.NullNode
import java.sql.ResultSet
import java.time.LocalDateTime
import javax.sql.DataSource

/**
 * Storage of the [agent actions][AgentAction] (`AGENT_ACTIONS`).
 *
 * No security check here: [AgentActionService] is the only entry point.
 */
@Repository
class AgentActionRepository(
    dataSource: DataSource,
) : AbstractJdbcRepository(dataSource) {

    fun create(action: AgentAction) {
        namedParameterJdbcTemplate!!.update(
            """
                INSERT INTO AGENT_ACTIONS (
                    ID, ACCOUNT_ID, OWNER_ID, CHANNEL, TOOL, ARGUMENTS, HASH, SUMMARY,
                    CLIENT_NAME, AGENT_SESSION, AGENT_SESSION_LINK, PROJECT_ID,
                    STATUS, CREATED, DECIDED, DECIDED_BY, EXECUTED, RESULT, ERROR
                ) VALUES (
                    :id, :accountId, :ownerId, :channel, :tool, CAST(:arguments AS JSONB), :hash, :summary,
                    :clientName, :agentSession, :agentSessionLink, :projectId,
                    :status, :created, :decided, :decidedBy, :executed, :result, :error
                )
            """.trimIndent(),
            mapOf(
                "id" to action.id,
                "accountId" to action.accountId,
                "ownerId" to action.ownerId,
                "channel" to action.channel.name,
                "tool" to action.tool,
                "arguments" to writeJson(action.arguments),
                "hash" to action.hash,
                "summary" to action.summary,
                "clientName" to action.clientName,
                "agentSession" to action.agentSession,
                "agentSessionLink" to action.agentSessionLink,
                "projectId" to action.projectId,
                "status" to action.status.name,
                "created" to dateTimeForDB(action.created),
                "decided" to dateTimeForDB(action.decided),
                "decidedBy" to action.decidedBy,
                "executed" to dateTimeForDB(action.executed),
                "result" to action.result,
                "error" to action.error,
            )
        )
    }

    /**
     * Records the outcome of an action
     */
    fun markRun(id: String, status: AgentActionStatus, executed: LocalDateTime, result: String?, error: String?) {
        namedParameterJdbcTemplate!!.update(
            """
                UPDATE AGENT_ACTIONS
                SET STATUS = :status, EXECUTED = :executed, RESULT = :result, ERROR = :error
                WHERE ID = :id
            """.trimIndent(),
            mapOf(
                "id" to id,
                "status" to status.name,
                "executed" to dateTimeForDB(executed),
                "result" to result,
                "error" to error,
            )
        )
    }

    fun findById(id: String): AgentAction? =
        namedParameterJdbcTemplate!!.query(
            "SELECT * FROM AGENT_ACTIONS WHERE ID = :id",
            mapOf("id" to id),
        ) { rs, _ -> toAction(rs) }.firstOrNull()

    /**
     * Actions of an account - the caller - the most recent first
     */
    fun findByAccount(accountId: Int): List<AgentAction> =
        namedParameterJdbcTemplate!!.query(
            "SELECT * FROM AGENT_ACTIONS WHERE ACCOUNT_ID = :accountId ORDER BY CREATED DESC",
            mapOf("accountId" to accountId),
        ) { rs, _ -> toAction(rs) }

    /**
     * Deletes the actions created before a time
     *
     * @return Number of actions deleted
     */
    fun deleteBefore(before: LocalDateTime): Int =
        namedParameterJdbcTemplate!!.update(
            "DELETE FROM AGENT_ACTIONS WHERE CREATED < :before",
            mapOf("before" to dateTimeForDB(before)),
        )

    private fun toAction(rs: ResultSet) = AgentAction(
        id = rs.getString("ID"),
        accountId = rs.getInt("ACCOUNT_ID"),
        ownerId = rs.getInt("OWNER_ID"),
        channel = AgentChannel.valueOf(rs.getString("CHANNEL")),
        tool = rs.getString("TOOL"),
        arguments = readJson(rs, "ARGUMENTS") ?: NullNode.instance,
        hash = rs.getString("HASH"),
        summary = rs.getString("SUMMARY"),
        clientName = rs.getString("CLIENT_NAME"),
        agentSession = rs.getString("AGENT_SESSION"),
        agentSessionLink = rs.getString("AGENT_SESSION_LINK"),
        projectId = rs.getInt("PROJECT_ID").takeIf { !rs.wasNull() },
        status = AgentActionStatus.valueOf(rs.getString("STATUS")),
        created = rs.readLocalDateTimeNotNull("CREATED"),
        decided = rs.readLocalDateTime("DECIDED"),
        decidedBy = rs.getInt("DECIDED_BY").takeIf { !rs.wasNull() },
        executed = rs.readLocalDateTime("EXECUTED"),
        result = rs.getString("RESULT"),
        error = rs.getString("ERROR"),
    )
}
