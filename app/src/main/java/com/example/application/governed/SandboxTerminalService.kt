package com.example.application.governed

import com.example.domain.core.Outcome
import com.example.domain.core.security.governance.PrincipalType
import com.example.domain.core.tools.ToolFailure
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort
import java.util.UUID

/**
 * The typed terminal goes through the SAME admission, content-bound approval
 * and runner as the agent. The only difference is who reads the prompt.
 * Every command is its own run in a fresh sandbox holding exactly the files
 * listed for it: nothing from an earlier command is visible to a later one.
 */
class SandboxTerminalService(
    private val toolchain: CodingToolchainService,
    private val gate: HumanApprovalGate,
    private val scope: () -> Pair<String, Long>?,
    private val userId: () -> String,
    /** The runner behind the toolchain, for the cancel button and live run state. */
    private val runner: IsolatedExecutionRunnerPort? = null,
    private val closeSandbox: suspend (sessionKey: String) -> Unit = {}
) {
    class Pending(
        val approvalId: String,
        val prompt: String,
        val expiresAtEpochMs: Long,
        /** The run this approval authorises; cancelling it stops the command's whole process tree. */
        val runId: String?,
        internal val executionId: String,
        internal val tool: String,
        internal val arguments: Map<String, Any?>,
        internal val projectId: Long,
        internal val workspaceId: String
    )

    sealed interface Step {
        data class NeedsApproval(val pending: Pending) : Step
        data class Output(val text: String) : Step
    }

    /**
     * A run's live state for the terminal surface: the runner port's status of exactly one run id,
     * including what the runner reported per limit. Nothing is filled in that the runner did not say.
     */
    data class RunView(
        val runId: String,
        val state: String,
        val startedAtEpochMs: Long,
        val completedAtEpochMs: Long?,
        val exitCode: Int?,
        val outputFiles: List<String>,
        val runnerId: String? = null,
        val backend: String? = null,
        val evidence: List<IsolatedExecutionRunnerPort.LimitEvidence> = emptyList(),
        val limitHits: List<String> = emptyList(),
        val failureCause: IsolatedExecutionRunnerPort.FailureCause? = null,
        val reason: String? = null
    ) {
        private val runState get() = IsolatedExecutionRunnerPort.RunState.values().firstOrNull { it.name == state }
        val isTerminal: Boolean get() = runState?.isTerminal ?: (completedAtEpochMs != null)
    }

    @Volatile private var sessionKey = newSessionKey()
    /** The toolchain's pre-execution refusal of the last command, if it refused one. */
    @Volatile private var refusal: String? = null

    suspend fun prepare(command: String, inputFiles: List<String>): Step {
        val (workspaceId, projectId) = scope() ?: return Step.Output("! لا يوجد مشروع نشط.")
        val executionId = "term_" + UUID.randomUUID()
        // `:apply <run_id>` brings a run's quarantined files into the project.
        val applyId = command.trim().takeIf { it.startsWith(APPLY) }?.removePrefix(APPLY)?.trim()
        val tool = if (applyId != null) "apply_run_outputs" else "run_terminal"
        val arguments: Map<String, Any?> =
            if (applyId != null) mapOf("run_id" to applyId)
            else mapOf("command" to command, "input_files" to inputFiles)
        refusal = null
        val outcome = execute(executionId, tool, arguments, projectId, workspaceId, null)
        refusal = refusalOf(outcome)
        val request = gate.pendingApprovals().firstOrNull { it.executionId == executionId }
        if (request != null) refusal = null   // waiting for consent is not a refusal
        return if (request != null) {
            Step.NeedsApproval(
                Pending(
                    request.approvalId, request.prompt, request.expiresAtEpochMs, request.runId,
                    executionId, tool, arguments, projectId, workspaceId
                )
            )
        } else {
            Step.Output(describe(outcome))
        }
    }

    /** The user approved: the run executes under the very same approval (same scope, content and run id). */
    suspend fun confirm(pending: Pending): String {
        gate.approve(pending.approvalId, userId())
        val outcome = execute(
            pending.executionId, pending.tool, pending.arguments, pending.projectId,
            pending.workspaceId, pending.approvalId
        )
        refusal = refusalOf(outcome)
        return describe(outcome)
    }

    /** A refusal is a security decision that kept the command from starting; a failed command is not a refusal. */
    private fun refusalOf(outcome: Outcome<com.example.domain.core.tools.ToolOutput, ToolFailure>): String? =
        when (outcome) {
            is Outcome.Error -> when (val failure = outcome.failure) {
                is ToolFailure.SecurityDenied -> "${failure.ruleName}: ${failure.message}"
                is ToolFailure.CapabilityUnavailable -> failure.message
                else -> null
            }
            else -> null
        }

    suspend fun dismiss(pending: Pending) {
        gate.reject(pending.approvalId, userId())
    }

    /** Live state of one of this terminal's runs (null when unknown). */
    suspend fun status(runId: String): RunView? = runner?.status(runId)?.let { it.toRunView() }

    /** Why the last command was refused BEFORE anything ran (security decision, missing or untrusted runner); null otherwise. */
    fun lastRefusal(): String? = refusal

    /**
     * Stops a running command's whole process tree; true once the runner confirmed it is dead.
     * A cancel can arrive moments before the runner has registered the run the approval announced;
     * it is then retried until the run appears (bounded), so the command is never left to start
     * after the user stopped it.
     */
    suspend fun cancel(runId: String): Boolean {
        val runner = runner ?: return false
        val deadline = System.currentTimeMillis() + CANCEL_WAIT_FOR_RUN_MS
        while (true) {
            if (runner.cancel(runId)) return true
            if (runner.status(runId) != null || System.currentTimeMillis() >= deadline) return false
            kotlinx.coroutines.delay(CANCEL_POLL_MS)
        }
    }

    suspend fun close() {
        val old = sessionKey
        sessionKey = newSessionKey()
        closeSandbox(old)
    }

    private suspend fun execute(
        executionId: String,
        tool: String,
        arguments: Map<String, Any?>,
        projectId: Long,
        workspaceId: String,
        token: String?
    ) = toolchain.executeTool(
        executionId = executionId,
        principalId = userId(),
        principalType = PrincipalType.USER,
        toolName = tool,
        arguments = arguments,
        projectId = projectId,
        workspaceId = workspaceId,
        approvalTokenId = token,
        sandboxSessionKey = sessionKey,
        // The terminal shows the run's limits in its run card; the log stays the command's own text.
        runFooter = false
    )

    private fun describe(outcome: Outcome<com.example.domain.core.tools.ToolOutput, ToolFailure>): String = when (outcome) {
        is Outcome.Success -> outcome.value.content.replace(AGENT_APPLY_HINT, "لتطبيقها اكتب: $APPLY")
        is Outcome.Error -> "! " + when (val failure = outcome.failure) {
            is ToolFailure.SecurityDenied -> failure.message
            is ToolFailure.CapabilityUnavailable -> failure.message
            is ToolFailure.InternalExecutionError -> failure.message
            else -> outcome.diagnosticMessage.ifBlank { failure.toString() }
        }
        is Outcome.Degraded -> "! " + outcome.diagnosticMessage
    }

    private fun newSessionKey() = "terminal_" + UUID.randomUUID()

    companion object {
        private const val CANCEL_WAIT_FOR_RUN_MS = 5_000L
        private const val CANCEL_POLL_MS = 100L
        const val APPLY = ":apply "
        const val AGENT_APPLY_HINT = "لتطبيقها استدعِ apply_run_outputs مع run_id="
    }
}

/** The runner port's status of one run as the surfaces read it. */
fun IsolatedExecutionRunnerPort.RunnerStatus.toRunView(): SandboxTerminalService.RunView = SandboxTerminalService.RunView(
    runId, phase, startedAtEpochMs, completedAtEpochMs, exitCode, outputFiles,
    runnerId, backend, evidence, limitHits, failureCause, reason
)
