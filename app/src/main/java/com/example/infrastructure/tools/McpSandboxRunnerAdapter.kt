package com.example.infrastructure.tools

import com.example.domain.core.extension.McpServerDescriptor
import com.example.domain.core.rethrowIfCancellation
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerEvent
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerRequest
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerSubmission
import com.example.infrastructure.mcp.McpSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The user-trusted external runner (tools/sandbox-runner). [submit] starts a
 * run exactly once; [events] only observes it, so collecting again never
 * re-executes. With no trusted runner it delegates to [fallback], which refuses
 * and audits. Audit lines carry ids and hashes, never commands or content.
 */
class McpSandboxRunnerAdapter(
    private val planner: SandboxPlanBuilder,
    private val staging: SandboxOutputStaging,
    private val openSession: (McpServerDescriptor) -> McpSession,
    private val fallback: IsolatedExecutionRunnerPort,
    private val audit: suspend (RunnerRequest, String) -> Unit = { _, _ -> },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) : IsolatedExecutionRunnerPort {

    private class Terminal(val session: McpSession, val endpoint: String) {
        @Volatile var uploaded: String? = null
    }

    private class Run(val id: String, val request: RunnerRequest) {
        val events = MutableSharedFlow<RunnerEvent>(replay = Int.MAX_VALUE)
        val finished = AtomicBoolean(false)
        val startedAt = System.currentTimeMillis()
        @Volatile var phase = "SUBMITTED"
        @Volatile var completedAt: Long? = null
        @Volatile var exitCode: Int? = null
        @Volatile var outputs: List<String> = emptyList()
        @Volatile var session: McpSession? = null
        @Volatile var job: Job? = null
    }

    private val runs = ConcurrentHashMap<String, Run>()
    private val terminals = ConcurrentHashMap<String, Terminal>()

    override suspend fun submit(request: RunnerRequest): RunnerSubmission {
        val projectId = request.projectId
        val prepared = when (val result = planner.prepare(SandboxRunSpec.of(request), projectId)) {
            SandboxPlanBuilder.Preparation.NoRunner -> return fallback.submit(request)
            is SandboxPlanBuilder.Preparation.Refused -> {
                audit(request, "REFUSED: PLAN")
                return RunnerSubmission.Refused(result.reason)
            }
            is SandboxPlanBuilder.Preparation.Ready -> result.prepared
        }
        if (request.approvedBinding != prepared.plan.binding) {
            audit(request, "REFUSED: APPROVAL_MISMATCH binding=${prepared.plan.binding}")
            return RunnerSubmission.Refused("لا توجد موافقة مطابقة لمحتوى التشغيل الحالي — اطلب موافقة جديدة.")
        }

        val terminal = request.sessionKey?.let { key ->
            terminals[key]?.takeIf { it.endpoint == prepared.server.endpointUri }
                ?: Terminal(openSession(prepared.server), prepared.server.endpointUri).also { terminals[key] = it }
        }
        val run = Run("run_" + UUID.randomUUID(), request)
        run.session = terminal?.session ?: openSession(prepared.server)
        runs[run.id] = run
        trim()
        audit(request, "ACCEPTED: ${run.id} binding=${prepared.plan.binding} files=${prepared.plan.manifest.size}")
        val job = scope.launch(start = CoroutineStart.LAZY) { execute(run, prepared, terminal) }
        run.job = job
        job.start()
        return RunnerSubmission.Accepted(run.id)
    }

    private suspend fun execute(run: Run, prepared: SandboxPlanBuilder.Prepared, terminal: Terminal?) {
        val session = run.session ?: return
        try {
            run.events.emit(RunnerEvent.StatusUpdate(run.id, run.phase))
            val arguments = JSONObject()
                .put("command", prepared.command)
                .put("timeout_ms", prepared.timeoutMs)
                .put("run_id", run.id)
            // A terminal keeps its sandbox: re-upload only when the approved files changed.
            val filesKey = prepared.plan.manifest.joinToString { it.path + it.sha256 }
            if (terminal?.uploaded != filesKey) arguments.put("files", JSONObject(prepared.files as Map<*, *>))
            val result = session.callToolOnce("run_command", arguments)
            terminal?.uploaded = filesKey
            val report = result.structured
            if (result.isError || report == null) {
                finish(run, RunnerEvent.Failed(run.id, null, result.text.take(500).ifBlank { "المشغّل لم يُرجع نتيجة" }))
                return
            }
            result.text.lineSequence().forEach { run.events.emit(RunnerEvent.LogLine(run.id, it)) }
            val staged = staging.stage(
                run.id, run.request.projectId, report.optJSONArray("outputs") ?: JSONArray(),
                prepared.plan.manifest.associate { it.path to it.sha256 }
            )
            run.outputs = staged.files.map { it.path }
            staged.rejected.forEach { run.events.emit(RunnerEvent.LogLine(run.id, "[ناتج مرفوض] $it")) }
            val exit = if (report.isNull("exitCode")) null else report.optInt("exitCode")
            run.exitCode = exit
            val noTests = prepared.command.startsWith("python3 -m unittest") && "\nRan 0 tests" in "\n" + result.text
            finish(
                run,
                when (val reason = report.optString("reason")) {
                    "EXITED" -> when {
                        noTests -> RunnerEvent.Failed(run.id, exit, "لم يُشغَّل أي اختبار")
                        exit == 0 -> RunnerEvent.Completed(run.id, 0, run.outputs, System.currentTimeMillis() - run.startedAt)
                        else -> RunnerEvent.Failed(run.id, exit, "فشل التشغيل (exit ${exit ?: "?"})")
                    }
                    "TIMED_OUT" -> RunnerEvent.TimedOut(run.id, prepared.timeoutMs)
                    "CANCELLED" -> RunnerEvent.Cancelled(run.id)
                    "RESOURCE_LIMIT" -> RunnerEvent.ResourceLimit(run.id, report.optString("limit"))
                    else -> RunnerEvent.Failed(run.id, exit, "سبب إنهاء غير معروف: ${reason.take(60)}")
                }
            )
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            // The command may or may not have run; it is never re-sent.
            run.request.sessionKey?.let { terminals.remove(it) }
            finish(run, RunnerEvent.Failed(run.id, null, "انقطع الاتصال بالمشغّل ولم يُعَد التنفيذ: ${e.message}"))
        } finally {
            if (terminal == null) withContext(NonCancellable) { runCatching { session.close() } }
        }
    }

    /** Exactly one terminal event per run. */
    private suspend fun finish(run: Run, event: RunnerEvent) {
        if (!run.finished.compareAndSet(false, true)) return
        run.phase = when (event) {
            is RunnerEvent.Completed -> "SUCCEEDED"
            is RunnerEvent.TimedOut -> "TIMED_OUT"
            is RunnerEvent.Cancelled -> "CANCELLED"
            else -> "FAILED"
        }
        run.completedAt = System.currentTimeMillis()
        audit(run.request, "FINISHED: ${run.id} state=${run.phase} exit=${run.exitCode}")
        run.events.emit(event)
    }

    override fun events(runId: String): Flow<RunnerEvent> {
        val run = runs[runId] ?: return emptyFlow()
        return run.events.transformWhile { event ->
            emit(event)
            event is RunnerEvent.LogLine || event is RunnerEvent.StatusUpdate
        }
    }

    override suspend fun status(runId: String): IsolatedExecutionRunnerPort.RunnerStatus? {
        val run = runs[runId] ?: return null
        return IsolatedExecutionRunnerPort.RunnerStatus(
            runId, run.request, run.phase, run.startedAt, run.completedAt, run.exitCode, run.outputs
        )
    }

    /** Closing the session makes the runner kill the whole process tree. */
    override suspend fun cancel(runId: String): Boolean {
        val run = runs[runId] ?: return false
        if (run.finished.get()) return false
        finish(run, RunnerEvent.Cancelled(runId))
        run.request.sessionKey?.let { terminals.remove(it) }
        run.session?.close()
        run.job?.cancel()
        return true
    }

    /** Ends a terminal's sandbox (its files are deleted by the runner). */
    suspend fun closeSession(sessionKey: String) {
        terminals.remove(sessionKey)?.session?.close()
    }

    private fun trim() {
        if (runs.size <= KEPT_RUNS) return
        runs.values.filter { it.finished.get() }.sortedBy { it.startedAt }
            .take(runs.size - KEPT_RUNS).forEach { runs.remove(it.id) }
    }

    private companion object {
        const val KEPT_RUNS = 32
    }
}
