package com.example.infrastructure.tools

import com.example.domain.core.extension.McpServerDescriptor
import com.example.domain.core.rethrowIfCancellation
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerEvent
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerRequest
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerSubmission
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunState
import com.example.infrastructure.mcp.McpSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * The user-trusted external runner (tools/sandbox-runner). [submit] starts a
 * run exactly once under its approved run id; [events] only observes it, so
 * collecting again never re-executes. Every run gets its own session and a
 * fresh sandbox holding exactly the approved files — nothing a previous run
 * left behind is ever visible. Cancellation is announced as CANCELLED only
 * after the runner confirmed the process tree is dead. With no trusted runner
 * it delegates to [fallback], which refuses and audits. Audit lines carry ids
 * and hashes, never commands or content.
 */
class McpSandboxRunnerAdapter(
    private val planner: SandboxPlanBuilder,
    private val staging: SandboxOutputStaging,
    private val openSession: (McpServerDescriptor) -> McpSession,
    private val fallback: IsolatedExecutionRunnerPort,
    private val audit: suspend (RunnerRequest, String) -> Unit = { _, _ -> },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) : IsolatedExecutionRunnerPort {

    private class Run(val id: String, val request: RunnerRequest, val prepared: SandboxPlanBuilder.Prepared) {
        val events = MutableSharedFlow<RunnerEvent>(replay = Int.MAX_VALUE)
        val finished = AtomicBoolean(false)
        val startedAt = System.currentTimeMillis()
        val state = AtomicReference(RunState.SUBMITTED)
        @Volatile var completedAt: Long? = null
        @Volatile var exitCode: Int? = null
        @Volatile var outputs: List<String> = emptyList()
        @Volatile var limitHits: List<String> = emptyList()
        /** What the runner reported per limit for THIS run (requested / configured / verified / unavailable). */
        @Volatile var evidence: List<IsolatedExecutionRunnerPort.LimitEvidence> = emptyList()
        @Volatile var failureCause: IsolatedExecutionRunnerPort.FailureCause? = null
        @Volatile var reason: String? = null
        @Volatile var cancelRequested = false
        /** Set right before the command is handed to the session; once true the runner may be executing it. */
        @Volatile var callSent = false
        @Volatile var session: McpSession? = null
        @Volatile var job: Job? = null
    }

    private val runs = ConcurrentHashMap<String, Run>()

    override suspend fun submit(request: RunnerRequest): RunnerSubmission {
        val projectId = request.projectId
        val prepared = when (val result = planner.prepare(SandboxRunSpec.of(request), projectId, request.runId ?: "run_" + UUID.randomUUID())) {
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
        if (request.runId != null && request.runId != prepared.plan.runId) {
            audit(request, "REFUSED: RUN_ID_MISMATCH")
            return RunnerSubmission.Refused("معرّف التشغيل لا يطابق الموافقة.")
        }
        if ((request.runnerId != null && request.runnerId != prepared.runner.runnerId) ||
            (request.runnerPolicyDigest != null && request.runnerPolicyDigest != prepared.runner.policyDigest)) {
            audit(request, "REFUSED: RUNNER_MISMATCH")
            return RunnerSubmission.Refused("المشغّل الحالي ليس المشغّل الذي عُيِّن في الموافقة.")
        }
        val run = Run(prepared.plan.runId, request, prepared)
        run.session = openSession(prepared.server)
        if (runs.putIfAbsent(run.id, run) != null) {
            audit(request, "REFUSED: DUPLICATE_RUN_ID run=${run.id}")
            return RunnerSubmission.Refused("معرّف التشغيل مستخدم مسبقاً.")
        }
        trim()
        audit(request, "ACCEPTED: ${run.id} binding=${prepared.plan.binding} files=${prepared.plan.manifest.size}")
        val job = scope.launch(start = CoroutineStart.LAZY) { execute(run, prepared) }
        run.job = job
        job.start()
        return RunnerSubmission.Accepted(run.id)
    }

    private fun transition(run: Run, event: RunnerEvent) {
        run.state.updateAndGet { current -> current.after(event) ?: current }
    }

    private suspend fun execute(run: Run, prepared: SandboxPlanBuilder.Prepared) {
        val session = run.session ?: return
        try {
            run.events.emit(RunnerEvent.StatusUpdate(run.id, "SUBMITTED"))
            val arguments = JSONObject()
                .put("command", prepared.command)
                .put("timeout_ms", prepared.timeoutMs)
                .put("run_id", run.id)
                .put("required_enforcement", JSONArray(prepared.runner.unenforced().let { SandboxProtocolKeys.REQUIRED.toList() }))
                .put("files", JSONObject(prepared.files as Map<*, *>))
            // Exactly once: the call is never re-sent. If the connection drops, the runner's own record
            // of this run id decides what happened (resume a finished run, never repeat it).
            // The session is established first; only then is the command handed over.
            try {
                session.establish()
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                return resumeAfterDisconnect(run, e)
            }
            run.callSent = true
            // A cancel that arrived before this line ends the run here: the command has not been sent.
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val report = try {
                val result = session.callToolOnce("run_command", arguments)
                // An error reply is the runner's own refusal (a limit or isolation mechanism was not
                // enforced, a run id was reused, …): nothing ran.
                if (result.isError) return finish(run, RunnerEvent.Failed(run.id, null, result.text.take(500).ifBlank { "المشغّل لم يُرجع نتيجة" }, IsolatedExecutionRunnerPort.FailureCause.RUNNER_REFUSED))
                result.structured ?: return finish(run, RunnerEvent.Failed(run.id, null, "المشغّل لم يُرجع نتيجة منظمة"))
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                return resumeAfterDisconnect(run, e)
            }
            complete(run, prepared, report, session)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            finish(run, RunnerEvent.Failed(run.id, null, "فشل التنفيذ: ${e.message?.take(200)}"))
        } finally {
            withContext(NonCancellable) { runCatching { session.close() } }
        }
    }

    private suspend fun complete(run: Run, prepared: SandboxPlanBuilder.Prepared, report: JSONObject, session: McpSession) {
        if (run.cancelRequested && report.optString("reason") != "CANCELLED") {
            // The runner finished before the cancel landed; the outcome is what it is.
        }
        transition(run, RunnerEvent.StatusUpdate(run.id, "RUNNING"))
        run.events.emit(RunnerEvent.StatusUpdate(run.id, "RUNNING"))
        if (report.optString("text").isNotBlank()) report.optString("text").lineSequence().forEach { run.events.emit(RunnerEvent.LogLine(run.id, it)) }
        val staged = staging.stage(
            run.id, run.request.projectId, run.request.workspaceId, run.request.requestedBy,
            report.optJSONArray("outputs") ?: JSONArray(), prepared.plan.manifest.associate { it.path to it.sha256 }
        )
        run.outputs = staged.files.map { it.path }
        run.limitHits = report.optJSONArray("limitHits")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        run.evidence = evidenceOf(report.optJSONObject("evidence"))
        run.reason = report.optString("reason").takeIf { it.isNotBlank() }
        staged.rejected.forEach { run.events.emit(RunnerEvent.LogLine(run.id, "[ناتج مرفوض] $it")) }
        val exit = if (report.isNull("exitCode")) null else report.optInt("exitCode")
        run.exitCode = exit
        val noTests = prepared.command.startsWith("python3 -m unittest") && "\nRan 0 tests" in "\n" + report.optString("text")
        val event = when (val reason = report.optString("reason")) {
            "EXITED" -> when {
                noTests -> RunnerEvent.Failed(run.id, exit, "لم يُشغَّل أي اختبار")
                exit == 0 -> RunnerEvent.Completed(run.id, 0, run.outputs, System.currentTimeMillis() - run.startedAt)
                else -> RunnerEvent.Failed(run.id, exit, "فشل التشغيل (exit ${exit ?: "?"})")
            }
            "TIMED_OUT" -> RunnerEvent.TimedOut(run.id, prepared.timeoutMs)
            "CANCELLED" -> RunnerEvent.Cancelled(run.id)
            "RESOURCE_LIMIT" -> RunnerEvent.Failed(run.id, null, "أوقف المشغّل الأمر لتجاوزه حد الموارد: ${report.optString("limit")}")
            else -> RunnerEvent.Failed(run.id, exit, "سبب إنهاء غير معروف: ${reason.take(60)}")
        }
        if (event is RunnerEvent.Completed || event is RunnerEvent.Failed) {
            run.events.emit(RunnerEvent.StatusUpdate(run.id, if (event is RunnerEvent.Completed) "COMPLETED" else "FAILED"))
        }
        finish(run, event)
    }

    /** The connection dropped mid-call: ask the runner what became of this run id; never send it again. */
    private suspend fun resumeAfterDisconnect(run: Run, cause: Exception) {
        val session = run.session ?: return finish(run, RunnerEvent.Failed(run.id, null, "انقطع الاتصال بالمشغّل ولم يُعَد التنفيذ: ${cause.message?.take(200)}", IsolatedExecutionRunnerPort.FailureCause.CONNECTION_LOST))
        val status = try {
            session.runStatus(run.id)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            return finish(run, RunnerEvent.Failed(run.id, null, "انقطع الاتصال بالمشغّل وتعذّر معرفة مصير التشغيل؛ لم يُعَد الإرسال: ${e.message?.take(200)}", IsolatedExecutionRunnerPort.FailureCause.CONNECTION_LOST))
        }
        when (status.optString("state")) {
            "COMPLETED", "FAILED", "TIMED_OUT", "CANCELLED" -> status.optJSONObject("result")?.let { complete(run, run.prepared, it, session) }
                ?: finish(run, RunnerEvent.Failed(run.id, null, "انتهى التشغيل لدى المشغّل دون نتيجة قابلة للاسترجاع"))
            "RUNNING", "SUBMITTED", "CANCEL_REQUESTED" -> {
                val deadline = System.currentTimeMillis() + RESUME_POLL_MS
                while (System.currentTimeMillis() < deadline) {
                    delay(RESUME_POLL_INTERVAL_MS)
                    val again = try { session.runStatus(run.id) } catch (e: Exception) { e.rethrowIfCancellation(); break }
                    if (again.optString("state") in TERMINAL_STATES) {
                        again.optJSONObject("result")?.let { return complete(run, run.prepared, it, session) }
                    }
                }
                finish(run, RunnerEvent.Failed(run.id, null, "التشغيل مستمر لدى المشغّل بعد انقطاع الاتصال؛ لم يُعَد الإرسال — ألغِه من الطرفية إن لزم", IsolatedExecutionRunnerPort.FailureCause.CONNECTION_LOST))
            }
            else -> finish(run, RunnerEvent.Failed(run.id, null, "لم يبدأ المشغّل هذا التشغيل؛ لم يُعَد الإرسال. أعد الطلب بموافقة جديدة.", IsolatedExecutionRunnerPort.FailureCause.CONNECTION_LOST))
        }
    }

    /** Exactly one terminal event per run. */
    private suspend fun finish(run: Run, event: RunnerEvent) {
        if (!run.finished.compareAndSet(false, true)) return
        transition(run, event)
        run.completedAt = System.currentTimeMillis()
        if (event is RunnerEvent.Failed) { run.failureCause = event.cause; run.reason = event.message }
        if (event is RunnerEvent.TimedOut) run.reason = "TIMED_OUT"
        if (event is RunnerEvent.Cancelled) run.reason = "CANCELLED"
        audit(run.request, "FINISHED: ${run.id} state=${run.state.get()} exit=${run.exitCode}")
        run.events.emit(event)
    }

    override fun events(runId: String): Flow<RunnerEvent> {
        val run = runs[runId] ?: return emptyFlow()
        return run.events.transformWhile { event ->
            emit(event)
            event is RunnerEvent.LogLine || event is RunnerEvent.StatusUpdate || event is RunnerEvent.CancelRequested
        }
    }

    override suspend fun status(runId: String): IsolatedExecutionRunnerPort.RunnerStatus? {
        val runsSafe = runs[runId] ?: return null
        return IsolatedExecutionRunnerPort.RunnerStatus(
            runId, runsSafe.request, runsSafe.state.get().name, runsSafe.startedAt, runsSafe.completedAt, runsSafe.exitCode, runsSafe.outputs,
            runnerId = runsSafe.prepared.runner.runnerId, backend = "${runsSafe.prepared.runner.backendName} ${runsSafe.prepared.runner.backendVersion}",
            evidence = runsSafe.evidence, limitHits = runsSafe.limitHits, failureCause = runsSafe.failureCause, reason = runsSafe.reason
        )
    }

    /**
     * Requests cancellation. The run becomes CANCELLED only once the runner confirmed the process
     * tree is dead (its session-close handshake answers 2xx exactly then, or the run's own reply says
     * CANCELLED); otherwise it ends as FAILED with the reason, never as CANCELLED.
     */
    override suspend fun cancel(runId: String): Boolean {
        val run = runs[runId] ?: return false
        if (run.state.get().isTerminal) return false
        if (!run.cancelRequested) {
            run.cancelRequested = true
            transition(run, RunnerEvent.CancelRequested(runId))
            run.events.emit(RunnerEvent.CancelRequested(runId))
            audit(run.request, "CANCEL_REQUESTED: $runId")
        }
        if (!run.callSent) {
            // The command has not been handed to the session yet, so it cannot have reached the runner:
            // stopping the job is the whole cancel. Should the job have passed that point meanwhile,
            // the command may be executing and the close handshake below decides — never an assumed CANCELLED.
            run.job?.cancel()
            if (!run.callSent) {
                if (!run.finished.get()) finish(run, RunnerEvent.Cancelled(runId))
                return true
            }
        }
        // The runner answers the session close with 2xx exactly when every process tree of the session
        // is dead (it waits for them before replying); 409 means one is still ending.
        val closeStatus = run.session?.closeVerified()
        if (closeStatus == 200) {
            run.job?.cancel()
            if (!run.finished.get()) finish(run, RunnerEvent.Cancelled(runId))
            return true
        }
        val ended = run.job?.let { withTimeoutOrNull(CANCEL_GRACE_MS) { it.join() } != null } ?: true
        if (ended && run.finished.get() && run.state.get() == RunState.CANCELLED) return true
        if (!run.finished.get()) {
            // Could not prove the tree is dead: report that honestly instead of CANCELLED.
            finish(run, RunnerEvent.Failed(runId, null, "طُلب الإلغاء لكن لم يُؤكَّد توقف العمليات لدى المشغّل (إغلاق الجلسة: $closeStatus).", IsolatedExecutionRunnerPort.FailureCause.CANCEL_UNCONFIRMED))
        }
        return true
    }

    /** Ends a session; kept for API compatibility (runs never share files). */
    suspend fun closeSession(sessionKey: String) {
        // No per-session workspace exists any more: every run already closed its own session.
    }

    private fun trim() {
        if (runs.size <= KEPT_RUNS) return
        runs.values.filter { it.finished.get() }.sortedBy { it.startedAt }
            .take(runs.size - KEPT_RUNS).forEach { runs.remove(it.id) }
    }

    companion object {
        private const val KEPT_RUNS = 32
        private const val RESUME_POLL_MS = 15_000L
        private const val RESUME_POLL_INTERVAL_MS = 500L
        private const val CANCEL_GRACE_MS = 6_000L
        private val TERMINAL_STATES = setOf("COMPLETED", "FAILED", "TIMED_OUT", "CANCELLED")

        /** The runner's evidence object, one entry per limit; numbers and strings are kept as text. */
        fun evidenceOf(evidence: JSONObject?): List<IsolatedExecutionRunnerPort.LimitEvidence> {
            val source = evidence ?: return emptyList()
            val required = com.example.domain.core.security.sandbox.SandboxProtocol.REQUIRED_ENFORCEMENT
            val keys = source.keys().asSequence().sortedWith(compareBy<String> { it !in required }.thenBy { it }).toList()
            return keys.mapNotNull { key ->
                val entry = source.optJSONObject(key) ?: return@mapNotNull null
                fun text(name: String): String? = entry.opt(name)?.takeIf { it != JSONObject.NULL }?.toString()
                IsolatedExecutionRunnerPort.LimitEvidence(
                    limit = key, state = entry.optString("state").ifBlank { "unavailable" }, mechanism = text("mechanism"),
                    requested = text("requested") ?: text("requestedMs") ?: text("requestedBytes"),
                    configured = text("configured") ?: text("configuredBytes"),
                    verified = text("verified") ?: text("verifiedBytes")
                )
            }
        }
    }
}

private object SandboxProtocolKeys {
    val REQUIRED: List<String> = com.example.domain.core.security.sandbox.SandboxProtocol.REQUIRED_ENFORCEMENT.sorted()
}
