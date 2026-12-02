package com.example.application.execution

import com.example.domain.core.execution.CanonicalExecutionContext
import com.example.infrastructure.persistence.AppDatabase
import com.example.infrastructure.persistence.entities.ActionIntentEntity
import com.example.infrastructure.persistence.entities.ArtifactEntity
import com.example.infrastructure.persistence.entities.CostLedgerEntryEntity
import com.example.infrastructure.persistence.entities.ExecutionTraceNodeEntity
import com.example.infrastructure.persistence.entities.HumanApprovalRequestEntity
import com.example.infrastructure.persistence.entities.TaskEntity
import com.example.infrastructure.persistence.entities.ToolAuditEntity
import kotlinx.coroutines.flow.first

/**
 * ============================================================================
 * ExecutionInspectionService — D-FIW-8 (FIW Stage 4: the unified execution
 * center's data authority)
 * ============================================================================
 *
 * ONE READ-ONLY aggregation point that joins, for a single execution, the
 * records the system ACTUALLY persisted — never a projection that pretends
 * data exists when it does not:
 *
 *   task row (tasks) ── executionContextJson ──► CanonicalExecutionContext
 *        (executionId / sessionId / projectId / workspaceId / agent / model)
 *   real steps ....... action_intents (idempotency ledger, by executionId)
 *   trace nodes ....... execution_trace_nodes (telemetry, by executionId)
 *   tool calls ........ tool_audit_log (by executionId)
 *   approvals ......... human_approval_requests (ALL resolutions, by executionId)
 *   usage + cost ...... cost_ledger_entries (by executionId; UNKNOWN never
 *                       summed into a number — counted separately)
 *   produced outputs .. artifacts (workspace-AUTHORIZED, by executionId/taskId)
 *   live registry ..... ExecutionHost.handleFor(taskId) — the ONLY honest
 *                       source of "is it running right now"
 *
 * HONESTY CONTRACT
 *  - A null [ExecutionDetailSnapshot.context] means the task predates the
 *    canonical-context column (or failed to decode) — the UI renders the
 *    identity fields it can prove and marks the rest unknown, never guessed.
 *  - [knownCostMicro] is null when NO ledger row carries a known cost —
 *    distinct from 0 (a known zero). [unknownCostEntries] counts rows whose
 *    costStatus is UNKNOWN/missing amount.
 *  - Every list is what the DB holds for this executionId: empty means
 *    "nothing recorded", not "loading".
 */
class ExecutionInspectionService(private val database: AppDatabase) {

    /** The immutable one-execution aggregate (all fields nullable-safe). */
    data class ExecutionDetailSnapshot(
        val task: TaskEntity,
        val context: CanonicalExecutionContext?,
        val agentName: String?,
        val agentRole: String?,
        val sessionTitle: String?,
        val projectName: String?,
        val liveHandle: ExecutionHost.ExecutionHandle?,
        val steps: List<ActionIntentEntity>,
        val trace: List<ExecutionTraceNodeEntity>,
        val toolAudits: List<ToolAuditEntity>,
        val approvals: List<HumanApprovalRequestEntity>,
        val ledger: List<CostLedgerEntryEntity>,
        /** Known-cost total in micro currency units; NULL = no known row. */
        val knownCostMicro: Long?,
        /** Currency of the known-cost rows when any exist (else null). */
        val knownCostCurrency: String?,
        /** Rows whose cost is UNKNOWN/absent — never summed into a number. */
        val unknownCostEntries: Int,
        val artifacts: List<ArtifactEntity>
    ) {
        val executionId: String? get() = context?.executionId
        val isLive: Boolean get() = liveHandle != null
    }

    /**
     * Loads the full detail for one task id. Returns null when the task row
     * does not exist (the honest not-found path — the UI says so).
     */
    suspend fun executionDetail(taskId: String): ExecutionDetailSnapshot? {
        val task = database.taskDao().getTaskById(taskId) ?: return null
        val context = ExecutionContextCodec.decode(task.executionContextJson)
        val executionId = context?.executionId ?: return snapshotWithoutExecution(task, context)

        val workspaceId = context.workspaceId

        // Steps: the idempotency ledger is the durable per-step record.
        val steps = database.actionIntentDao().getIntentsForExecution(executionId)
            .sortedWith(compareBy({ it.stepIndex }, { it.createdAtEpochMs }))

        // Trace nodes (telemetry) — one-shot read of the Flow DAO.
        val trace = runCatching {
            database.executionTraceDao().forExecution(executionId).first()
        }.getOrDefault(emptyList())

        // Tool calls (governed tool audit).
        val toolAudits = runCatching {
            database.toolAuditDao().forExecution(executionId).first()
        }.getOrDefault(emptyList())

        // Approvals: every resolution, pending first.
        val approvals = database.humanApprovalRequestDao().forExecution(executionId)

        // Usage + cost: the attribution ledger rows for THIS execution.
        val ledger = database.costLedgerEntryDao().forExecution(executionId)
        val knownRows = ledger.filter { it.costAmountMicro != null && it.costStatus != "UNKNOWN" }
        val knownCostMicro = knownRows.takeIf { it.isNotEmpty() }
            ?.sumOf { it.costAmountMicro ?: 0L }
        val knownCostCurrency = knownRows.firstOrNull()?.currency
        val unknownCostEntries = ledger.count { it.costAmountMicro == null || it.costStatus == "UNKNOWN" }

        // Produced outputs: workspace-AUTHORIZED artifact join.
        val artifacts = workspaceId?.let {
            database.artifactDao().forExecutionOrTask(it, executionId, task.id)
        } ?: database.artifactDao().forExecutionOrTask(task.workspaceId ?: "", executionId, task.id)

        val liveHandle = ExecutionHost.handleFor(taskId)

        return ExecutionDetailSnapshot(
            task = task,
            context = context,
            agentName = agentNameFor(task.assignedAgentId),
            agentRole = context?.agentRole?.name,
            sessionTitle = context?.sessionId?.let { sessionId ->
                workspaceId?.let { ws ->
                    database.conversationSessionDao().byIdAndWorkspace(sessionId, ws)?.title
                }
            },
            projectName = context?.projectId?.let { database.projectDao().getProjectById(it)?.name },
            liveHandle = liveHandle,
            steps = steps,
            trace = trace,
            toolAudits = toolAudits,
            approvals = approvals,
            ledger = ledger,
            knownCostMicro = knownCostMicro,
            knownCostCurrency = knownCostCurrency,
            unknownCostEntries = unknownCostEntries,
            artifacts = artifacts
        )
    }

    /**
     * A task with no decodable canonical context: everything derived FROM
     * the context stays honestly null/empty; the task row itself and the
     * live registry are still real. Cost/artifact joins keyed by executionId
     * are impossible in this state — rendered as "not recorded", never
     * fabricated.
     */
    private suspend fun snapshotWithoutExecution(
        task: TaskEntity,
        context: CanonicalExecutionContext?
    ): ExecutionDetailSnapshot = ExecutionDetailSnapshot(
        task = task,
        context = context,
        agentName = agentNameFor(task.assignedAgentId),
        agentRole = null,
        sessionTitle = null,
        projectName = null,
        liveHandle = ExecutionHost.handleFor(task.id),
        steps = emptyList(),
        trace = emptyList(),
        toolAudits = emptyList(),
        approvals = emptyList(),
        ledger = emptyList(),
        knownCostMicro = null,
        knownCostCurrency = null,
        unknownCostEntries = 0,
        artifacts = emptyList()
    )

    private suspend fun agentNameFor(agentId: String): String? =
        database.agentDefinitionDao().getAgentById(agentId)?.name
}
