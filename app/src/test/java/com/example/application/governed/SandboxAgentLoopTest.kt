package com.example.application.governed

import com.example.domain.core.Outcome
import com.example.domain.core.execution.ExecutionScope
import com.example.domain.core.tools.ToolFailure
import com.example.domain.core.tools.ToolInput
import com.example.domain.core.tools.ToolOutput
import com.example.domain.ports.governed.HumanApprovalRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The coding agent's run_code path through the real adapter and the whole governed chain. */
class SandboxAgentLoopTest {

    private fun tool(f: SandboxFixture) = GovernedCodingToolAdapter(
        toolchain = f.toolchain,
        governedToolName = "run_code",
        workspaceIdProvider = { "ws" },
        projectIdProvider = { 1L },
        fallbackPrincipalId = { "user" },
        approvalTokenProvider = { execution, name -> f.gate.findApprovedToken(execution, name) }
    )

    private suspend fun GovernedCodingToolAdapter.runIn(
        executionId: String,
        waiting: ApprovalWaitContext? = null
    ): Outcome<ToolOutput, ToolFailure> = withContext(ExecutionScope(executionId = executionId, workspaceId = "ws", projectId = 1L)) {
        val input = ToolInput(toolName = "run_code", arguments = mapOf("language" to "python", "code" to "print(6*7)"), executionId = executionId, toolCallId = "call-$executionId")
        if (waiting == null) execute(input) else withContext(waiting) { execute(input) }
    }

    private fun Outcome<ToolOutput, ToolFailure>.rule() =
        ((this as Outcome.Error).failure as ToolFailure.SecurityDenied).ruleName

    @Test
    fun `without a trusted runner run_code stays denied`() = runBlocking {
        val f = SandboxFixture()
        val run = tool(f)
        run.runIn("e1")
        assertTrue(f.gate.pendingApprovals().isEmpty())   // nothing to consent to: no runner
        assertTrue(run.runIn("e1") is Outcome.Error)
        assertTrue(f.wire.commands.isEmpty())
    }

    @Test
    fun `the agent's call shows the code, waits for the user, then runs once under that approval`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val run = tool(f)
        val raised = CompletableDeferred<String>()
        val resolved = CompletableDeferred<String>()
        val call = async { run.runIn("e1", ApprovalWaitContext({ id, _ -> raised.complete(id) }, { _, d -> resolved.complete(d.name) })) }
        val approvalId = withTimeout(5_000) { raised.await() }
        val pending = f.gate.pendingApprovals().single()
        assertEquals(approvalId, pending.approvalId)
        assertTrue(pending.prompt.contains("print(6*7)"))
        assertTrue("still waiting", !call.isCompleted)
        f.gate.approve(approvalId, "user")
        val result = withTimeout(5_000) { call.await() }
        // The command's text, then the run card footer (runner, state, limits) for this run.
        assertTrue((result as Outcome.Success).value.content.startsWith("42\n[exit code 0, 0.01s]\n\n"))
        assertTrue(result.value.content.contains("external-sandbox-runner") && result.value.content.contains("الحالة: FINISHED"))
        assertEquals("APPROVED", resolved.await())
        assertEquals("python3 _aiv0_main.py", f.wire.commands.single().getString("command"))
        assertEquals("print(6*7)", f.wire.commands.single().getJSONObject("files").getString("_aiv0_main.py"))
        assertEquals(pending.runId, f.wire.commands.single().getString("run_id"))
        // One approval, one execution: a second call asks again.
        val second = async { run.runIn("e1", ApprovalWaitContext({ _, _ -> }, { _, _ -> })) }
        // The second request must exist before it can be decided.
        val again = withTimeout(5_000) { var fresh: HumanApprovalRequest? = null; while (fresh == null) { fresh = f.gate.pendingApprovals().firstOrNull { it.approvalId != approvalId }; delay(5) }; fresh }
        assertEquals("REJECTED", f.gate.reject(again.approvalId, "user").name)
        assertTrue(withTimeout(5_000) { second.await() } is Outcome.Error)
        assertEquals(1, f.wire.commands.size)
    }

    @Test
    fun `a direct caller without the waiting context pauses, and a scoped approval never crosses executions`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val run = tool(f)
        assertEquals("HUMAN_APPROVAL_PENDING", run.runIn("e1").rule())
        val pending = f.gate.pendingApprovals().single()
        f.gate.approve(pending.approvalId, "user")
        // Another execution cannot use it — not even through the legacy retry arming, because the
        // approval is bound to its execution, tool call and run.
        assertEquals("HUMAN_APPROVAL_PENDING", run.runIn("other").rule())
        f.gate.armRetry(pending.approvalId, "run_code")
        val crossed = f.gate.tryConsumeToken(pending.approvalId, "other", "run_code", pending.contentBinding, f.gate.scopeOf(pending.approvalId))
        assertTrue(!crossed)
        assertTrue(f.wire.commands.isEmpty())
    }
}
