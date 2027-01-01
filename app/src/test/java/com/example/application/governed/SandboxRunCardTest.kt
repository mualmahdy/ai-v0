package com.example.application.governed

import com.example.domain.core.Outcome
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.FailureCause
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunKind
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerEvent
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerRequest
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunState
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerStatus
import com.example.infrastructure.tools.McpSandboxRunnerAdapter
import com.example.infrastructure.tools.SandboxPlanBuilder
import com.example.infrastructure.tools.SandboxRunSpec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Remediation §9 — the run UI is bound to runtime state, nothing else. The card is derived from the
 * runner port's status of ONE run id, the trust check and the toolchain's refusal text; a surface
 * cannot show a limit as verified unless the runner verified it on that run, and a cancel can only
 * ever reach the run the card shows.
 */
class SandboxRunCardTest {

    private fun view(state: RunState, runnerId: String? = "runner-1", cause: FailureCause? = null, reason: String? = null,
                     evidence: List<IsolatedExecutionRunnerPort.LimitEvidence> = emptyList()) = SandboxTerminalService.RunView(
        "run-1", state.name, 1_000L, if (state.isTerminal) 2_000L else null, null, emptyList(),
        runnerId, "bubblewrap", evidence, emptyList(), cause, reason
    )

    private fun evidence(limit: String, state: String, requested: String? = null, verified: String? = null) =
        IsolatedExecutionRunnerPort.LimitEvidence(limit, state, "mechanism:$limit", requested, null, verified)

    // ---- phase -----------------------------------------------------------------------------------------

    @Test
    fun `every run state maps to its own card phase and only a live run can be cancelled`() {
        val expected = mapOf(
            RunState.SUBMITTED to SandboxRunCard.Phase.SUBMITTED, RunState.RUNNING to SandboxRunCard.Phase.RUNNING,
            RunState.CANCEL_REQUESTED to SandboxRunCard.Phase.CANCELLING, RunState.COMPLETED to SandboxRunCard.Phase.FINISHED,
            RunState.FAILED to SandboxRunCard.Phase.FAILED, RunState.TIMED_OUT to SandboxRunCard.Phase.TIMED_OUT,
            RunState.CANCELLED to SandboxRunCard.Phase.CANCELLED
        )
        for (state in RunState.values()) {
            val card = SandboxRunCards.of(view(state), null, SandboxRunCard.Trust.VERIFIED, null, waitingForApproval = false)
            assertEquals(state.name, expected.getValue(state), card.phase)
            assertEquals("$state: canCancel", state == RunState.SUBMITTED || state == RunState.RUNNING, card.phase.canCancel)
            assertEquals(state.name, state.isTerminal, card.phase.isTerminal)
            assertEquals("run-1", card.runId)
        }
        val waiting = SandboxRunCards.of(null, null, SandboxRunCard.Trust.VERIFIED, null, waitingForApproval = true, pendingRunId = "run-9")
        assertEquals(SandboxRunCard.Phase.WAITING_APPROVAL, waiting.phase)
        assertEquals("run-9", waiting.runId)
        assertFalse(waiting.phase.canCancel)
        assertFalse(waiting.phase.isTerminal)
        val refused = SandboxRunCards.of(null, null, SandboxRunCard.Trust.NO_RUNNER, null, waitingForApproval = false, refusal = "SANDBOX_RUNNER_UNTRUSTED: …")
        assertEquals(SandboxRunCard.Phase.REFUSED, refused.phase)
        assertEquals("SANDBOX_RUNNER_UNTRUSTED: …", refused.reason)
        assertFalse(refused.phase.canCancel)
        assertEquals(SandboxRunCard.Phase.UNKNOWN, SandboxRunCards.of(null, null, SandboxRunCard.Trust.UNKNOWN, null, waitingForApproval = false).phase)
        // An unknown phase name from a runner is shown as unknown, never guessed.
        val odd = SandboxTerminalService.RunView("run-1", "PAUSED", 1L, null, null, emptyList())
        assertEquals(SandboxRunCard.Phase.UNKNOWN, SandboxRunCards.of(odd, null, SandboxRunCard.Trust.VERIFIED, null, waitingForApproval = false).phase)
    }

    // ---- runner type and trust ------------------------------------------------------------------------

    @Test
    fun `the runner type is external only when a runner executed the run or is verified right now`() {
        val fromRun = SandboxRunCards.of(view(RunState.RUNNING), null, SandboxRunCard.Trust.VERIFIED, null, waitingForApproval = false)
        assertEquals(SandboxRunCards.EXTERNAL, fromRun.runnerType)
        assertEquals("runner-1", fromRun.runnerId)
        assertEquals("bubblewrap", fromRun.backend)
        val runner = com.example.domain.core.security.sandbox.SandboxRunnerDescriptor(
            "runner-2", "3.0", 2, "bubblewrap", "0.13.1", "d", emptyMap(), "none", true, emptyList(), emptyMap(),
            30_000L, 1L, 1L, 1, 1L, 1L, 200, emptyMap()
        )
        val waiting = SandboxRunCards.of(null, runner, SandboxRunCard.Trust.VERIFIED, null, waitingForApproval = true)
        assertEquals(SandboxRunCards.EXTERNAL, waiting.runnerType)
        assertEquals("bubblewrap 0.13.1", waiting.backend)
        val none = SandboxRunCards.of(null, null, SandboxRunCard.Trust.NO_RUNNER, null, waitingForApproval = false, refusal = "لا يوجد مشغّل")
        assertEquals(SandboxRunCards.UNAVAILABLE, none.runnerType)
        assertNull(none.runnerId)
        assertNull(none.backend)
        val rejected = SandboxRunCards.of(view(RunState.FAILED), runner, SandboxRunCard.Trust.REJECTED, "تغيّرت سياسة المشغّل", waitingForApproval = false)
        assertEquals(SandboxRunCard.Trust.REJECTED, rejected.trust)
        assertEquals("المشغّل غير موثوق: تغيّرت سياسة المشغّل", SandboxRunCards.problem(rejected))
    }

    // ---- limits: requested against verified ------------------------------------------------------------

    @Test
    fun `a limit is shown as verified only when the runner verified it on this run and missing evidence is shown as missing`() {
        val card = SandboxRunCards.of(
            view(RunState.COMPLETED, evidence = listOf(evidence("cpu", "verified", "200%", "37%"), evidence("wall_clock", "configured", "30000"),
                evidence("tree_memory", "unavailable", "1073741824"), evidence("extra", "verified", "x", "y"))),
            null, SandboxRunCard.Trust.VERIFIED, null, waitingForApproval = false
        )
        val byName = card.limits.associateBy { it.limit }
        assertEquals(SandboxRunCards.VERIFIED, byName.getValue("cpu").state)
        assertEquals("200%", byName.getValue("cpu").requested)
        assertEquals("37%", byName.getValue("cpu").verified)
        assertEquals("مُؤكَّد", SandboxRunCards.limitVerdict(byName.getValue("cpu")))
        assertEquals("مُهيأ (لم يُختبر في هذا التشغيل)", SandboxRunCards.limitVerdict(byName.getValue("wall_clock")))
        assertEquals("غير متاح", SandboxRunCards.limitVerdict(byName.getValue("tree_memory")))
        // Required limits the runner said nothing about are listed, as unavailable — never dropped.
        assertEquals("unavailable", byName.getValue("processes").state)
        assertNull(byName.getValue("processes").mechanism)
        assertEquals(com.example.domain.core.security.sandbox.SandboxProtocol.REQUIRED_ENFORCEMENT.size + 1, card.limits.size)
        assertFalse(card.limitsComplete)
        // Every required limit reported: complete.
        val complete = SandboxRunCards.of(
            view(RunState.COMPLETED, evidence = com.example.domain.core.security.sandbox.SandboxProtocol.REQUIRED_ENFORCEMENT.map { evidence(it, "verified") }),
            null, SandboxRunCard.Trust.VERIFIED, null, waitingForApproval = false
        )
        assertTrue(complete.limitsComplete)
        // The text a chat result carries: state plus every limit's verdict.
        val summary = SandboxRunCards.summary(card)
        assertTrue(summary, summary.contains("external-sandbox-runner (bubblewrap)") && summary.contains("FINISHED"))
        assertTrue(summary, summary.contains("cpu: ✓ (37%)") && summary.contains("wall_clock: مُهيأ (لم يُختبر في هذا التشغيل) (30000)"))
        assertTrue(summary, summary.contains("tree_memory: غير متاح (1073741824)"))
        val silent = SandboxRunCards.of(view(RunState.COMPLETED), null, SandboxRunCard.Trust.VERIFIED, null, waitingForApproval = false)
        assertTrue(silent.limits.all { it.state == "unavailable" })
        assertTrue(SandboxRunCards.summary(silent).contains("لم يبلغ المشغّل عن أي دليل"))
    }

    @Test
    fun `the problem line names a lost connection, a runner refusal, an unconfirmed cancel or a refusal before execution`() {
        val lost = SandboxRunCards.of(view(RunState.FAILED, cause = FailureCause.CONNECTION_LOST, reason = "انقطع الاتصال بالمشغّل"), null,
            SandboxRunCard.Trust.VERIFIED, null, waitingForApproval = false)
        assertEquals("انقطع الاتصال بالمشغّل: انقطع الاتصال بالمشغّل", SandboxRunCards.problem(lost))
        assertEquals(FailureCause.CONNECTION_LOST, lost.failureCause)
        val runnerRefused = SandboxRunCards.of(view(RunState.FAILED, cause = FailureCause.RUNNER_REFUSED, reason = "SANDBOX_FAILED: sandbox-gate:seccomp"), null,
            SandboxRunCard.Trust.VERIFIED, null, waitingForApproval = false)
        assertEquals("رفض المشغّل التنفيذ: SANDBOX_FAILED: sandbox-gate:seccomp", SandboxRunCards.problem(runnerRefused))
        val unconfirmed = SandboxRunCards.of(view(RunState.FAILED, cause = FailureCause.CANCEL_UNCONFIRMED, reason = "إغلاق الجلسة: 409"), null,
            SandboxRunCard.Trust.VERIFIED, null, waitingForApproval = false)
        assertEquals("لم يُؤكَّد توقف العمليات: إغلاق الجلسة: 409", SandboxRunCards.problem(unconfirmed))
        val noRunner = SandboxRunCards.of(null, null, SandboxRunCard.Trust.NO_RUNNER, null, waitingForApproval = false)
        assertEquals("لا يوجد مشغّل معزول موثوق", SandboxRunCards.problem(noRunner))
        assertEquals("انتهت مهلة التشغيل", SandboxRunCards.problem(SandboxRunCards.of(view(RunState.TIMED_OUT), null, SandboxRunCard.Trust.VERIFIED, null, waitingForApproval = false)))
        assertNull(SandboxRunCards.problem(SandboxRunCards.of(view(RunState.COMPLETED), null, SandboxRunCard.Trust.VERIFIED, null, waitingForApproval = false)))
        // A plain command failure is the command's own business, shown by its message, not as a runner problem.
        assertNull(SandboxRunCards.problem(SandboxRunCards.of(view(RunState.FAILED, cause = FailureCause.COMMAND, reason = "exit 1"), null, SandboxRunCard.Trust.VERIFIED, null, waitingForApproval = false)))
    }

    // ---- the adapter fills the card from what the runner actually said ---------------------------------

    private fun request(command: String) = RunnerRequest(
        runKind = RunKind.RUN, workspaceId = "ws", projectId = 1L, taskId = "", executionId = "e",
        inputFiles = emptyList(), entryFile = "", environmentSpec = "sh", timeoutMs = 30_000L, requestedBy = "agent",
        command = command, requiredEnforcement = com.example.domain.core.security.sandbox.SandboxProtocol.REQUIRED_ENFORCEMENT.toList()
    )

    /** Submits through the adapter as the tool chain does: the plan's binding and run id. */
    private suspend fun submit(f: SandboxFixture, command: String): Pair<String, IsolatedExecutionRunnerPort.RunnerSubmission> {
        val prepared = f.planner.prepare(SandboxRunSpec.of(request(command)), 1L) as SandboxPlanBuilder.Preparation.Ready
        val plan = prepared.prepared.plan
        return plan.runId to f.runner.submit(
            request(command).copy(approvedBinding = plan.binding, runId = plan.runId, runnerId = plan.runnerId, runnerPolicyDigest = plan.runnerPolicyDigest)
        )
    }

    private suspend fun terminal(f: SandboxFixture, runId: String): RunnerEvent =
        withTimeout(10_000L) { f.runner.events(runId).first { it is RunnerEvent.Completed || it is RunnerEvent.Failed || it is RunnerEvent.TimedOut || it is RunnerEvent.Cancelled } }

    private val evidenceJson = JSONObject()
        .put("cpu", JSONObject().put("mechanism", "cgroup-v2:cpu.max").put("requested", "200%").put("configured", "200000 100000").put("verified", "9%").put("state", "verified"))
        .put("tree_memory", JSONObject().put("mechanism", "cgroup-v2:memory.max").put("requested", 1073741824).put("configured", 1073741824).put("state", "configured"))
        .put("wall_clock", JSONObject().put("mechanism", "timer+kill-pidns-init").put("requestedMs", 30000).put("wallMs", 1200).put("state", "configured"))

    @Test
    fun `the adapter parses the runner's evidence and a finished run's status carries it`() {
        val parsed = McpSandboxRunnerAdapter.evidenceOf(evidenceJson).associateBy { it.limit }
        assertEquals("9%", parsed.getValue("cpu").verified)
        assertEquals("200%", parsed.getValue("cpu").requested)
        assertEquals("1073741824", parsed.getValue("tree_memory").requested)
        assertEquals("30000", parsed.getValue("wall_clock").requested)
        assertNull("the wall time of a run that finished in time is not a timeout proof", parsed.getValue("wall_clock").verified)
        assertEquals("configured", parsed.getValue("wall_clock").state)
        assertTrue(McpSandboxRunnerAdapter.evidenceOf(null).isEmpty())
        // An entry without an object is skipped, not invented.
        assertTrue(McpSandboxRunnerAdapter.evidenceOf(JSONObject().put("cpu", JSONObject.NULL)).isEmpty())
    }

    @Test
    fun `a completed run's status carries the runner identity and its per-limit evidence`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.wire.evidence = evidenceJson
        val (runId, submission) = submit(f, "echo done")
        assertTrue(submission is IsolatedExecutionRunnerPort.RunnerSubmission.Accepted)
        assertTrue(terminal(f, runId) is RunnerEvent.Completed)
        val status = checkNotNull(f.runner.status(runId))
        assertEquals("COMPLETED", status.phase)
        assertEquals("runner-1", status.runnerId)
        assertEquals("bubblewrap 0.13.1", status.backend)
        assertEquals(listOf("cpu", "tree_memory", "wall_clock"), status.evidence.map { it.limit })
        assertNull(status.failureCause)
        val card = SandboxRunCards.of(status.toRunView(), null, SandboxRunCard.Trust.VERIFIED, null, waitingForApproval = false)
        assertEquals(SandboxRunCard.Phase.FINISHED, card.phase)
        assertEquals("9%", card.limits.first { it.limit == "cpu" }.verified)
        assertFalse(card.limitsComplete)
    }

    @Test
    fun `a lost connection and a runner refusal are reported with their cause and the chat result carries the run facts`() = runBlocking {
        val lost = SandboxFixture()
        lost.trustRunner()
        lost.wire.dropCallNumber = 1
        lost.wire.finishedBeforeDrop = false
        lost.wire.statusAfterDrop = "UNKNOWN"
        val (lostId, _) = submit(lost, "echo lost")
        assertTrue(terminal(lost, lostId) is RunnerEvent.Failed)
        assertEquals(FailureCause.CONNECTION_LOST, lost.runner.status(lostId)?.failureCause)

        val refused = SandboxFixture()
        refused.trustRunner()
        refused.wire.refuseWith = "SANDBOX_FAILED: sandbox-gate:seccomp"
        refused.wire.evidence = evidenceJson
        val (refusedId, _) = submit(refused, "echo never")
        assertTrue(terminal(refused, refusedId) is RunnerEvent.Failed)
        val status = checkNotNull(refused.runner.status(refusedId))
        assertEquals(FailureCause.RUNNER_REFUSED, status.failureCause)
        assertEquals("SANDBOX_FAILED: sandbox-gate:seccomp", status.reason)
        assertEquals(SandboxRunCard.Phase.FAILED, SandboxRunCards.of(status.toRunView(), null, SandboxRunCard.Trust.VERIFIED, null, waitingForApproval = false).phase)

        // The chat's tool result (the agent path) ends with what the runner reported for THIS run.
        val ok = SandboxFixture()
        ok.trustRunner()
        ok.wire.evidence = evidenceJson
        val outcome = ok.approveAndRun("run_code", python("print(1)")) as Outcome.Success
        assertTrue(outcome.value.content, outcome.value.content.startsWith("42\n[exit code 0, 0.01s]\n\n"))
        assertTrue(outcome.value.content, outcome.value.content.contains("external-sandbox-runner (bubblewrap 0.13.1)") && outcome.value.content.contains("الحالة: FINISHED"))
        assertTrue(outcome.value.content, outcome.value.content.contains("cpu: ✓ (9%)") && outcome.value.content.contains("tree_memory: مُهيأ (لم يُختبر في هذا التشغيل) (1073741824)"))
        val failed = refused.approveAndRun("run_code", python("print(1)")) as Outcome.Error
        assertTrue(failed.diagnosticMessage, failed.diagnosticMessage.contains("SANDBOX_FAILED: sandbox-gate:seccomp"))
        assertTrue(failed.diagnosticMessage, failed.diagnosticMessage.contains("رفض المشغّل التنفيذ") && failed.diagnosticMessage.contains("الحالة: FAILED"))
        // A refused run has no evidence to show: the footer says so instead of inventing verdicts.
        assertTrue(failed.diagnosticMessage, failed.diagnosticMessage.contains("لم يبلغ المشغّل عن أي دليل"))
    }

    /** Delays the next `initialize` until released: a run whose session is not established yet. */
    private class SlowInitialize(private val inner: com.example.infrastructure.mcp.McpTransport) : com.example.infrastructure.mcp.McpTransport {
        val gate = CompletableDeferred<Unit>()
        val blocked = java.util.concurrent.CountDownLatch(1)

        override suspend fun send(method: String, body: String?, headers: Map<String, String>): com.example.infrastructure.mcp.McpHttpReply {
            if (body != null && runCatching { org.json.JSONObject(body).optString("method") }.getOrNull() == "initialize") {
                blocked.countDown()
                gate.await()
            }
            return inner.send(method, body, headers)
        }
    }

    @Test
    fun `a cancel before the runner session exists stops the run without sending anything and needs no confirmation`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        // A runner whose run sessions cannot complete their initialize (the plan's own sessions are separate).
        val slow = SlowInitialize(f.wire)
        val noFallback = object : IsolatedExecutionRunnerPort {
            override suspend fun submit(request: RunnerRequest) = IsolatedExecutionRunnerPort.RunnerSubmission.Refused("no fallback")
            override fun events(runId: String) = kotlinx.coroutines.flow.emptyFlow<RunnerEvent>()
            override suspend fun status(runId: String): RunnerStatus? = null
            override suspend fun cancel(runId: String) = false
        }
        val runner = McpSandboxRunnerAdapter(
            f.planner, f.staging, { com.example.infrastructure.mcp.McpSession(f.server.endpointUri, slow) }, noFallback,
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
        )
        val prepared = f.planner.prepare(SandboxRunSpec.of(request("echo never-sent")), 1L) as SandboxPlanBuilder.Preparation.Ready
        val plan = prepared.prepared.plan
        val submission = runner.submit(
            request("echo never-sent").copy(approvedBinding = plan.binding, runId = plan.runId, runnerId = plan.runnerId, runnerPolicyDigest = plan.runnerPolicyDigest)
        )
        val runId = plan.runId
        assertTrue(submission is IsolatedExecutionRunnerPort.RunnerSubmission.Accepted)
        assertTrue("the run never reached its initialize", slow.blocked.await(5, java.util.concurrent.TimeUnit.SECONDS))
        // The command has not been handed to the session: stopping the job is the whole cancel.
        assertTrue(runner.cancel(runId))
        assertTrue(withTimeout(10_000L) { runner.events(runId).first { it is RunnerEvent.Cancelled } } is RunnerEvent.Cancelled)
        assertEquals("CANCELLED", runner.status(runId)?.phase)
        assertNull(runner.status(runId)?.failureCause)
        assertTrue("nothing was sent to the runner", f.wire.commands.isEmpty())
        slow.gate.complete(Unit)
        Unit
    }

    @Test
    fun `cancel reaches exactly the run it was asked for - never a finished run, an unknown id or another live run`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val (first, _) = submit(f, "echo one")
        assertTrue(terminal(f, first) is RunnerEvent.Completed)
        f.wire.hold = CompletableDeferred()
        val (second, secondSubmission) = submit(f, "sleep 60")
        assertTrue(secondSubmission is IsolatedExecutionRunnerPort.RunnerSubmission.Accepted)
        assertNotNull(second)
        assertTrue(second != first)
        // A finished run and an unknown id: nothing to cancel, and the live run is untouched.
        assertFalse(f.runner.cancel(first))
        assertFalse(f.runner.cancel("run-does-not-exist"))
        // The runner's reply is the only proof of RUNNING; until then the run is honestly "sent".
        assertEquals("SUBMITTED", f.runner.status(second)?.phase)
        assertTrue(f.runner.cancel(second))
        assertTrue(terminal(f, second) is RunnerEvent.Cancelled)
        assertEquals("CANCELLED", f.runner.status(second)?.phase)
        assertEquals("CANCELLED", f.runner.status(second)?.reason)
        // The finished run's record is unchanged by the cancels.
        assertEquals("COMPLETED", f.runner.status(first)?.phase)
    }
}
