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
 * (`AI_ASSISTANT_SESSIONS`, `AI_ASSISTANT_SESSION_STEPS`), and of the usage of the model
 * (`AI_ASSISTANT_USAGE`), which outlives the sessions, and of the expiries of the sessions about a
 * context (`AI_ASSISTANT_EXPIRED_SESSIONS`).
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
     * Locks the sessions of an account for an assistant about a context, until the end of the current
     * transaction: two starts of a session about the same context are then one after the other, and
     * the second sees the session of the first.
     */
    fun lockContext(accountId: Int, assistant: String, context: AIAssistantSessionContext) {
        // pg_advisory_xact_lock returns void: the row is read and ignored
        namedParameterJdbcTemplate!!.query(
            "SELECT pg_advisory_xact_lock(:lockClass, hashtext(:key))",
            mapOf(
                "lockClass" to CONTEXT_LOCK_CLASS,
                "key" to "$accountId\n$assistant\n${context.type}\n${context.id}",
            ),
        ) { _, _ -> }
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
    fun findSessions(
        accountId: Int,
        context: AIAssistantSessionContext?,
        assistant: String? = null,
    ): List<AIAssistantSession> {
        val criteria = mutableListOf("ACCOUNT_ID = :accountId")
        val params = mutableMapOf<String, Any?>("accountId" to accountId)
        if (assistant != null) {
            criteria += "ASSISTANT = :assistant"
            params["assistant"] = assistant
        }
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
     * First message of the user in a session of an account, null when there is none - or when the
     * session belongs to another account.
     */
    fun findFirstMessage(accountId: Int, sessionId: String): String? =
        namedParameterJdbcTemplate!!.query(
            """
                SELECT st.TEXT
                FROM AI_ASSISTANT_SESSION_STEPS st
                JOIN AI_ASSISTANT_SESSIONS s ON s.ID = st.SESSION_ID
                WHERE s.ID = :id AND s.ACCOUNT_ID = :accountId AND st.KIND = :kind
                ORDER BY st.TURN, st.NUMBER
                LIMIT 1
            """.trimIndent(),
            mapOf("id" to sessionId, "accountId" to accountId, "kind" to AIAssistantSessionStepKind.USER_MESSAGE.name),
        ) { rs, _ -> rs.getString("TEXT") }.firstOrNull()

    /**
     * Deletes a session of an account, with its steps - not its [usage][addTurnStep].
     *
     * @return The session as it was deleted, with the name of its owner, null when there was none:
     * of two concurrent deletions, only one gets it
     */
    fun deleteSession(accountId: Int, id: String): Pair<AIAssistantSession, String>? =
        deleteSessions("s.ID = :id AND s.ACCOUNT_ID = :accountId", mapOf("id" to id, "accountId" to accountId))
            .firstOrNull()

    /**
     * Deletes a session, whoever owns it, with its steps - not its usage.
     *
     * @return The session as it was deleted, with the name of its owner, null when there was none
     */
    fun deleteSessionById(id: String): Pair<AIAssistantSession, String>? =
        deleteSessions("s.ID = :id", mapOf("id" to id)).firstOrNull()

    /**
     * Deletes the sessions about something, whoever owns them, with their steps - not their usage.
     *
     * @return The sessions as they were deleted, with the names of their owners
     */
    fun deleteSessionsByContext(context: AIAssistantSessionContext): List<Pair<AIAssistantSession, String>> =
        deleteSessions(
            "s.CONTEXT_TYPE = :contextType AND s.CONTEXT_ID = :contextId",
            mapOf("contextType" to context.type, "contextId" to context.id),
        )

    private fun deleteSessions(criteria: String, params: Map<String, Any?>): List<Pair<AIAssistantSession, String>> =
        namedParameterJdbcTemplate!!.query(
            """
                DELETE FROM AI_ASSISTANT_SESSIONS s
                USING ACCOUNTS a
                WHERE a.ID = s.ACCOUNT_ID AND $criteria
                RETURNING s.*, a.EMAIL AS OWNER_NAME
            """.trimIndent(),
            params,
        ) { rs, _ -> toSession(rs) to rs.getString("OWNER_NAME") }

    /**
     * IDs of the sessions with no activity since [before], whoever owns them.
     */
    fun findIdleSessionIds(before: LocalDateTime): List<String> =
        namedParameterJdbcTemplate!!.queryForList(
            "SELECT ID FROM AI_ASSISTANT_SESSIONS WHERE LAST_ACTIVITY < :before ORDER BY LAST_ACTIVITY",
            mapOf("before" to dateTimeForDB(before)),
            String::class.java,
        ).filterNotNull()

    /**
     * IDs of the running sessions with no activity since [before], whoever owns them.
     */
    fun findStaleSessionIds(before: LocalDateTime): List<String> =
        namedParameterJdbcTemplate!!.queryForList(
            """
                SELECT ID FROM AI_ASSISTANT_SESSIONS
                WHERE STATE = :state AND LAST_ACTIVITY < :before
                ORDER BY LAST_ACTIVITY
            """.trimIndent(),
            mapOf("state" to AIAssistantSessionState.RUNNING.name, "before" to dateTimeForDB(before)),
            String::class.java,
        ).filterNotNull()

    /**
     * Gets a session, locking its row until the end of the current transaction - in which a step is
     * then stored only after this lock is released.
     */
    fun lockSessionById(id: String): AIAssistantSession? = lockSession(id)

    /**
     * Tries to take the advisory lock on the turns of a session ([AIAssistantSessionEngine.LOCK_CLASS]),
     * until the end of the current transaction, without waiting.
     *
     * @return Whether the lock was taken: not when a replica is processing the turns of the session
     */
    fun tryLockTurns(sessionId: String): Boolean =
        namedParameterJdbcTemplate!!.queryForObject(
            "SELECT pg_try_advisory_xact_lock(:lockClass, hashtext(:id))",
            mapOf("lockClass" to AIAssistantSessionEngine.LOCK_CLASS, "id" to sessionId),
            Boolean::class.java,
        ) == true

    /**
     * Records that a session of an account about a context expired (`AI_ASSISTANT_EXPIRED_SESSIONS`),
     * replacing an earlier record about the same context.
     */
    fun recordExpiredSession(accountId: Int, context: AIAssistantSessionContext, time: LocalDateTime) {
        namedParameterJdbcTemplate!!.update(
            """
                INSERT INTO AI_ASSISTANT_EXPIRED_SESSIONS (ACCOUNT_ID, CONTEXT_TYPE, CONTEXT_ID, EXPIRED)
                VALUES (:accountId, :contextType, :contextId, :expired)
                ON CONFLICT (ACCOUNT_ID, CONTEXT_TYPE, CONTEXT_ID) DO UPDATE SET EXPIRED = EXCLUDED.EXPIRED
            """.trimIndent(),
            mapOf(
                "accountId" to accountId,
                "contextType" to context.type,
                "contextId" to context.id,
                "expired" to dateTimeForDB(time),
            )
        )
    }

    /**
     * Whether a session of an account about a context expired, and nothing has started on it since.
     */
    fun hasExpiredSession(accountId: Int, context: AIAssistantSessionContext): Boolean =
        namedParameterJdbcTemplate!!.queryForObject(
            """
                SELECT EXISTS (
                    SELECT 1 FROM AI_ASSISTANT_EXPIRED_SESSIONS
                    WHERE ACCOUNT_ID = :accountId AND CONTEXT_TYPE = :contextType AND CONTEXT_ID = :contextId
                )
            """.trimIndent(),
            mapOf("accountId" to accountId, "contextType" to context.type, "contextId" to context.id),
            Boolean::class.java,
        ) == true

    /**
     * Forgets the expiry of a session of an account about a context.
     */
    fun deleteExpiredSession(accountId: Int, context: AIAssistantSessionContext) {
        namedParameterJdbcTemplate!!.update(
            """
                DELETE FROM AI_ASSISTANT_EXPIRED_SESSIONS
                WHERE ACCOUNT_ID = :accountId AND CONTEXT_TYPE = :contextType AND CONTEXT_ID = :contextId
            """.trimIndent(),
            mapOf("accountId" to accountId, "contextType" to context.type, "contextId" to context.id),
        )
    }

    /**
     * Forgets the expiries of the sessions about a context, whoever owned them.
     */
    fun deleteExpiredSessionsByContext(context: AIAssistantSessionContext) {
        namedParameterJdbcTemplate!!.update(
            "DELETE FROM AI_ASSISTANT_EXPIRED_SESSIONS WHERE CONTEXT_TYPE = :contextType AND CONTEXT_ID = :contextId",
            mapOf("contextType" to context.type, "contextId" to context.id),
        )
    }

    /**
     * Forgets the expiries recorded before a time.
     *
     * @return Number of records deleted
     */
    fun deleteExpiredSessionsBefore(before: LocalDateTime): Int =
        namedParameterJdbcTemplate!!.update(
            "DELETE FROM AI_ASSISTANT_EXPIRED_SESSIONS WHERE EXPIRED < :before",
            mapOf("before" to dateTimeForDB(before)),
        )

    /**
     * Tokens, input and output, of the calls to the model for an account since a time, whatever the
     * sessions, deleted ones included.
     */
    fun getUsedTokens(accountId: Int, since: LocalDateTime): Long =
        namedParameterJdbcTemplate!!.queryForObject(
            """
                SELECT COALESCE(SUM(INPUT_TOKENS + OUTPUT_TOKENS), 0)
                FROM AI_ASSISTANT_USAGE
                WHERE ACCOUNT_ID = :accountId AND TIMESTAMP >= :since
            """.trimIndent(),
            mapOf("accountId" to accountId, "since" to dateTimeForDB(since)),
            Long::class.java,
        ) ?: 0

    /**
     * Deletes the usage recorded before a time.
     *
     * @return Number of records deleted
     */
    fun deleteUsageBefore(before: LocalDateTime): Int =
        namedParameterJdbcTemplate!!.update(
            "DELETE FROM AI_ASSISTANT_USAGE WHERE TIMESTAMP < :before",
            mapOf("before" to dateTimeForDB(before)),
        )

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
    fun addUserMessage(
        sessionId: String,
        text: String,
        time: LocalDateTime,
        context: AIAssistantSessionContext? = null,
    ): AIAssistantSession? =
        addTurn(
            sessionId = sessionId,
            kind = AIAssistantSessionStepKind.USER_MESSAGE,
            text = text,
            time = time,
            data = AIAssistantSessionStepData(context = context),
        )

    /**
     * Stores the outcome of a pending write as the first step of a new turn (#2311), and marks the
     * session as running.
     *
     * @param actionId ID of the agent action
     * @param text What the model is told of the outcome
     * @return The session, as updated, null if it does not exist any longer
     */
    @Transactional
    fun addActionOutcome(
        sessionId: String,
        actionId: String,
        text: String,
        time: LocalDateTime,
    ): AIAssistantSession? =
        addTurn(
            sessionId = sessionId,
            kind = AIAssistantSessionStepKind.ACTION_OUTCOME,
            text = text,
            time = time,
            data = AIAssistantSessionStepData(actionId = actionId),
        )

    private fun addTurn(
        sessionId: String,
        kind: AIAssistantSessionStepKind,
        text: String,
        time: LocalDateTime,
        data: AIAssistantSessionStepData,
    ): AIAssistantSession? {
        val session = lockSession(sessionId) ?: return null
        val turn = session.lastTurn + 1
        val number = session.lastStep + 1
        insertStep(
            sessionId = sessionId,
            number = number,
            turn = turn,
            kind = kind,
            time = time,
            text = text,
            data = data,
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
     * The [usage] of a call to the model is recorded first, in the same transaction, even when the
     * step is not stored: the tokens were spent, the session being gone or not.
     *
     * @param usage Usage record of the call to the model, for a model reply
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
        usageRecord: AIAssistantUsageRecord? = null,
        completes: Boolean,
    ): Boolean {
        if (usageRecord != null) {
            insertUsage(usageRecord, time, usage)
        }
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

    private fun insertUsage(record: AIAssistantUsageRecord, time: LocalDateTime, usage: AITokenUsage) {
        namedParameterJdbcTemplate!!.update(
            """
                INSERT INTO AI_ASSISTANT_USAGE (
                    ACCOUNT_ID, SESSION_ID, TIMESTAMP, ASSISTANT, PROVIDER, MODEL, INPUT_TOKENS, OUTPUT_TOKENS
                ) VALUES (
                    :accountId, :sessionId, :timestamp, :assistant, :provider, :model, :inputTokens, :outputTokens
                )
            """.trimIndent(),
            mapOf(
                "accountId" to record.accountId,
                "sessionId" to record.sessionId,
                "timestamp" to dateTimeForDB(time),
                "assistant" to record.assistant,
                "provider" to record.provider,
                "model" to record.model,
                "inputTokens" to usage.inputTokens,
                "outputTokens" to usage.outputTokens,
            )
        )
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
            cap = data.cap,
            context = data.context,
            actionId = data.actionId,
        )
    }

    companion object {
        /**
         * Class of the advisory lock on the sessions about a context ("AICX").
         */
        const val CONTEXT_LOCK_CLASS: Int = 0x41494358
    }
}
