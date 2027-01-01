package com.example.application.governed

import com.example.domain.core.Outcome
import com.example.domain.core.security.sandbox.SandboxTransferPolicy
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerEvent
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunState
import com.example.infrastructure.tools.ApplyException
import com.example.infrastructure.tools.SandboxPlanBuilder
import com.example.infrastructure.tools.LineDiff
import com.example.infrastructure.tools.RestoreState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A5 lifecycle, cancellation, reconnect, and A3 output quarantine with fault injection. */
class SandboxLifecycleAndStagingTest {

    private fun request(f: SandboxFixture, binding: String? = null, runId: String? = null) =
        IsolatedExecutionRunnerPort.RunnerRequest(
            runKind = IsolatedExecutionRunnerPort.RunKind.RUN, workspaceId = "ws", projectId = 1L, taskId = "",
            executionId = "e", inputFiles = emptyList(), entryFile = "", environmentSpec = "python",
            timeoutMs = 30_000L, requestedBy = "agent", code = "print('CANARY-7731')", approvedBinding = binding, runId = runId
        )

    private fun ready(f: SandboxFixture, prepared: SandboxPlanBuilder.Preparation) = prepared as SandboxPlanBuilder.Preparation.Ready

    // ---- A5: lifecycle ----

    @Test
    fun `the runner refuses a submission without the approved binding or with another run id or runner`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val prepared = ready(f, f.planner.prepare(com.example.infrastructure.tools.SandboxRunSpec.of(request(f)), 1L)).prepared
        for (bad in listOf(null, "other")) {
            assertTrue(f.runner.submit(request(f, bad)) is IsolatedExecutionRunnerPort.RunnerSubmission.Refused)
        }
        assertTrue(f.runner.submit(request(f, prepared.plan.binding, prepared.plan.runId).copy(runnerId = "runner-2")) is IsolatedExecutionRunnerPort.RunnerSubmission.Refused)
        assertTrue(f.runner.submit(request(f, prepared.plan.binding, prepared.plan.runId).copy(runnerPolicyDigest = "0".repeat(64))) is IsolatedExecutionRunnerPort.RunnerSubmission.Refused)
        assertTrue(f.wire.commands.isEmpty())
    }

    @Test
    fun `the run id sent to the runner is the approved plan's run id and a second submission under it is refused`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val prepared = ready(f, f.planner.prepare(com.example.infrastructure.tools.SandboxRunSpec.of(request(f)), 1L)).prepared
        val accepted = f.runner.submit(request(f, prepared.plan.binding, prepared.plan.runId)) as IsolatedExecutionRunnerPort.RunnerSubmission.Accepted
        assertEquals(prepared.plan.runId, accepted.runId)
        withTimeout(5_000) { f.runner.events(accepted.runId).toList().last() }
        assertEquals(prepared.plan.runId, f.wire.commands.single().getString("run_id"))
        assertTrue(f.runner.submit(request(f, prepared.plan.binding, prepared.plan.runId)) is IsolatedExecutionRunnerPort.RunnerSubmission.Refused)
        assertEquals(1, f.wire.commands.size)
    }

    @Test
    fun `collecting events twice runs once, the state machine ends where the runner said, and audit lines carry no code`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val prepared = ready(f, f.planner.prepare(com.example.infrastructure.tools.SandboxRunSpec.of(request(f)), 1L)).prepared
        val id = (f.runner.submit(request(f, prepared.plan.binding, prepared.plan.runId)) as IsolatedExecutionRunnerPort.RunnerSubmission.Accepted).runId
        withTimeout(5_000) {
            repeat(2) { assertTrue(f.runner.events(id).toList().last() is RunnerEvent.Completed) }
        }
        assertEquals(1, f.wire.commands.size)
        assertEquals("COMPLETED", f.runner.status(id)!!.phase)
        assertFalse(f.runner.cancel(id))
        assertTrue(f.auditLines.isNotEmpty())
        assertFalse(f.auditLines.any { "CANARY" in it })
        assertFalse(f.auditLines.any { "print(" in it })
    }

    @Test
    fun `legal state transitions only`() {
        fun goes(from: RunState, event: RunnerEvent): RunState? = from.after(event)
        assertEquals(RunState.RUNNING, goes(RunState.SUBMITTED, RunnerEvent.StatusUpdate("r", "RUNNING")))
        assertEquals(RunState.COMPLETED, goes(RunState.RUNNING, RunnerEvent.Completed("r", 0, emptyList(), 1)))
        assertEquals(RunState.FAILED, goes(RunState.RUNNING, RunnerEvent.Failed("r", 1, "x")))
        assertEquals(RunState.CANCEL_REQUESTED, goes(RunState.RUNNING, RunnerEvent.CancelRequested("r")))
        assertEquals(RunState.CANCELLED, goes(RunState.CANCEL_REQUESTED, RunnerEvent.Cancelled("r")))
        assertEquals(RunState.FAILED, goes(RunState.CANCEL_REQUESTED, RunnerEvent.Failed("r", null, "unconfirmed")))
        assertEquals(RunState.TIMED_OUT, goes(RunState.RUNNING, RunnerEvent.TimedOut("r", 1)))
        assertNull("a completed run cannot be cancelled afterwards", goes(RunState.COMPLETED, RunnerEvent.Cancelled("r")))
        assertNull("a cancelled run cannot complete", goes(RunState.CANCELLED, RunnerEvent.Completed("r", 0, emptyList(), 1)))
        assertNull("a failed run cannot be revived", goes(RunState.FAILED, RunnerEvent.StatusUpdate("r", "RUNNING")))
        assertNull("a cancel request on a terminal run is ignored", goes(RunState.TIMED_OUT, RunnerEvent.CancelRequested("r")))
    }

    @Test
    fun `cancel requests cancellation and announces CANCELLED only after the runner confirmed the tree is dead`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val prepared = ready(f, f.planner.prepare(com.example.infrastructure.tools.SandboxRunSpec.of(request(f)), 1L)).prepared
        f.wire.hold = CompletableDeferred()
        f.wire.reason = "CANCELLED"
        val id = (f.runner.submit(request(f, prepared.plan.binding, prepared.plan.runId)) as IsolatedExecutionRunnerPort.RunnerSubmission.Accepted).runId
        withTimeout(5_000) { while (f.wire.commands.isEmpty()) delay(5) }
        val deletesBefore = f.wire.deletes.size
        assertTrue(f.runner.cancel(id))
        assertFalse(f.runner.cancel(id))
        assertEquals(listOf(200), f.wire.deletes.drop(deletesBefore).toList())
        f.wire.hold!!.complete(Unit)
        val events = withTimeout(5_000) { f.runner.events(id).toList() }
        assertEquals(1, events.count { it is RunnerEvent.CancelRequested })
        assertEquals(1, events.count { it is RunnerEvent.Cancelled || it is RunnerEvent.Completed })
        assertTrue(events.indexOfFirst { it is RunnerEvent.CancelRequested } < events.indexOfFirst { it is RunnerEvent.Cancelled })
        assertEquals("CANCELLED", f.runner.status(id)!!.phase)
    }

    @Test
    fun `when the runner cannot confirm the tree is dead the run ends FAILED, never CANCELLED`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val prepared = ready(f, f.planner.prepare(com.example.infrastructure.tools.SandboxRunSpec.of(request(f)), 1L)).prepared
        f.wire.hold = CompletableDeferred()
        f.wire.deleteStatus = 409
        val id = (f.runner.submit(request(f, prepared.plan.binding, prepared.plan.runId)) as IsolatedExecutionRunnerPort.RunnerSubmission.Accepted).runId
        withTimeout(5_000) { while (f.wire.commands.isEmpty()) delay(5) }
        val cancel = f.runner.cancel(id)
        assertTrue(cancel)
        val events = withTimeout(15_000) { f.runner.events(id).toList() }
        assertTrue(events.none { it is RunnerEvent.Cancelled })
        assertTrue(events.last() is RunnerEvent.Failed)
        assertEquals("FAILED", f.runner.status(id)!!.phase)
        assertTrue((events.last() as RunnerEvent.Failed).message.contains("لم يُؤكَّد"))
        f.wire.hold!!.complete(Unit)
        Unit
    }

    @Test
    fun `a dropped connection resumes from the runner's record and never re-sends the command`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.wire.dropCallNumber = 1
        f.wire.statusAfterDrop = "COMPLETED"
        val prepared = ready(f, f.planner.prepare(com.example.infrastructure.tools.SandboxRunSpec.of(request(f)), 1L)).prepared
        val id = (f.runner.submit(request(f, prepared.plan.binding, prepared.plan.runId)) as IsolatedExecutionRunnerPort.RunnerSubmission.Accepted).runId
        val events = withTimeout(5_000) { f.runner.events(id).toList() }
        assertTrue(events.last().toString(), events.last() is RunnerEvent.Completed)
        assertEquals(1, f.wire.commands.size)
        assertEquals("COMPLETED", f.runner.status(id)!!.phase)
    }

    @Test
    fun `a dropped connection for a run the runner never started ends FAILED and is not re-sent`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.wire.dropCallNumber = 1
        f.wire.statusAfterDrop = "UNKNOWN"
        f.wire.finishedBeforeDrop = false
        val prepared = ready(f, f.planner.prepare(com.example.infrastructure.tools.SandboxRunSpec.of(request(f)), 1L)).prepared
        val id = (f.runner.submit(request(f, prepared.plan.binding, prepared.plan.runId)) as IsolatedExecutionRunnerPort.RunnerSubmission.Accepted).runId
        val events = withTimeout(5_000) { f.runner.events(id).toList() }
        val last = events.last()
        assertTrue(last is RunnerEvent.Failed && last.message.contains("لم يبدأ"))
        assertEquals(1, f.wire.commands.size)
    }

    @Test
    fun `a duplicate run id at the server is reported, not retried`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val prepared = ready(f, f.planner.prepare(com.example.infrastructure.tools.SandboxRunSpec.of(request(f)), 1L)).prepared
        f.wire.duplicateRunIds += prepared.plan.runId
        val id = (f.runner.submit(request(f, prepared.plan.binding, prepared.plan.runId)) as IsolatedExecutionRunnerPort.RunnerSubmission.Accepted).runId
        val events = withTimeout(5_000) { f.runner.events(id).toList() }
        assertTrue(events.last() is RunnerEvent.Failed)
        assertEquals(1, f.wire.commands.size)
    }

    // ---- A3: outputs ----

    private suspend fun runProducing(f: SandboxFixture, vararg outputs: org.json.JSONObject): String {
        f.wire.outputs = JSONArray().apply { outputs.forEach { put(it) } }
        val result = f.approveAndRun("run_code", python("print(1)", "a.py")) as Outcome.Success
        return Regex("run_id=(run_[0-9a-f-]+)").find(result.value.content)!!.groupValues[1]
    }

    @Test
    fun `outputs stay in quarantine until approved, hostile paths and sensitive files never enter it`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("a.py", "old")
        val id = runProducing(f, outputJson("a.py", "new"), outputJson("b.txt", "made"), outputJson("../evil", "x"), outputJson(".env", "x"),
            outputJson("link.txt", "x").put("sha256", "0"), outputJson("big.txt", "x".repeat(SandboxTransferPolicy.MAX_FILE_BYTES + 1)))
        assertEquals(listOf("a.py", "b.txt"), f.staging.get(id)!!.files.map { it.path })
        assertEquals(4, f.staging.get(id)!!.rejected.size)
        assertEquals("old", (f.storage.readFile(1L, "a.py") as Outcome.Success).value)
        assertFalse(f.storage.fileExists(1L, "b.txt"))

        assertTrue(f.approveAndRun("apply_run_outputs", mapOf("run_id" to id), "apply") is Outcome.Success)
        assertEquals("new", (f.storage.readFile(1L, "a.py") as Outcome.Success).value)
        assertEquals("made", (f.storage.readFile(1L, "b.txt") as Outcome.Success).value)
    }

    @Test
    fun `the apply prompt shows the diff and binds to the workspace, project and principal`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("a.py", "def add(a, b):\n    return a - b\n")
        val id = runProducing(f, outputJson("a.py", "def add(a, b):\n    return a + b\n"))
        f.call("apply_run_outputs", mapOf("run_id" to id), "apply")
        val prompt = f.gate.pendingApprovals().single().prompt
        assertTrue(prompt, prompt.contains("-     return a - b") && prompt.contains("+     return a + b"))
        val approval = f.gate.pendingApprovals().single()
        f.gate.approve(approval.approvalId, "user")
        // The same token cannot apply the run to another workspace, project or principal.
        assertTrue(f.call("apply_run_outputs", mapOf("run_id" to id), "apply", approval.approvalId, workspaceId = "ws-2") is Outcome.Error)
        assertTrue(f.call("apply_run_outputs", mapOf("run_id" to id), "apply", approval.approvalId, projectId = 2L) is Outcome.Error)
        assertTrue(f.call("apply_run_outputs", mapOf("run_id" to id), "apply", approval.approvalId, principalId = "other") is Outcome.Error)
        assertEquals("def add(a, b):\n    return a - b\n", f.storage.content(1L, "a.py"))
        // Another workspace cannot even see the run.
        assertTrue(f.staging.refusalReason(id, 1L, "ws-2")!!.startsWith("لا توجد ملفات محجورة"))
        assertTrue(f.call("apply_run_outputs", mapOf("run_id" to id), "apply", approval.approvalId) is Outcome.Success)
        assertEquals("def add(a, b):\n    return a + b\n", f.storage.content(1L, "a.py"))
    }

    @Test
    fun `outputs never overwrite a file that changed or was not sent, and deletions are never applied`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("a.py", "old")
        f.write("unsent.txt", "keep")
        f.write("gone.txt", "keep me")
        val changed = runProducing(f, outputJson("a.py", "new"))
        f.write("a.py", "edited meanwhile")
        assertTrue(f.call("apply_run_outputs", mapOf("run_id" to changed), "x") is Outcome.Error)
        val unsent = runProducing(f, outputJson("unsent.txt", "overwritten"))
        assertTrue(f.call("apply_run_outputs", mapOf("run_id" to unsent), "y") is Outcome.Error)
        assertEquals("keep", f.storage.content(1L, "unsent.txt"))
        assertEquals("keep me", f.storage.content(1L, "gone.txt"))
    }

    @Test
    fun `a write failure rolls the earlier files back and verifies every restore`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("a.py", "old-a")
        f.write("b.py", "old-b")
        f.write("c.py", "old-c")
        f.staging.stage("run-fault", 1L, "ws", "agent", JSONArray().apply {
            put(outputJson("a.py", "new-a")); put(outputJson("b.py", "new-b")); put(outputJson("c.py", "new-c"))
        }, mapOf("a.py" to sha("old-a"), "b.py" to sha("old-b"), "c.py" to sha("old-c")))
        f.storage.failWriteOn = "c.py"
        f.storage.resetCounters()
        val outcome = f.staging.apply("run-fault", 1L, "ws", "agent", plannedBinding(f, "run-fault"))
        assertTrue(outcome.isFailure)
        val e = outcome.exceptionOrNull() as ApplyException
        assertEquals(RestoreState.Restored, e.restoreState)
        assertTrue(e.message!!.contains("أُعيدت الملفات كما كانت"))
        assertEquals("old-a", f.storage.content(1L, "a.py"))
        assertEquals("old-b", f.storage.content(1L, "b.py"))
        assertEquals("old-c", f.storage.content(1L, "c.py"))
        assertTrue(f.auditLines.any { it.contains("ROLLBACK_STEP") && it.contains("restored=true") })
    }

    @Test
    fun `a restore that fails is reported as a partial restore with the file, never as success`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("a.py", "old-a")
        f.staging.stage("run-restore", 1L, "ws", "agent", JSONArray().apply {
            put(outputJson("a.py", "new-a")); put(outputJson("b.py", "new-b")); put(outputJson("c.py", "new-c"))
        }, mapOf("a.py" to sha("old-a")))
        f.storage.failWriteOn = "c.py"
        // The rollback of a.py (restore old-a) is the second write to a.py: fail it.
        f.storage.failSecondWriteOn = "a.py"
        f.storage.resetCounters()
        val outcome = f.staging.apply("run-restore", 1L, "ws", "agent", plannedBinding(f, "run-restore"))
        val e = outcome.exceptionOrNull() as ApplyException
        assertTrue(e.message!!, e.message!!.contains("تعذّرت استعادة"))
        assertEquals(RestoreState.Partial::class.java, e.restoreState.javaClass)
        val partial = e.restoreState as RestoreState.Partial
        assertEquals(listOf("a.py"), partial.failures.map { it.path })
        assertTrue(f.auditLines.any { it.contains("ROLLBACK_DONE") && it.contains("restored=false") })
    }

    @Test
    fun `a failed delete during rollback of a new file is reported as partial`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("a.py", "old-a")
        f.staging.stage("run-del", 1L, "ws", "agent", JSONArray().apply {
            put(outputJson("new.txt", "n")); put(outputJson("a.py", "new-a"))
        }, mapOf("a.py" to sha("old-a")))
        f.storage.failWriteOn = "a.py"
        f.storage.failDeleteOn = "new.txt"
        f.storage.resetCounters()
        val e = f.staging.apply("run-del", 1L, "ws", "agent", plannedBinding(f, "run-del")).exceptionOrNull() as ApplyException
        assertTrue(e.restoreState is RestoreState.Partial)
        assertEquals(listOf("new.txt"), (e.restoreState as RestoreState.Partial).failures.map { it.path })
        assertEquals("n", f.storage.content(1L, "new.txt"))
    }

    @Test
    fun `a read failure while planning the apply refuses it before any write`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("a.py", "old-a")
        f.staging.stage("run-read", 1L, "ws", "agent", JSONArray().apply { put(outputJson("a.py", "new-a")) }, mapOf("a.py" to sha("old-a")))
        f.storage.failReadOn = "a.py"
        val plan = f.staging.plan("run-read", 1L) as com.example.domain.core.security.sandbox.SandboxPlanResult.Refused
        assertTrue(plan.reason.contains("a.py"))
        val before = f.storage.writeCount
        val outcome = f.staging.apply("run-read", 1L, "ws", "agent", "binding")
        assertTrue(outcome.isFailure)
        assertEquals(RestoreState.NotNeeded, (outcome.exceptionOrNull() as ApplyException).restoreState)
        assertEquals(before, f.storage.writeCount)
        assertEquals("old-a", f.storage.content(1L, "a.py"))
    }

    @Test
    fun `a hard-linked destination is never replaced`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("a.py", "old-a")
        f.staging.stage("run-hard", 1L, "ws", "agent", JSONArray().apply { put(outputJson("a.py", "new-a")) }, mapOf("a.py" to sha("old-a")))
        f.storage.hardLinks += "a.py"
        assertTrue((f.staging.plan("run-hard", 1L) as com.example.domain.core.security.sandbox.SandboxPlanResult.Refused).reason.contains("مرتبط"))
        assertEquals("old-a", f.storage.content(1L, "a.py"))
    }

    @Test
    fun `line diff is bounded and unified`() {
        val diff = LineDiff.unified("a\nb\nc\n", "a\nB\nc\n", "f.txt")
        assertTrue(diff.startsWith("--- a/f.txt\n+++ b/f.txt\n"))
        assertTrue(diff.contains("- b") && diff.contains("+ B"))
        assertEquals("", LineDiff.unified("same\n", "same\n", "x"))
        assertTrue(LineDiff.unified("x\n".repeat(4000), "y\n".repeat(4000), "big").contains("تغيير كبير"))
    }

    private suspend fun plannedBinding(f: SandboxFixture, runId: String): String =
        (f.staging.plan(runId, 1L) as com.example.domain.core.security.sandbox.SandboxPlanResult.Ready).plan.binding

    private fun sha(text: String) = SandboxTransferPolicy.sha256(text)
}
