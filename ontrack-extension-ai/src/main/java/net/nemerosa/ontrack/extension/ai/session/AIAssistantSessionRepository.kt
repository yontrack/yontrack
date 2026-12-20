package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.extension.ai.provider.AITokenUsage
import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.repository.support.AbstractJdbcRepository
import net.nemerosa.ontrack.repository.support.readLocalDateTimeNotNull
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.sql.ResultSet
import java.time.LocalDateTime
import javax.sql.DataSource

/**
 * Storage of the [assistant sessions][AIAssistantSession] and of their [steps][AIAssistantSessionStep]
 * (`AI_ASSISTANT_SESSIONS`, `AI_ASSISTANT_SESSION_STEPS`).
 *
 * Every write of a step locks the row of its session (`FOR UPDATE`) in the transaction which
 * numbers and stores the step: the steps of a session are numbered in the order they are committed,
 * so that a client polling for the steps after a number never misses one, and the state of the
 * session never disagrees with its turns.
 *
 * No security check here: the callers check the owner.
 */
@Repository
class AIAssistantSessionRepository(
    dataSource: DataSource,
) : AbstractJdbcRepository(dataSource) {

    fun createSession(session: AIAssistantSession) {
        namedParameterJdbcTemplate!!.update(
            """
                INSERT INTO AI_ASSISTANT_SESSIONS (
                    ID, ACCOUNT_ID, ASSISTANT, MODEL, STATE, CREATED, LAST_ACTIVITY,
                    INPUT_TOKENS, OUTPUT_TOKENS, CONTEXT_TYPE, CONTEXT_ID,
                    LAST_TURN, COMPLETED_TURN, LAST_STEP
                ) VALUES (
                    :id, :accountId, :assistant, :model, :state, :created, :lastActivity,
                    0, 0, :contextType, :contextId,
                    0, 0, 0
                )
            """.trimIndent(),
            mapOf(
                "id" to session.id,
                "accountId" to session.accountId,
                "assistant" to session.assistant,
                "model" to session.model,
                "state" to session.state.name,
                "created" to dateTimeForDB(session.created),
                "lastActivity" to dateTimeForDB(session.lastActivity),
                "contextType" to session.context?.type,
                "contextId" to session.context?.id,
            )
        )
    }

    /**
     * Gets a session of an account, null if it does not exist or belongs to another account.
     */
    fun findSession(accountId: Int, id: String): AIAssistantSession? =
        namedParameterJdbcTemplate!!.query(
            "SELECT * FROM AI_ASSISTANT_SESSIONS WHERE ID = :id AND ACCOUNT_ID = :accountId",
            mapOf("id" to id, "accountId" to accountId),
        ) { rs, _ -> toSession(rs) }.firstOrNull()

    /**
     * Gets a session, whoever owns it. For the processing of its turns only.
     */
    fun findSessionById(id: String): AIAssistantSession? =
        namedParameterJdbcTemplate!!.query(
            "SELECT * FROM AI_ASSISTANT_SESSIONS WHERE ID = :id",
            mapOf("id" to id),
        ) { rs, _ -> toSession(rs) }.firstOrNull()

    /**
     * Sessions of an account, the most recently active first.
     */
    fun findSessions(accountId: Int, context: AIAssistantSessionContext?): List<AIAssistantSession> {
        val criteria = mutableListOf("ACCOUNT_ID = :accountId")
        val params = mutableMapOf<String, Any?>("accountId" to accountId)
        if (context != null) {
            criteria += "CONTEXT_TYPE = :contextType"
            criteria += "CONTEXT_ID = :contextId"
            params["contextType"] = context.type
            params["contextId"] = context.id
        }
        return namedParameterJdbcTemplate!!.query(
            """
                SELECT * FROM AI_ASSISTANT_SESSIONS
                WHERE ${criteria.joinToString(" AND ")}
                ORDER BY LAST_ACTIVITY DESC, CREATED DESC
            """.trimIndent(),
            params,
        ) { rs, _ -> toSession(rs) }
    }

    /**
     * Deletes a session of an account, with its steps.
     *
     * @return Whether the session was found and deleted
     */
    fun deleteSession(accountId: Int, id: String): Boolean =
        namedParameterJdbcTemplate!!.update(
            "DELETE FROM AI_ASSISTANT_SESSIONS WHERE ID = :id AND ACCOUNT_ID = :accountId",
            mapOf("id" to id, "accountId" to accountId),
        ) > 0

    /**
     * Steps of a session, by turn, then by number.
     *
     * @param since Only the steps whose number is greater than this one, when not null
     * @param upToTurn Only the steps of the turns up to this one, when not null
     */
    fun findSteps(sessionId: String, since: Int? = null, upToTurn: Int? = null): List<AIAssistantSessionStep> {
        val criteria = mutableListOf("SESSION_ID = :sessionId")
        val params = mutableMapOf<String, Any?>("sessionId" to sessionId)
        if (since != null) {
            criteria += "NUMBER > :since"
            params["since"] = since
        }
        if (upToTurn != null) {
            criteria += "TURN <= :upToTurn"
            params["upToTurn"] = upToTurn
        }
        return namedParameterJdbcTemplate!!.query(
            """
                SELECT * FROM AI_ASSISTANT_SESSION_STEPS
                WHERE ${criteria.joinToString(" AND ")}
                ORDER BY TURN, NUMBER
            """.trimIndent(),
            params,
        ) { rs, _ -> toStep(rs) }
    }

    /**
     * Stores the message of the user as the first step of a new turn, and marks the session as
     * running.
     *
     * @return The session, as updated, null if it does not exist any longer
     */
    @Transactional
    fun addUserMessage(sessionId: String, text: String, time: LocalDateTime): AIAssistantSession? {
        val session = lockSession(sessionId) ?: return null
        val turn = session.lastTurn + 1
        val number = session.lastStep + 1
        insertStep(
            sessionId = sessionId,
            number = number,
            turn = turn,
            kind = AIAssistantSessionStepKind.USER_MESSAGE,
            time = time,
            text = text,
        )
        namedParameterJdbcTemplate!!.update(
            """
                UPDATE AI_ASSISTANT_SESSIONS
                SET LAST_TURN = :turn, LAST_STEP = :number, STATE = :state, LAST_ACTIVITY = :time
                WHERE ID = :id
            """.trimIndent(),
            mapOf(
                "id" to sessionId,
                "turn" to turn,
                "number" to number,
                "state" to AIAssistantSessionState.RUNNING.name,
                "time" to dateTimeForDB(time),
            )
        )
        return session.copy(
            lastTurn = turn,
            lastStep = number,
            state = AIAssistantSessionState.RUNNING,
            lastActivity = time,
        )
    }

    /**
     * Stores a step of a turn being processed. The tokens of a model reply are added to the totals
     * of the session.
     *
     * @param completes Whether this step ends the turn: the session goes back to idle when it was its
     * last turn
     * @return Whether the step was stored - not when the session does not exist any longer, or when
     * the turn is over already
     */
    @Transactional
    fun addTurnStep(
        sessionId: String,
        turn: Int,
        kind: AIAssistantSessionStepKind,
        time: LocalDateTime,
        text: String?,
        data: AIAssistantSessionStepData = AIAssistantSessionStepData(),
        usage: AITokenUsage = AITokenUsage(),
        completes: Boolean,
    ): Boolean {
        val session = lockSession(sessionId) ?: return false
        if (turn <= session.completedTurn || turn > session.lastTurn) {
            return false
        }
        val number = session.lastStep + 1
        insertStep(
            sessionId = sessionId,
            number = number,
            turn = turn,
            kind = kind,
            time = time,
            text = text,
            data = data,
            usage = usage,
        )
        val completedTurn = if (completes) turn else session.completedTurn
        val state = if (completedTurn < session.lastTurn) {
            AIAssistantSessionState.RUNNING
        } else {
            AIAssistantSessionState.IDLE
        }
        namedParameterJdbcTemplate!!.update(
            """
                UPDATE AI_ASSISTANT_SESSIONS
                SET LAST_STEP = :number,
                    COMPLETED_TURN = :completedTurn,
                    STATE = :state,
                    LAST_ACTIVITY = :time,
                    INPUT_TOKENS = INPUT_TOKENS + :inputTokens,
                    OUTPUT_TOKENS = OUTPUT_TOKENS + :outputTokens
                WHERE ID = :id
            """.trimIndent(),
            mapOf(
                "id" to sessionId,
                "number" to number,
                "completedTurn" to completedTurn,
                "state" to state.name,
                "time" to dateTimeForDB(time),
                "inputTokens" to usage.inputTokens,
                "outputTokens" to usage.outputTokens,
            )
        )
        return true
    }

    private fun lockSession(sessionId: String): AIAssistantSession? =
        namedParameterJdbcTemplate!!.query(
            "SELECT * FROM AI_ASSISTANT_SESSIONS WHERE ID = :id FOR UPDATE",
            mapOf("id" to sessionId),
        ) { rs, _ -> toSession(rs) }.firstOrNull()

    private fun insertStep(
        sessionId: String,
        number: Int,
        turn: Int,
        kind: AIAssistantSessionStepKind,
        time: LocalDateTime,
        text: String?,
        data: AIAssistantSessionStepData = AIAssistantSessionStepData(),
        usage: AITokenUsage = AITokenUsage(),
    ) {
        namedParameterJdbcTemplate!!.update(
            """
                INSERT INTO AI_ASSISTANT_SESSION_STEPS (
                    SESSION_ID, NUMBER, TURN, KIND, TIMESTAMP, TEXT, DATA, INPUT_TOKENS, OUTPUT_TOKENS
                ) VALUES (
                    :sessionId, :number, :turn, :kind, :timestamp, :text, CAST(:data AS JSONB), :inputTokens, :outputTokens
                )
            """.trimIndent(),
            mapOf(
                "sessionId" to sessionId,
                "number" to number,
                "turn" to turn,
                "kind" to kind.name,
                "timestamp" to dateTimeForDB(time),
                "text" to text,
                "data" to data.takeIf { !it.isEmpty() }?.let { writeJson(it) },
                "inputTokens" to usage.inputTokens,
                "outputTokens" to usage.outputTokens,
            )
        )
    }

    private fun toSession(rs: ResultSet) = AIAssistantSession(
        id = rs.getString("ID"),
        accountId = rs.getInt("ACCOUNT_ID"),
        assistant = rs.getString("ASSISTANT"),
        model = rs.getString("MODEL"),
        state = AIAssistantSessionState.valueOf(rs.getString("STATE")),
        created = rs.readLocalDateTimeNotNull("CREATED"),
        lastActivity = rs.readLocalDateTimeNotNull("LAST_ACTIVITY"),
        inputTokens = rs.getLong("INPUT_TOKENS"),
        outputTokens = rs.getLong("OUTPUT_TOKENS"),
        context = rs.getString("CONTEXT_TYPE")?.let { type ->
            AIAssistantSessionContext(type = type, id = rs.getString("CONTEXT_ID") ?: "")
        },
        lastTurn = rs.getInt("LAST_TURN"),
        completedTurn = rs.getInt("COMPLETED_TURN"),
        lastStep = rs.getInt("LAST_STEP"),
    )

    private fun toStep(rs: ResultSet): AIAssistantSessionStep {
        val data = readJson(rs, "DATA")?.parse<AIAssistantSessionStepData>() ?: AIAssistantSessionStepData()
        return AIAssistantSessionStep(
            number = rs.getInt("NUMBER"),
            turn = rs.getInt("TURN"),
            kind = AIAssistantSessionStepKind.valueOf(rs.getString("KIND")),
            timestamp = rs.readLocalDateTimeNotNull("TIMESTAMP"),
            text = rs.getString("TEXT"),
            toolCalls = data.toolCalls,
            toolResults = data.toolResults,
            inputTokens = rs.getLong("INPUT_TOKENS"),
            outputTokens = rs.getLong("OUTPUT_TOKENS"),
        )
    }
}
