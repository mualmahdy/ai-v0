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
 * D-FIW-8 continuation (round 2) — SCOPE + currency/estimate honesty:
 *  - [executionDetail] takes an OPTIONAL workspace scope: a task that
 *    belongs to ANOTHER workspace is an honest not-found — never a leak
 *    of another workspace's executions, approvals or costs.
 *  - cost totals are SPLIT per currency AND per ACTUAL/ESTIMATED class:
 *    USD and EUR never merge into one number, an estimate never wears
 *    the "actual" label, and UNKNOWN rows stay counted, never summed.
 *  - [taskIdForExecution] is the reverse lookup the activity feed uses to
 *    open the execution center for the execution it is showing.
 *
 * HONESTY CONTRACT
 *  - A null [ExecutionDetailSnapshot.context] means the task predates the
 *    canonical-context column (or failed to decode) — the UI renders the
 *    identity fields it can prove and marks the rest unknown, never guessed.
 *  - [knownCostMicro] is null when NO ledger row carries a known ACTUAL
 *    cost — distinct from 0 (a known zero). [unknownCostEntries] counts
 *    rows whose costStatus is UNKNOWN/missing amount.
 *  - Every list is what the DB holds for this executionId: empty means
 *    "nothing recorded", not "loading".
 */
class ExecutionInspectionService(private val database: AppDatabase) {

    /**
     * Per-currency cost totals for one execution — ACTUAL and ESTIMATED sums
     * kept in SEPARATE fields (an estimate never wears the actual label),
     * UNKNOWN rows counted only. Currencies NEVER merge into one number.
     */
    data class CostTotals(
        val currency: String,
        /** Known ACTUAL cost in micro units (rows with costStatus ACTUAL). */
        val actualMicro: Long,
        /** Known ESTIMATED cost in micro units (rows with costStatus ESTIMATED). */
        val estimatedMicro: Long,
        /** Rows with unknown cost — counted, never summed. */
        val unknownEntries: Int,
        /** Total rows in this currency. */
        val entries: Int
    )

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
        /** Per-currency ACTUAL/ESTIMATED splits — currencies never merge. */
        val costTotals: List<CostTotals>,
        /** Known ACTUAL total in micro units; NULL = no known ACTUAL row.
         *
         * Only non-null when every known-ACTUAL row shares ONE currency —
         * a mixed-currency execution exposes the split through
         * [costTotals] instead of a fabricated merged number. */
        val knownCostMicro: Long?,
        /** Currency of the known-ACTUAL rows when they share one (else null). */
        val knownCostCurrency: String?,
        /** Known ESTIMATED total (single currency, else null). */
        val estimatedCostMicro: Long?,
        /** Rows whose cost is UNKNOWN/absent — never summed into a number. */
        val unknownCostEntries: Int,
        val artifacts: List<ArtifactEntity>
    ) {
        val executionId: String? get() = context?.executionId
        val isLive: Boolean get() = liveHandle != null
    }

    /**
     * Loads the full detail for one task id. Returns null when the task row
     * does not exist (the honest not-found path — the UI says so) OR when
     * [expectedWorkspaceId] is provided and the task belongs to a
     * DIFFERENT workspace (cross-workspace records are invisible — scope
     * integrity, never a leak).
     */
    suspend fun executionDetail(
        taskId: String,
        expectedWorkspaceId: String? = null
    ): ExecutionDetailSnapshot? {
        val task = database.taskDao().getTaskById(taskId) ?: return null
        if (expectedWorkspaceId != null && task.workspaceId != expectedWorkspaceId) {
            // Scope gate: another workspace's task is an honest not-found.
            return null
        }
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

        // Usage + cost: the attribution ledger rows for THIS execution,
        // split by currency AND by ACTUAL/ESTIMATED — never merged.
        val ledger = database.costLedgerEntryDao().forExecution(executionId)
        val costTotals = costTotalsOf(ledger)
        val knownActualMicroByCurrency: Map<String, Long> = costTotals
            .filter { it.actualMicro > 0 }
            .associate { it.currency to it.actualMicro }
        // Single-currency ACTUAL total only; mixed currencies stay split.
        val knownCostMicro = when {
            knownActualMicroByCurrency.isEmpty() -> null
            knownActualMicroByCurrency.size == 1 ->
                knownActualMicroByCurrency.values.sum()
            else -> null
        }
        val knownCostCurrency = when (knownActualMicroByCurrency.size) {
            1 -> knownActualMicroByCurrency.keys.first()
            else -> null
        }
        val estimatedByCurrency = costTotals.filter { it.estimatedMicro > 0 }
        val estimatedCostMicro = when {
            estimatedByCurrency.size == 1 -> estimatedByCurrency.first().estimatedMicro
            else -> null
        }
        val unknownCostEntries = costTotals.sumOf { it.unknownEntries }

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
            costTotals = costTotals,
            knownCostMicro = knownCostMicro,
            knownCostCurrency = knownCostCurrency,
            estimatedCostMicro = estimatedCostMicro,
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
        costTotals = emptyList(),
        knownCostMicro = null,
        knownCostCurrency = null,
        estimatedCostMicro = null,
        unknownCostEntries = 0,
        artifacts = emptyList()
    )

    /**
     * D-FIW-8 continuation — the reverse lookup: which task (of the given
     * workspace) owns this kernel executionId? The activity feed uses it
     * to open the execution center for the execution it is displaying.
     * Null = no task in this workspace claims the execution (honest).
     */
    suspend fun taskIdForExecution(
        executionId: String,
        workspaceId: String?
    ): String? {
        if (executionId.isBlank()) return null
        val candidates = workspaceId?.let {
            database.taskDao().getTasksForWorkspace(it)
        } ?: database.taskDao().getAllTasks()
        return candidates.firstOrNull { task ->
            ExecutionContextCodec.decode(task.executionContextJson)?.executionId == executionId
        }?.id
    }

    /** Per-currency ACTUAL/ESTIMATED split (UNKNOWN counted, never summed). */
    private fun costTotalsOf(ledger: List<CostLedgerEntryEntity>): List<CostTotals> =
        ledger.groupBy { it.currency }
            .toSortedMap()
            .map { (currency, rows) ->
                val knownActual = rows.filter {
                    it.costAmountMicro != null && it.costStatus == "ACTUAL" && !it.isEstimate
                }
                val knownEstimated = rows.filter {
                    it.costAmountMicro != null && (it.costStatus == "ESTIMATED" || it.isEstimate)
                }
                CostTotals(
                    currency = currency,
                    actualMicro = knownActual.sumOf { it.costAmountMicro ?: 0L },
                    estimatedMicro = knownEstimated.sumOf { it.costAmountMicro ?: 0L },
                    unknownEntries = rows.count {
                        it.costAmountMicro == null || it.costStatus == "UNKNOWN"
                    },
                    entries = rows.size
                )
            }

    private suspend fun agentNameFor(agentId: String): String? =
        database.agentDefinitionDao().getAgentById(agentId)?.name
}
