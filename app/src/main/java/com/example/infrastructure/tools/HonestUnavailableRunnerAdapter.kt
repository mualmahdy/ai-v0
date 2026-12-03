package com.example.infrastructure.tools

import com.example.domain.ports.execution.IsolatedExecutionRunnerPort
import com.example.infrastructure.persistence.AppDatabase
import com.example.infrastructure.persistence.entities.AuditEventEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.withContext

/**
 * ============================================================================
 * HonestUnavailableRunnerAdapter — D-FIW-1 (FIW Stage 5)
 * ============================================================================
 *
 * The PRODUCTION implementation of [IsolatedExecutionRunnerPort] while the
 * external isolated infrastructure (container / remote worker with provable
 * CPU/RAM/network/filesystem isolation) does not exist.
 *
 * HONESTY CONTRACT (order §8.4 — the explicit unavailability state):
 *  - every [submit] is REFUSED with the exact reason (no queue, no fake
 *    runId, no "pending" limbo);
 *  - every refusal is AUDITED (audit_events: the request, its scope and
 *    the refusal reason — the audit trail the security requirements
 *    demand, present from day one);
 *  - [status] returns null for every runId (no fabricated snapshots);
 *  - [events] is an empty flow (no fabricated logs);
 *  - [cancel] returns false (nothing is running — never a fake success).
 *
 * The `run_code` / `run_tests` tool surfaces keep their own honest refusal
 * (admission: SANDBOX_INSUFFICIENT_ISOLATION); this adapter is the
 * INTEGRATION SEAM a real runner replaces — same contract, same audit
 * points, zero interface change.
 */
class HonestUnavailableRunnerAdapter(
    private val database: AppDatabase,
    private val clock: () -> Long = System::currentTimeMillis
) : IsolatedExecutionRunnerPort {

    override suspend fun submit(
        request: IsolatedExecutionRunnerPort.RunnerRequest
    ): IsolatedExecutionRunnerPort.RunnerSubmission = withContext(Dispatchers.IO) {
        val reason = "لا يوجد مشغّل تنفيذ معزول متاح: تشغيل شيفرة المستخدم يتطلب عزلاً حقيقياً " +
            "على مستوى العملية (حاوية أو عامل بعيد بحدود موارد وشبكة قابلة للإثبات). " +
            "الرفض صريح — لا محاكاة ولا نجاح زائف."
        // The audit trail of the REFUSED request (scope-bound, honest).
        runCatching {
            database.auditEventDao().insert(
                AuditEventEntity(
                    actorType = "AGENT",
                    actorId = request.requestedBy,
                    action = "ISOLATED_RUN_REQUESTED",
                    resourceType = "EXECUTION",
                    resourceId = request.executionId,
                    sourceScopeType = "WORKSPACE",
                    sourceScopeId = request.workspaceId,
                    targetScopeType = "PROJECT",
                    targetScopeId = request.projectId.toString(),
                    policy = request.runKind.name,
                    result = "DENIED",
                    reason = reason,
                    workspaceId = request.workspaceId,
                    projectId = request.projectId,
                    occurredAtEpochMs = clock()
                )
            )
        }
        IsolatedExecutionRunnerPort.RunnerSubmission.Refused(reason)
    }

    override fun events(runId: String): Flow<IsolatedExecutionRunnerPort.RunnerEvent> =
        emptyFlow()

    override suspend fun status(runId: String): IsolatedExecutionRunnerPort.RunnerStatus? = null

    override suspend fun cancel(runId: String): Boolean = false
}
