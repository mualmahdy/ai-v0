package com.example.domain.ports.execution

import kotlinx.coroutines.flow.Flow

/**
 * ============================================================================
 * IsolatedExecutionRunnerPort — D-FIW-1 (FIW Stage 5: the IN-REPO
 * integration contract for the isolated execution runner)
 * ============================================================================
 *
 * THE contract an external isolated runner (container / remote worker)
 * must implement before `run_code` / `run_tests` can ever execute. It is
 * the seam the closure order §8.4 demanded: "نفّذ ما يمكن داخل المستودع
 * من عقود التكامل … واجعل حالة التنفيذ غير المتاح صريحة ومفهومة".
 *
 * SECURITY REQUIREMENTS any implementation MUST prove (order §8.2/§8.5 —
 * an implementation that cannot prove them is NOT a valid implementation):
 *  - a temporary, bounded workspace per run — ISOLATED from app data;
 *  - NO API keys / app credentials ever passed into the environment;
 *  - network denied by default (or restricted by an explicit policy);
 *  - CPU/RAM/storage/time limits with REAL, effective termination;
 *  - environment cleanup after the run;
 *  - an audit trail of requests, approvals and results;
 *  - no access to other projects/workspaces.
 *
 * The production adapter today ([com.example.infrastructure.tools.
 * HonestUnavailableRunnerAdapter]) is the EXPLICIT unavailability state:
 * every submission is REJECTED with the reason, audited, and no state is
 * ever fabricated. When the external infrastructure lands, a real adapter
 * replaces it WITHOUT touching this contract.
 */
interface IsolatedExecutionRunnerPort {

    /**
     * Run states (contract AI-V0-SEC-SBX-02 §A5) and the only legal transitions:
     * SUBMITTED → RUNNING → {COMPLETED, FAILED, TIMED_OUT}
     * SUBMITTED | RUNNING | CANCEL_REQUESTED → CANCELLED (after the runner confirmed the tree is dead)
     * SUBMITTED | RUNNING → CANCEL_REQUESTED
     */
    enum class RunState {
        SUBMITTED, RUNNING, CANCEL_REQUESTED, COMPLETED, FAILED, TIMED_OUT, CANCELLED;

        val isTerminal: Boolean get() = this == COMPLETED || this == FAILED || this == TIMED_OUT || this == CANCELLED

        /** The next state after this one for [event], or null when the transition is illegal.
         *  A run may end from SUBMITTED too (it finished before its RUNNING was recorded) and after a
         *  cancel request (the tree's death was confirmed, or could not be: FAILED). A terminal state
         *  never changes. */
        fun after(event: RunnerEvent): RunState? {
            if (isTerminal) return null
            return when (event) {
                is RunnerEvent.StatusUpdate -> if (event.phase == "RUNNING") RUNNING else null
                is RunnerEvent.CancelRequested -> CANCEL_REQUESTED
                is RunnerEvent.Completed -> if (this == RUNNING || this == SUBMITTED) COMPLETED else null
                is RunnerEvent.Failed -> if (this != CANCEL_REQUESTED || event.message.isNullOrBlank().not()) FAILED else null
                is RunnerEvent.TimedOut -> if (this == RUNNING || this == SUBMITTED) TIMED_OUT else null
                is RunnerEvent.Cancelled -> CANCELLED
                else -> null
            }
        }
    }

    /** What kind of run is requested. */
    enum class RunKind { BUILD, TEST, RUN }

    /**
     * The run request: sandbox-RELATIVE input files (never absolute
     * paths), the entry file, a declared environment/dependencies spec,
     * and a hard timeout. The pinned (workspaceId, projectId, taskId,
     * executionId) tuple ties the run to its owning scope for audit and
     * result attribution.
     */
    data class RunnerRequest(
        val runKind: RunKind,
        val workspaceId: String,
        val projectId: Long,
        val taskId: String,
        val executionId: String,
        val inputFiles: List<String>,
        val entryFile: String,
        val environmentSpec: String?,
        val timeoutMs: Long,
        val requestedBy: String,
        /** Inline source submitted by run_code (null for test/project runs). */
        val code: String? = null,
        /** User-typed shell command (terminal only). */
        val command: String? = null,
        /** The content hash the user approved; a runner refuses without it. */
        val approvedBinding: String? = null,
        /**
         * Kept for API compatibility. Runs never share a workspace: every run gets a fresh sandbox
         * holding exactly its approved input files, so a key never carries files between runs.
         */
        val sessionKey: String? = null,
        /** Identity of this run: the approved plan's run id (bound to the approval; executed at most once). */
        val runId: String? = null,
        /** Limits the approved runner policy insists on; the runner refuses the run if any is unenforced. */
        val requiredEnforcement: List<String> = emptyList(),
        /** The runner the approval was bound to; a submission for another runner is refused. */
        val runnerId: String? = null,
        val runnerPolicyDigest: String? = null
    )

    /** The submission verdict — BEFORE any execution starts. */
    sealed class RunnerSubmission {
        /** Accepted; [runId] identifies the run from here on. */
        data class Accepted(val runId: String) : RunnerSubmission()
        /** Refused BEFORE starting — [reason] is the explicit, user-facing cause. */
        data class Refused(val reason: String) : RunnerSubmission()
    }

    /** A streamed run event (live logs / status / final result). */
    sealed class RunnerEvent {
        data class LogLine(val runId: String, val line: String) : RunnerEvent()
        data class StatusUpdate(val runId: String, val phase: String) : RunnerEvent()
        /** Terminal SUCCESS — outputs listed as sandbox-relative paths. */
        data class Completed(
            val runId: String,
            val exitCode: Int,
            val outputFiles: List<String>,
            val durationMs: Long
        ) : RunnerEvent()
        data class Failed(val runId: String, val exitCode: Int?, val message: String) : RunnerEvent()
        data class TimedOut(val runId: String, val timeoutMs: Long) : RunnerEvent()
        /** Cancellation was requested; the process tree is being stopped and its end is not yet confirmed. */
        data class CancelRequested(val runId: String) : RunnerEvent()
        /** Emitted ONLY once the runner confirmed the process tree is dead. */
        data class Cancelled(val runId: String) : RunnerEvent()
        /** The runner killed the command for exceeding [limit]. */
        data class ResourceLimit(val runId: String, val limit: String) : RunnerEvent()
    }

    /** The durable status snapshot of one run. */
    data class RunnerStatus(
        val runId: String,
        val request: RunnerRequest,
        val phase: String,
        val startedAtEpochMs: Long,
        val completedAtEpochMs: Long?,
        val exitCode: Int?,
        val outputFiles: List<String>
    )

    /**
     * Submits a run. A refusal is an explicit, auditable, PRE-execution
     * decision — never a silent queue drop and never a fabricated success.
     */
    suspend fun submit(request: RunnerRequest): RunnerSubmission

    /** The live event stream of one run (cold/empty when unknown). */
    fun events(runId: String): Flow<RunnerEvent>

    /** The status snapshot of one run (null = no such run). */
    suspend fun status(runId: String): RunnerStatus?

    /**
     * Cancels one run. TRUE only when a live run was actually signalled;
     * FALSE is the honest "nothing to cancel" (never a fake success).
     */
    suspend fun cancel(runId: String): Boolean
}
