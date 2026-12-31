package com.example.application.governed

import com.example.domain.core.Outcome
import com.example.domain.core.execution.ExecutionScope
import com.example.domain.core.tools.ToolFailure
import com.example.domain.core.tools.ToolInput
import com.example.domain.core.tools.ToolOutput
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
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

    private suspend fun GovernedCodingToolAdapter.runIn(executionId: String): Outcome<ToolOutput, ToolFailure> =
        withContext(ExecutionScope(executionId = executionId, workspaceId = "ws", projectId = 1L)) {
            execute(
                ToolInput(
                    toolName = "run_code",
                    arguments = mapOf("language" to "python", "code" to "print(6*7)"),
                    executionId = executionId
                )
            )
        }

    private fun Outcome<ToolOutput, ToolFailure>.rule() =
        ((this as Outcome.Error).failure as ToolFailure.SecurityDenied).ruleName

    @Test
    fun `without a trusted runner run_code stays denied`() = runBlocking {
        val f = SandboxFixture()
        val run = tool(f)
        run.runIn("e1")
        f.gate.approve(f.gate.pendingApprovals().single().approvalId, "user")
        assertTrue(run.runIn("e1") is Outcome.Error)
        assertTrue(f.wire.commands.isEmpty())
    }

    @Test
    fun `pause shows the code, approval carries to one retry, then it runs once`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val run = tool(f)

        assertEquals("HUMAN_APPROVAL_PENDING", run.runIn("e1").rule())
        val pending = f.gate.pendingApprovals().single()
        assertTrue(pending.prompt.contains("print(6*7)"))
        f.gate.approve(pending.approvalId, "user")

        // Another execution cannot use it unless the user explicitly retries.
        assertEquals("HUMAN_APPROVAL_PENDING", run.runIn("other").rule())
        f.gate.armRetry(pending.approvalId, "run_code")

        val result = run.runIn("e2")
        assertEquals("42\n[exit code 0, 0.01s]", (result as Outcome.Success).value.content)
        assertEquals("python3 _aiv0_main.py", f.wire.commands.single().getString("command"))
        assertEquals("print(6*7)", f.wire.commands.single().getJSONObject("files").getString("_aiv0_main.py"))

        assertEquals("HUMAN_APPROVAL_PENDING", run.runIn("e3").rule())
        assertEquals(1, f.wire.commands.size)
    }
}
