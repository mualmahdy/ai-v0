package com.example.application.governed

import com.example.application.security.SecurityGuardService
import com.example.domain.core.Outcome
import com.example.domain.core.execution.ExecutionScope
import com.example.domain.core.runtime.IsolationLevel
import com.example.domain.core.security.governance.BudgetAuthorizationVerdict
import com.example.domain.core.tools.ToolFailure
import com.example.domain.core.tools.ToolInput
import com.example.domain.core.tools.ToolOutput
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort
import com.example.domain.ports.governed.AdmissionAuditPort
import com.example.domain.ports.governed.PrincipalAuthorizationPort
import com.example.infrastructure.governed.InMemoryHumanApprovalStore
import com.example.infrastructure.mcp.McpHttpReply
import com.example.infrastructure.mcp.McpSession
import com.example.infrastructure.mcp.McpTransport
import com.example.infrastructure.tools.McpSandboxRunnerAdapter
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The coding agent's run_code path with the REAL adapter, toolchain, admission
 * pipeline, approval gate and runner adapter. Only the wire is scripted.
 */
class SandboxAgentLoopTest {

    private val commands = mutableListOf<JSONObject>()

    private val wire = McpTransport { _, body, _ ->
        val json = JSONObject(body ?: "{}")
        if (!json.has("id")) return@McpTransport McpHttpReply(202, "", null)
        val result = if (json.getString("method") == "initialize") {
            """{"serverInfo":{"name":"runner"}}"""
        } else {
            commands.add(json.getJSONObject("params").getJSONObject("arguments"))
            """{"content":[{"type":"text","text":"42\n[exit code 0, 0.01s]"}]}"""
        }
        McpHttpReply(200, """{"jsonrpc":"2.0","id":${json.getLong("id")},"result":$result}""", "s")
    }

    private val refusing = object : IsolatedExecutionRunnerPort {
        override suspend fun submit(request: IsolatedExecutionRunnerPort.RunnerRequest) =
            IsolatedExecutionRunnerPort.RunnerSubmission.Refused("no runner")
        override fun events(runId: String) =
            kotlinx.coroutines.flow.emptyFlow<IsolatedExecutionRunnerPort.RunnerEvent>()
        override suspend fun status(runId: String): IsolatedExecutionRunnerPort.RunnerStatus? = null
        override suspend fun cancel(runId: String) = false
    }

    private fun tool(gate: HumanApprovalGate, connected: Boolean): GovernedCodingToolAdapter {
        val storage = FakeWorkspaceStorage()
        val admission = AdmissionControlService(
            toolDeclarations = ToolDeclarationResolver { CodingToolchainService.declarations[it] },
            principalAuthorization = PrincipalAuthorizationPort { _, _, _, _, _, _ -> true },
            securityGuard = SecurityGuardService(),
            budgetAuthorization = BudgetAuthorizationPort {
                BudgetAuthorizationOutcome(BudgetAuthorizationVerdict.ALLOWED, "test")
            },
            rateLimitCheck = { true },
            approvalGate = gate,
            sandboxService = SandboxLifecycleService(IsolationLevel.APP_SANDBOX_BEST_EFFORT),
            externalIsolationAvailable = { connected },
            auditSink = AdmissionAuditPort { _, _, _, _, _, _, _, _, _ -> }
        )
        val runner = McpSandboxRunnerAdapter(
            storage = storage,
            newSession = { if (connected) McpSession("https://runner.test/mcp", wire) else null },
            fallback = refusing
        )
        return GovernedCodingToolAdapter(
            toolchain = CodingToolchainService(admission, storage, runner),
            governedToolName = "run_code",
            workspaceIdProvider = { "ws" },
            projectIdProvider = { 1L },
            fallbackPrincipalId = { "user" },
            approvalTokenProvider = { execution, name -> gate.findApprovedToken(execution, name) }
        )
    }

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

    private fun Outcome<ToolOutput, ToolFailure>.denial() =
        ((this as Outcome.Error).failure as ToolFailure.SecurityDenied).ruleName

    @Test
    fun `without a runner run_code stays denied`() = runBlocking {
        val gate = HumanApprovalGate(InMemoryHumanApprovalStore())
        val first = tool(gate, connected = false)
        first.runIn("e1")
        val pending = gate.pendingApprovals().single()
        gate.approve(pending.approvalId, "user")
        assertTrue(first.runIn("e1") is Outcome.Error)
        assertTrue(commands.isEmpty())
    }

    @Test
    fun `pause shows the code, approval carries to one retry, then it runs once`() = runBlocking {
        val gate = HumanApprovalGate(InMemoryHumanApprovalStore())
        val run = tool(gate, connected = true)

        assertEquals("HUMAN_APPROVAL_PENDING", run.runIn("e1").denial())
        val pending = gate.pendingApprovals().single()
        assertTrue(pending.prompt.contains("print(6*7)"))
        gate.approve(pending.approvalId, "user")

        // Another execution cannot use it unless the user explicitly retries.
        assertEquals("HUMAN_APPROVAL_PENDING", run.runIn("other").denial())
        gate.armRetry(pending.approvalId)

        val result = run.runIn("e2")
        assertEquals("42\n[exit code 0, 0.01s]", (result as Outcome.Success).value.content)
        assertEquals("python3 _aiv0_main.py", commands.single().getString("command"))
        assertEquals("print(6*7)", commands.single().getJSONObject("files").getString("_aiv0_main.py"))

        assertEquals("HUMAN_APPROVAL_PENDING", run.runIn("e3").denial())
        assertEquals(1, commands.size)
    }
}
