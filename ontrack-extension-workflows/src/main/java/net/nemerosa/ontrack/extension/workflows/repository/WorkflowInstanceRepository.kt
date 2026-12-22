package net.nemerosa.ontrack.extension.workflows.repository

import tools.jackson.databind.JsonNode
import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.workflows.definition.Workflow
import net.nemerosa.ontrack.extension.workflows.engine.WorkflowInstance
import net.nemerosa.ontrack.extension.workflows.engine.WorkflowInstanceFilter
import net.nemerosa.ontrack.extension.workflows.engine.WorkflowInstanceLauncher
import net.nemerosa.ontrack.extension.workflows.engine.WorkflowInstanceNode
import net.nemerosa.ontrack.extension.workflows.engine.WorkflowInstanceNodeStatus
import net.nemerosa.ontrack.extension.workflows.recovery.WorkflowNodeRecoveryCandidate
import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.model.events.SerializableEvent
import net.nemerosa.ontrack.model.events.merge
import net.nemerosa.ontrack.model.pagination.PaginatedList
import net.nemerosa.ontrack.model.security.Actor
import net.nemerosa.ontrack.model.templating.TemplatingContextData
import net.nemerosa.ontrack.model.trigger.TriggerData
import net.nemerosa.ontrack.model.trigger.TriggerRegistry
import net.nemerosa.ontrack.model.trigger.getTriggerById
import net.nemerosa.ontrack.repository.support.AbstractJdbcRepository
import net.nemerosa.ontrack.repository.support.readLocalDateTimeNotNull
import net.nemerosa.ontrack.repository.support.readLocalDateTime
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.LocalDateTime
import javax.sql.DataSource

@Repository
class WorkflowInstanceRepository(
    dataSource: DataSource,
    val triggerRegistry: TriggerRegistry,
) : AbstractJdbcRepository(dataSource) {

    /**
     * Stores a new instance, whose nodes are all about to be dispatched.
     *
     * @param instance Instance to store
     * @param launcher Who launched the instance, if known, to resume its nodes as them
     */
    fun createInstance(instance: WorkflowInstance, launcher: WorkflowInstanceLauncher? = null) {
        namedParameterJdbcTemplate!!.update(
            """
                INSERT INTO WKF_INSTANCES(ID, TIMESTAMP, WORKFLOW, EVENT, TRIGGER_ID, TRIGGER_DATA, ACCOUNT, ACTOR)
                VALUES (:id, :timestamp, CAST(:workflow AS JSONB), CAST(:event AS JSONB), :triggerId, CAST(:triggerData AS JSONB), :account, CAST(:actor AS JSONB))
            """.trimIndent(),
            mapOf(
                "id" to instance.id,
                "timestamp" to dateTimeForDB(instance.timestamp),
                "workflow" to writeJson(instance.workflow),
                "event" to writeJson(instance.event),
                "triggerId" to instance.triggerData?.id,
                "triggerData" to writeJson(instance.triggerData?.data),
                "account" to launcher?.account,
                "actor" to launcher?.actor?.let { writeJson(it) },
            )
        )
        instance.contexts.forEach { (contextName, contextData) ->
            namedParameterJdbcTemplate!!.update(
                """
                    INSERT INTO WKF_INSTANCE_CONTEXT(INSTANCE_ID, CONTEXT_ID, HANDLER_ID, DATA)
                    VALUES (:instanceId, :contextId, :handlerId, CAST(:data AS JSONB))
                """.trimIndent(),
                mapOf(
                    "instanceId" to instance.id,
                    "contextId" to contextName,
                    "handlerId" to contextData.id,
                    "data" to writeJson(contextData.data),
                )
            )
        }
        instance.nodesExecutions.forEach { nx ->
            namedParameterJdbcTemplate!!.update(
                """
                   INSERT INTO WKF_INSTANCE_NODES(INSTANCE_ID, NODE_ID, STATUS, START_TIME, END_TIME, OUTPUT, ERROR, DISPATCHED) 
                   VALUES (:instanceId, :nodeId, :status, :startTime, :endTime, CAST(:output as JSONB), :error, :dispatched)
                """.trimIndent(),
                mapOf(
                    "instanceId" to instance.id,
                    "dispatched" to dateTimeForDB(instance.timestamp),
                    "nodeId" to nx.id,
                    "status" to nx.status.name,
                    "startTime" to dateTimeForDB(nx.startTime),
                    "endTime" to dateTimeForDB(nx.endTime),
                    "output" to writeJson(nx.output),
                    "error" to nx.error,
                )
            )
        }
    }

    /**
     * **Unchecked on purpose. Do not add an authorization check here.**
     *
     * This repository is read by the workflow engine on its queue threads, so a check here would
     * fire on every node execution and stall running workflows; and it would be bypassed anyway by
     * the `asAdmin` block through which `EntityWorkflowInstanceServiceImpl` reaches instances.
     *
     * Reads which do need authorizing are gated at the service boundary instead, by
     * [WorkflowInstanceAccessService][net.nemerosa.ontrack.extension.workflows.acl.WorkflowInstanceAccessService].
     */
    fun findWorkflowInstance(id: String): WorkflowInstance? =
        namedParameterJdbcTemplate!!.query(
            """
                SELECT *
                FROM WKF_INSTANCES
                WHERE ID = :id
            """.trimIndent(),
            mapOf("id" to id)
        ) { rs, _ ->
            toWorkflowInstance(rs)
        }.firstOrNull()

    /**
     * Loads several instances at once.
     *
     * [findWorkflowInstance] costs three queries per instance (the instance, its nodes, its
     * contexts). Loading a list of instances one by one therefore does not scale, so this issues
     * exactly three queries whatever the number of ids.
     *
     * Ids which no longer resolve are simply absent from the result; the order of the result is not
     * significant (see [WorkflowEngine.findWorkflowInstances], which restores the caller's order).
     */
    fun findWorkflowInstances(ids: Collection<String>): List<WorkflowInstance> {
        if (ids.isEmpty()) return emptyList()

        // The instance rows are read first, and the two child queries are then scoped to the ids
        // actually found. Reading the children first would open a window: under READ COMMITTED each
        // statement takes its own snapshot, so an instance committed between the child queries and
        // the instance query would come back with no nodes at all -- and an instance with no nodes
        // computes as STARTED (see WorkflowInstance.computeStatus), which would show a live
        // workflow as freshly started rather than simply not resolving it. An instance and its
        // nodes are written in the same transaction, so once the instance row is visible its
        // children are too.
        val rows = namedParameterJdbcTemplate!!.query(
            """
                SELECT *
                FROM WKF_INSTANCES
                WHERE ID IN (:ids)
            """.trimIndent(),
            mapOf("ids" to ids.toSet()),
        ) { rs, _ ->
            rs.getString("ID") to rs.toInstanceRow()
        }

        if (rows.isEmpty()) return emptyList()
        val foundIds = rows.map { it.first }.toSet()
        val params = mapOf("ids" to foundIds)

        val nodesByInstance = namedParameterJdbcTemplate!!.query(
            """
                SELECT *
                FROM WKF_INSTANCE_NODES
                WHERE INSTANCE_ID IN (:ids)
            """.trimIndent(),
            params,
        ) { rsn, _ ->
            rsn.getString("INSTANCE_ID") to toWorkflowInstanceNode(rsn)
        }.groupBy({ it.first }, { it.second })

        val contextsByInstance = namedParameterJdbcTemplate!!.query(
            """
                SELECT *
                FROM WKF_INSTANCE_CONTEXT
                WHERE INSTANCE_ID IN (:ids)
            """.trimIndent(),
            params,
        ) { rsn, _ ->
            rsn.getString("INSTANCE_ID") to (rsn.getString("CONTEXT_ID")!! to TemplatingContextData(
                id = rsn.getString("HANDLER_ID"),
                data = readJson(rsn, "DATA")!!,
            ))
        }.groupBy({ it.first }, { it.second })

        return rows.map { (instanceId, row) ->
            row.toWorkflowInstance(
                id = instanceId,
                nodesExecutions = nodesByInstance[instanceId] ?: emptyList(),
                contexts = contextsByInstance[instanceId]?.toMap() ?: emptyMap(),
            )
        }
    }

    /**
     * A `WKF_INSTANCES` row, held while the child rows are being loaded. The `ResultSet` cannot be
     * kept across the child queries, so the columns are read up front.
     */
    private data class InstanceRow(
        val triggerId: String?,
        val triggerData: JsonNode?,
        val timestamp: LocalDateTime,
        val workflow: JsonNode,
        val event: JsonNode,
    ) {
        fun toWorkflowInstance(
            id: String,
            nodesExecutions: List<WorkflowInstanceNode>,
            contexts: Map<String, TemplatingContextData>,
        ): WorkflowInstance {
            val parsedWorkflow = workflow.parse<Workflow>()
            return WorkflowInstance(
                id = id,
                timestamp = timestamp,
                workflow = parsedWorkflow,
                event = event.parse(),
                triggerData = if (triggerId != null && triggerData != null) {
                    TriggerData(id = triggerId, data = triggerData)
                } else {
                    null
                },
                contexts = contexts,
                nodesExecutions = nodesExecutions.orderedLike(parsedWorkflow),
            )
        }

        /**
         * Node executions come back from the database in no particular order -- the queries have no
         * ORDER BY, and which index the planner picks decides what order they happen to arrive in.
         * They are ordered here to match the node declaration order of the workflow, which is the
         * order [createInstance] builds them in and the order a reader expects to see them.
         *
         * Executions with no matching node in the definition (which should not happen) are kept, at
         * the end, rather than silently dropped.
         */
        private fun List<WorkflowInstanceNode>.orderedLike(workflow: Workflow): List<WorkflowInstanceNode> {
            val rank = workflow.nodes.withIndex().associate { (index, node) -> node.id to index }
            return sortedBy { rank[it.id] ?: Int.MAX_VALUE }
        }
    }

    private fun toWorkflowInstance(rs: ResultSet): WorkflowInstance {
        val instanceId = rs.getString("ID")
        val nodesExecutions = namedParameterJdbcTemplate!!.query(
            """
                SELECT *
                FROM WKF_INSTANCE_NODES
                WHERE INSTANCE_ID = :instanceId
            """.trimIndent(),
            mapOf(
                "instanceId" to instanceId,
            )
        ) { rsn, _ ->
            toWorkflowInstanceNode(rsn)
        }
        val contexts = namedParameterJdbcTemplate!!.query(
            """
                SELECT *
                FROM WKF_INSTANCE_CONTEXT
                WHERE INSTANCE_ID = :instanceId
            """.trimIndent(),
            mapOf(
                "instanceId" to instanceId,
            )
        ) { rsn, _ ->
            rsn.getString("CONTEXT_ID")!! to TemplatingContextData(
                id = rsn.getString("HANDLER_ID"),
                data = readJson(rsn, "DATA")!!,
            )
        }.toMap()
        return toWorkflowInstance(rs, nodesExecutions, contexts)
    }

    /**
     * Maps a `WKF_INSTANCES` row, with its nodes and contexts already loaded. Shared by the
     * single-instance and the batched paths so that both build the exact same object.
     */
    private fun toWorkflowInstance(
        rs: ResultSet,
        nodesExecutions: List<WorkflowInstanceNode>,
        contexts: Map<String, TemplatingContextData>,
    ): WorkflowInstance = rs.toInstanceRow().toWorkflowInstance(
        id = rs.getString("ID"),
        nodesExecutions = nodesExecutions,
        contexts = contexts,
    )

    private fun ResultSet.toInstanceRow() = InstanceRow(
        triggerId = getString("TRIGGER_ID"),
        triggerData = readJson(this, "TRIGGER_DATA"),
        timestamp = readLocalDateTimeNotNull("TIMESTAMP"),
        workflow = readJson(this, "WORKFLOW")!!,
        event = readJson(this, "EVENT")!!,
    )

    private fun toWorkflowInstanceNode(rsn: ResultSet) = WorkflowInstanceNode(
        id = rsn.getString("NODE_ID"),
        status = WorkflowInstanceNodeStatus.valueOf(rsn.getString("STATUS")),
        startTime = rsn.readLocalDateTime("START_TIME"),
        endTime = rsn.readLocalDateTime("END_TIME"),
        output = readJson(rsn, "OUTPUT"),
        error = rsn.getString("ERROR"),
    )

    /**
     * Claims a node for the process [owner], which is about to run it.
     *
     * @return False if the node was no longer to be run: claimed by another delivery of its message,
     * or finished
     */
    fun claimNode(instanceId: String, nodeId: String, owner: String): Boolean =
        namedParameterJdbcTemplate!!.update(
            """
                UPDATE WKF_INSTANCE_NODES
                SET STATUS = :status, OWNER = :owner
                WHERE INSTANCE_ID = :instanceId
                AND NODE_ID = :nodeId
                AND STATUS = :created
            """.trimIndent(),
            mapOf(
                "instanceId" to instanceId,
                "nodeId" to nodeId,
                "owner" to owner,
                "status" to WorkflowInstanceNodeStatus.WAITING.name,
                "created" to WorkflowInstanceNodeStatus.CREATED.name,
            )
        ) > 0

    fun nodeStarted(instanceId: String, nodeId: String, owner: String?): Boolean =
        namedParameterJdbcTemplate!!.update(
            """
                UPDATE WKF_INSTANCE_NODES
                SET STATUS = :status, START_TIME = :startTime
                WHERE INSTANCE_ID = :instanceId
                AND NODE_ID = :nodeId
                AND (CAST(:owner AS VARCHAR) IS NULL OR OWNER = :owner)
            """.trimIndent(),
            mapOf(
                "instanceId" to instanceId,
                "nodeId" to nodeId,
                "owner" to owner,
                "status" to WorkflowInstanceNodeStatus.STARTED.name,
                "startTime" to dateTimeForDB(Time.now),
            )
        ) > 0

    fun nodeSuccess(instanceId: String, nodeId: String, output: JsonNode?, event: SerializableEvent?, owner: String?): Boolean {
        val updated = namedParameterJdbcTemplate!!.update(
            """
                UPDATE WKF_INSTANCE_NODES
                SET STATUS = :status, OUTPUT = CAST(:output as JSONB), END_TIME = :endTime
                WHERE INSTANCE_ID = :instanceId
                AND NODE_ID = :nodeId
                AND (CAST(:owner AS VARCHAR) IS NULL OR OWNER = :owner)
            """.trimIndent(),
            mapOf(
                "instanceId" to instanceId,
                "nodeId" to nodeId,
                "owner" to owner,
                "status" to WorkflowInstanceNodeStatus.SUCCESS.name,
                "output" to writeJson(output),
                "endTime" to dateTimeForDB(Time.now),
            )
        ) > 0
        if (updated && event != null) {
            mergeInstanceEvent(instanceId, event)
        }
        return updated
    }

    private fun mergeInstanceEvent(instanceId: String, event: SerializableEvent) {
        // Locking the existing event
        val existingEvent = namedParameterJdbcTemplate!!.query(
            """
                SELECT EVENT
                FROM WKF_INSTANCES
                WHERE ID = :instanceId
                FOR UPDATE
            """.trimIndent(),
            mapOf(
                "instanceId" to instanceId,
            )
        ) { rs, _ ->
            readJson(rs, "EVENT")!!.parse<SerializableEvent>()
        }.first()
        // Merging the two events
        val mergedEvent: SerializableEvent = existingEvent.merge(event)
        // Saving the event back
        namedParameterJdbcTemplate!!.update(
            """
                UPDATE WKF_INSTANCES
                SET EVENT = CAST(:event AS JSONB)
                WHERE ID = :instanceId
            """.trimIndent(),
            mapOf(
                "instanceId" to instanceId,
                "event" to writeJson(mergedEvent)
            )
        )
    }

    fun nodeProgress(instanceId: String, nodeId: String, output: JsonNode?, owner: String?): Boolean =
        namedParameterJdbcTemplate!!.update(
            """
                UPDATE WKF_INSTANCE_NODES
                SET OUTPUT = CAST(:output as JSONB)
                WHERE INSTANCE_ID = :instanceId
                AND NODE_ID = :nodeId
                AND (CAST(:owner AS VARCHAR) IS NULL OR OWNER = :owner)
            """.trimIndent(),
            mapOf(
                "instanceId" to instanceId,
                "nodeId" to nodeId,
                "owner" to owner,
                "output" to writeJson(output),
            )
        ) > 0

    fun nodeError(instanceId: String, nodeId: String, message: String?, output: JsonNode?, owner: String?): Boolean {
        val actualOutput = output ?: getNodeOutput(instanceId, nodeId)
        return namedParameterJdbcTemplate!!.update(
            """
                UPDATE WKF_INSTANCE_NODES
                SET STATUS = :status, OUTPUT = CAST(:output as JSONB), ERROR = :error, END_TIME = :endTime
                WHERE INSTANCE_ID = :instanceId
                AND NODE_ID = :nodeId
                AND (CAST(:owner AS VARCHAR) IS NULL OR OWNER = :owner)
            """.trimIndent(),
            mapOf(
                "instanceId" to instanceId,
                "nodeId" to nodeId,
                "owner" to owner,
                "status" to WorkflowInstanceNodeStatus.ERROR.name,
                "output" to writeJson(actualOutput),
                "error" to message,
                "endTime" to dateTimeForDB(Time.now),
            )
        ) > 0
    }

    fun nodeCancelled(instanceId: String, nodeId: String, message: String, owner: String?): Boolean =
        namedParameterJdbcTemplate!!.update(
            """
                UPDATE WKF_INSTANCE_NODES
                SET STATUS = :status, ERROR = :error, END_TIME = :endTime
                WHERE INSTANCE_ID = :instanceId
                AND NODE_ID = :nodeId
                AND (CAST(:owner AS VARCHAR) IS NULL OR OWNER = :owner)
            """.trimIndent(),
            mapOf(
                "instanceId" to instanceId,
                "nodeId" to nodeId,
                "owner" to owner,
                "status" to WorkflowInstanceNodeStatus.CANCELLED.name,
                "error" to message,
                "endTime" to dateTimeForDB(Time.now),
            )
        ) > 0

    fun getNodeStatus(instanceId: String, nodeId: String) =
        namedParameterJdbcTemplate!!.queryForObject(
            """
                SELECT STATUS
                FROM WKF_INSTANCE_NODES
                WHERE INSTANCE_ID = :instanceId
                AND NODE_ID = :nodeId
            """.trimIndent(),
            mapOf(
                "instanceId" to instanceId,
                "nodeId" to nodeId,
            ),
            String::class.java
        )?.let { WorkflowInstanceNodeStatus.valueOf(it) }

    /**
     * Gets the statuses of several nodes at once.
     *
     * Used when a node waits for all its parents: one query per waiting node instead of
     * one query per parent keeps the pressure on the connection pool under control.
     *
     * @return Statuses indexed by node ID. Unknown nodes are simply absent from the map.
     */
    fun getNodeStatuses(instanceId: String, nodeIds: Collection<String>): Map<String, WorkflowInstanceNodeStatus> {
        if (nodeIds.isEmpty()) return emptyMap()
        val result = mutableMapOf<String, WorkflowInstanceNodeStatus>()
        namedParameterJdbcTemplate!!.query(
            """
                SELECT NODE_ID, STATUS
                FROM WKF_INSTANCE_NODES
                WHERE INSTANCE_ID = :instanceId
                AND NODE_ID IN (:nodeIds)
            """.trimIndent(),
            mapOf(
                "instanceId" to instanceId,
                "nodeIds" to nodeIds,
            ),
        ) { rs, _ ->
            result[rs.getString("NODE_ID")] = WorkflowInstanceNodeStatus.valueOf(rs.getString("STATUS"))
        }
        return result
    }

    fun getNodeOutput(instanceId: String, nodeId: String): JsonNode? =
        namedParameterJdbcTemplate!!.query(
            """
                SELECT OUTPUT
                FROM WKF_INSTANCE_NODES
                WHERE INSTANCE_ID = :instanceId
                AND NODE_ID = :nodeId
            """.trimIndent(),
            mapOf(
                "instanceId" to instanceId,
                "nodeId" to nodeId,
            ),
        ) { rs, _ ->
            readJson(rs, "OUTPUT")
        }.firstOrNull()

    fun stopInstance(instanceId: String) {
        findWorkflowInstance(instanceId)?.let { instance ->
            // Marking each unfinished node as cancelled
            instance.nodesExecutions.forEach { nx ->
                if (!nx.status.finished) {
                    nodeCancelled(instanceId, nx.id, "Instance stopped", owner = null)
                }
            }
            // Updates the instance status
        }
    }

    /**
     * Unfinished nodes, for their recovery.
     */
    fun findRecoveryCandidates(): List<WorkflowNodeRecoveryCandidate> =
        jdbcTemplate!!.query(
            """
                SELECT n.INSTANCE_ID, n.NODE_ID, n.STATUS, n.OWNER, n.DISPATCHED, i.TIMESTAMP, i.ACCOUNT, i.ACTOR
                FROM WKF_INSTANCE_NODES n
                JOIN WKF_INSTANCES i ON i.ID = n.INSTANCE_ID
                WHERE n.STATUS IN ('CREATED', 'WAITING', 'STARTED')
            """.trimIndent()
        ) { rs, _ ->
            val account: String? = rs.getString("ACCOUNT")
            val actor: Actor? = readJson(rs, "ACTOR")?.parse()
            WorkflowNodeRecoveryCandidate(
                instanceId = rs.getString("INSTANCE_ID"),
                nodeId = rs.getString("NODE_ID"),
                status = WorkflowInstanceNodeStatus.valueOf(rs.getString("STATUS")),
                owner = rs.getString("OWNER"),
                dispatched = rs.readLocalDateTime("DISPATCHED"),
                instanceTimestamp = rs.readLocalDateTimeNotNull("TIMESTAMP"),
                launcher = if (account != null || actor != null) {
                    WorkflowInstanceLauncher(account = account, actor = actor)
                } else {
                    null
                },
            )
        }

    /**
     * Puts a node back to [WorkflowInstanceNodeStatus.CREATED], without owner, as dispatched at [time].
     *
     * @return False if the node is no longer as the [candidate] saw it
     */
    fun resetNode(candidate: WorkflowNodeRecoveryCandidate, time: LocalDateTime): Boolean =
        updateRecoveryCandidate(
            candidate = candidate,
            set = "STATUS = :newStatus, OWNER = NULL, DISPATCHED = :time",
            params = mapOf(
                "newStatus" to WorkflowInstanceNodeStatus.CREATED.name,
                "time" to dateTimeForDB(time),
            ),
        )

    /**
     * Puts an abandoned node in error, without owner.
     *
     * @return False if the node is no longer as the [candidate] saw it
     */
    fun abandonNode(candidate: WorkflowNodeRecoveryCandidate, message: String, time: LocalDateTime): Boolean =
        updateRecoveryCandidate(
            candidate = candidate,
            set = "STATUS = :newStatus, OWNER = NULL, ERROR = :error, END_TIME = :time",
            params = mapOf(
                "newStatus" to WorkflowInstanceNodeStatus.ERROR.name,
                "error" to message,
                "time" to dateTimeForDB(time),
            ),
        )

    /**
     * Updates a node only if it is still as the [candidate] saw it, so that two processes
     * recovering the same node at once do not both act on it.
     */
    private fun updateRecoveryCandidate(
        candidate: WorkflowNodeRecoveryCandidate,
        set: String,
        params: Map<String, Any?>,
    ): Boolean =
        namedParameterJdbcTemplate!!.update(
            """
                UPDATE WKF_INSTANCE_NODES
                SET $set
                WHERE INSTANCE_ID = :instanceId
                AND NODE_ID = :nodeId
                AND STATUS = :status
                AND OWNER IS NOT DISTINCT FROM CAST(:owner AS VARCHAR)
                AND DISPATCHED IS NOT DISTINCT FROM CAST(:dispatched AS VARCHAR)
            """.trimIndent(),
            params + mapOf(
                "instanceId" to candidate.instanceId,
                "nodeId" to candidate.nodeId,
                "status" to candidate.status.name,
                "owner" to candidate.owner,
                "dispatched" to dateTimeForDB(candidate.dispatched),
            )
        ) > 0

    private fun buildFilter(
        workflowInstanceFilter: WorkflowInstanceFilter,
        criterias: MutableList<String>,
        params: MutableMap<String, Any?>,
    ) {
        if (!workflowInstanceFilter.name.isNullOrBlank()) {
            criterias += "i.WORKFLOW::JSONB->>'name' = :name"
            params["name"] = workflowInstanceFilter.name
        }
        workflowInstanceFilter.triggerId?.takeIf { it.isNotBlank() }?.let { triggerId ->
            criterias += "i.TRIGGER_ID = :triggerId"
            params["triggerId"] = triggerId
            workflowInstanceFilter.triggerData?.takeIf { it.isNotBlank() }?.let { triggerData ->
                // We need to the trigger
                val trigger = triggerRegistry.getTriggerById<Any>(triggerId)
                // We need to convert the trigger data into a JSON path in the trigger data JSON
                trigger.filterCriteria(
                    token = triggerData,
                    criterias = criterias,
                    params = params,
                )
            }
        }
    }

    private fun findInstancesWithStatus(workflowInstanceFilter: WorkflowInstanceFilter): PaginatedList<WorkflowInstance> {
        val criterias = mutableListOf<String>()
        val params = mutableMapOf<String, Any?>()

        // Instance level criterias
        buildFilter(workflowInstanceFilter, criterias, params)

        // Node level criterias
        params["status"] = workflowInstanceFilter.status?.name

        // Where clause
        val where = if (criterias.isEmpty()) {
            ""
        } else {
            "WHERE " + criterias.joinToString(" AND ") { "($it)" }
        }

        /**
         * See [WorkflowInstance.computeStatus]
         */
        val subQuery = """
            SELECT i.*,
            CASE 
                WHEN COUNT(*) = SUM(CASE WHEN n.status = 'CREATED' THEN 1 ELSE 0 END)
                     THEN 'STARTED'
                WHEN SUM(
                     CASE WHEN n.status IN ('ERROR','CANCELLED','TIMEOUT','SUCCESS') 
                          THEN 0 
                          ELSE 1 
                     END
                   ) > 0
                     THEN 'RUNNING'
                WHEN SUM(CASE WHEN n.status = 'ERROR' THEN 1 ELSE 0 END) > 0
                     THEN 'ERROR'
                WHEN SUM(CASE WHEN n.status IN ('CANCELLED','TIMEOUT') THEN 1 ELSE 0 END) > 0
                     THEN 'STOPPED'
                WHEN COUNT(*) = SUM(CASE WHEN n.status = 'SUCCESS' THEN 1 ELSE 0 END)
                     THEN 'SUCCESS'
                ELSE 'RUNNING'
            END AS computed_status
            FROM wkf_instances i
            JOIN wkf_instance_nodes n ON i.id = n.instance_id
            GROUP BY i.id
        """.trimIndent()

        val count = namedParameterJdbcTemplate!!.queryForObject(
            """
                SELECT COUNT(*)
                FROM (
                    $subQuery
                    $where
                ) AS sub
                WHERE sub.computed_status = :status
            """.trimIndent(),
            params,
            Int::class.java
        ) ?: 0

        val items = namedParameterJdbcTemplate!!.query(
            """
                SELECT sub.*
                FROM (
                    $subQuery
                    $where
                ) AS sub
                WHERE sub.computed_status = :status
                ORDER BY sub.TIMESTAMP DESC
                LIMIT :limit
                OFFSET :offset
            """.trimIndent(),
            params + mapOf(
                "limit" to workflowInstanceFilter.size,
                "offset" to workflowInstanceFilter.offset
            )
        ) { rs, _ ->
            toWorkflowInstance(rs)
        }

        return PaginatedList.create(
            items = items,
            offset = workflowInstanceFilter.offset,
            pageSize = workflowInstanceFilter.size,
            total = count
        )
    }

    fun findInstances(workflowInstanceFilter: WorkflowInstanceFilter): PaginatedList<WorkflowInstance> {

        val criterias = mutableListOf<String>()
        val params = mutableMapOf<String, Any?>()

        if (!workflowInstanceFilter.id.isNullOrBlank()) {
            criterias += "i.ID = :id"
            params["id"] = workflowInstanceFilter.id
        } else if (workflowInstanceFilter.status != null) {
            return findInstancesWithStatus(workflowInstanceFilter)
        } else {
            buildFilter(workflowInstanceFilter, criterias, params)
        }

        val where = if (criterias.isEmpty()) {
            ""
        } else {
            "WHERE " + criterias.joinToString(" AND ") { "($it)" }
        }

        val count = namedParameterJdbcTemplate!!.queryForObject(
            """
                SELECT COUNT(*)
                FROM WKF_INSTANCES i
                $where
            """.trimIndent(),
            params,
            Int::class.java
        ) ?: 0

        val items = namedParameterJdbcTemplate!!.query(
            """
                SELECT *
                FROM WKF_INSTANCES i
                $where
                ORDER BY i.TIMESTAMP DESC
                LIMIT :limit
                OFFSET :offset
            """.trimIndent(),
            params + mapOf(
                "limit" to workflowInstanceFilter.size,
                "offset" to workflowInstanceFilter.offset
            )
        ) { rs, _ ->
            toWorkflowInstance(rs)
        }

        return PaginatedList.create(
            items = items,
            offset = workflowInstanceFilter.offset,
            pageSize = workflowInstanceFilter.size,
            total = count
        )
    }

    fun clearAll() {
        jdbcTemplate!!.update(
            """
                -- noinspection SqlWithoutWhere
                DELETE FROM WKF_INSTANCES
            """.trimIndent()
        )
    }

    fun cleanup(time: LocalDateTime) {
        val timestamp = dateTimeForDB(time)!!
        namedParameterJdbcTemplate!!.update(
            """
                DELETE FROM WKF_INSTANCES
                WHERE TIMESTAMP < :timestamp
            """.trimIndent(),
            mapOf(
                "timestamp" to timestamp,
            )
        )
    }

}