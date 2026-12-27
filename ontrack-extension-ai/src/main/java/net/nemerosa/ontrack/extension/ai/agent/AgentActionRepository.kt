package net.nemerosa.ontrack.extension.ai.agent

import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.model.security.Actor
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
                    STATUS, CREATED, DECIDED, DECIDED_BY, EXECUTED, RESULT, ERROR, EXPIRES, ACTOR
                ) VALUES (
                    :id, :accountId, :ownerId, :channel, :tool, CAST(:arguments AS JSONB), :hash, :summary,
                    :clientName, :agentSession, :agentSessionLink, :projectId,
                    :status, :created, :decided, :decidedBy, :executed, :result, :error,
                    :expires, CAST(:actor AS JSONB)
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
                "expires" to dateTimeForDB(action.expires),
                "actor" to action.actor?.let { writeJson(it) },
            )
        )
    }

    /**
     * Decides a pending action, once: only when it is still [pending][AgentActionStatus.PENDING]
     * and not expired at [now] - whichever replica decides first wins.
     *
     * @param status [AgentActionStatus.APPROVED] or [AgentActionStatus.REJECTED]
     * @return Whether the action was decided by this call
     */
    fun decide(id: String, status: AgentActionStatus, now: LocalDateTime, decidedBy: Int): Boolean =
        namedParameterJdbcTemplate!!.update(
            """
                UPDATE AGENT_ACTIONS
                SET STATUS = :status, DECIDED = :now, DECIDED_BY = :decidedBy
                WHERE ID = :id AND STATUS = 'PENDING' AND (EXPIRES IS NULL OR EXPIRES > :now)
            """.trimIndent(),
            mapOf(
                "id" to id,
                "status" to status.name,
                "now" to dateTimeForDB(now),
                "decidedBy" to decidedBy,
            )
        ) == 1

    /**
     * Marks a pending action expired, when it is past its expiry at [now]
     *
     * @return Whether the action was marked by this call
     */
    fun expire(id: String, now: LocalDateTime): Boolean =
        namedParameterJdbcTemplate!!.update(
            """
                UPDATE AGENT_ACTIONS
                SET STATUS = 'EXPIRED', DECIDED = :now
                WHERE ID = :id AND STATUS = 'PENDING' AND EXPIRES <= :now
            """.trimIndent(),
            mapOf("id" to id, "now" to dateTimeForDB(now)),
        ) == 1

    /**
     * The pending actions past their expiry at [now]
     */
    fun findExpired(now: LocalDateTime): List<AgentAction> =
        namedParameterJdbcTemplate!!.query(
            "SELECT * FROM AGENT_ACTIONS WHERE STATUS = 'PENDING' AND EXPIRES <= :now ORDER BY CREATED",
            mapOf("now" to dateTimeForDB(now)),
        ) { rs, _ -> toAction(rs) }

    /**
     * An action with its names
     */
    fun findRecordById(id: String): AgentActionRecord? =
        namedParameterJdbcTemplate!!.query(
            "$SELECT_RECORD WHERE A.ID = :id",
            mapOf("id" to id),
        ) { rs, _ -> toRecord(rs) }.firstOrNull()

    /**
     * Actions visible to an account - those it asked for when it is an agent, those it is accountable
     * for otherwise - the most recent first.
     *
     * @param status Only this status
     * @param pendingAt Only the pending actions not expired at this time
     * @param since Only the actions created since this time
     */
    fun findRecords(
        accountId: Int,
        agent: Boolean,
        status: AgentActionStatus? = null,
        pendingAt: LocalDateTime? = null,
        since: LocalDateTime? = null,
    ): List<AgentActionRecord> {
        val criteria = mutableListOf(if (agent) "A.ACCOUNT_ID = :accountId" else "A.OWNER_ID = :accountId")
        val params = mutableMapOf<String, Any?>("accountId" to accountId)
        if (status != null) {
            criteria += "A.STATUS = :status"
            params["status"] = status.name
        }
        if (pendingAt != null) {
            criteria += "A.STATUS = 'PENDING' AND A.EXPIRES > :pendingAt"
            params["pendingAt"] = dateTimeForDB(pendingAt)
        }
        if (since != null) {
            criteria += "A.CREATED >= :since"
            params["since"] = dateTimeForDB(since)
        }
        return namedParameterJdbcTemplate!!.query(
            "$SELECT_RECORD WHERE ${criteria.joinToString(" AND ")} ORDER BY A.CREATED DESC",
            params,
        ) { rs, _ -> toRecord(rs) }
    }

    /**
     * Number of pending actions, not expired at [now], an account is accountable for - or asked for,
     * for an agent
     */
    fun countPending(accountId: Int, agent: Boolean, now: LocalDateTime): Int =
        namedParameterJdbcTemplate!!.queryForObject(
            """
                SELECT COUNT(*) FROM AGENT_ACTIONS
                WHERE ${if (agent) "ACCOUNT_ID" else "OWNER_ID"} = :accountId
                AND STATUS = 'PENDING' AND EXPIRES > :now
            """.trimIndent(),
            mapOf("accountId" to accountId, "now" to dateTimeForDB(now)),
            Int::class.java,
        ) ?: 0

    /**
     * Every action matching the filter, the most recent first
     */
    fun audit(filter: AgentActionAuditFilter, offset: Int, size: Int): AgentActionPage {
        val criteria = mutableListOf("1 = 1")
        val params = mutableMapOf<String, Any?>()
        filter.owner?.takeIf { it.isNotBlank() }?.let {
            criteria += "(O.EMAIL ILIKE :owner OR O.FULLNAME ILIKE :owner)"
            params["owner"] = "%${it.trim()}%"
        }
        filter.agent?.takeIf { it.isNotBlank() }?.let {
            criteria += "ACC.KIND = 'AGENT' AND (ACC.EMAIL ILIKE :agent OR ACC.FULLNAME ILIKE :agent)"
            params["agent"] = "%${it.trim()}%"
        }
        filter.status?.let {
            criteria += "A.STATUS = :status"
            params["status"] = it.name
        }
        filter.project?.takeIf { it.isNotBlank() }?.let {
            criteria += "P.NAME = :project"
            params["project"] = it.trim()
        }
        val where = criteria.joinToString(" AND ")
        val total = namedParameterJdbcTemplate!!.queryForObject(
            """
                SELECT COUNT(*) FROM AGENT_ACTIONS A
                INNER JOIN ACCOUNTS ACC ON ACC.ID = A.ACCOUNT_ID
                INNER JOIN ACCOUNTS O ON O.ID = A.OWNER_ID
                LEFT JOIN PROJECTS P ON P.ID = A.PROJECT_ID
                WHERE $where
            """.trimIndent(),
            params,
            Int::class.java,
        ) ?: 0
        val items = namedParameterJdbcTemplate!!.query(
            "$SELECT_RECORD WHERE $where ORDER BY A.CREATED DESC OFFSET :offset LIMIT :size",
            params + mapOf("offset" to offset, "size" to size),
        ) { rs, _ -> toRecord(rs) }
        return AgentActionPage(items = items, total = total)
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
        expires = rs.readLocalDateTime("EXPIRES"),
        actor = readJson(rs, "ACTOR")?.takeIf { it.isObject }?.parse<Actor>(),
    )

    private fun toRecord(rs: ResultSet) = AgentActionRecord(
        action = toAction(rs),
        account = rs.getString("ACCOUNT_EMAIL"),
        accountName = rs.getString("ACCOUNT_FULLNAME"),
        agent = rs.getString("ACCOUNT_KIND") == "AGENT",
        owner = rs.getString("OWNER_EMAIL"),
        decidedBy = rs.getString("DECIDED_BY_EMAIL"),
        project = rs.getString("PROJECT_NAME"),
    )

    companion object {
        private val SELECT_RECORD = """
            SELECT A.*,
                ACC.EMAIL AS ACCOUNT_EMAIL, ACC.FULLNAME AS ACCOUNT_FULLNAME, ACC.KIND AS ACCOUNT_KIND,
                O.EMAIL AS OWNER_EMAIL,
                D.EMAIL AS DECIDED_BY_EMAIL,
                P.NAME AS PROJECT_NAME
            FROM AGENT_ACTIONS A
            INNER JOIN ACCOUNTS ACC ON ACC.ID = A.ACCOUNT_ID
            INNER JOIN ACCOUNTS O ON O.ID = A.OWNER_ID
            LEFT JOIN ACCOUNTS D ON D.ID = A.DECIDED_BY
            LEFT JOIN PROJECTS P ON P.ID = A.PROJECT_ID
        """.trimIndent()
    }
}
