package com.example.application.governed

import com.example.application.security.SecurityGuardService
import com.example.domain.core.Outcome
import com.example.domain.core.extension.McpServerDescriptor
import com.example.domain.core.runtime.IsolationLevel
import com.example.domain.core.security.governance.BudgetAuthorizationVerdict
import com.example.domain.core.security.sandbox.SandboxPlanPort
import com.example.domain.core.tools.ToolFailure
import com.example.domain.core.tools.ToolOutput
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort
import com.example.domain.ports.governed.AdmissionAuditPort
import com.example.domain.ports.governed.PrincipalAuthorizationPort
import com.example.domain.ports.provider.SecureCredentialStoragePort
import com.example.infrastructure.governed.InMemoryHumanApprovalStore
import com.example.infrastructure.mcp.McpHttpReply
import com.example.infrastructure.mcp.McpSession
import com.example.infrastructure.mcp.McpTransport
import com.example.infrastructure.tools.McpSandboxRunnerAdapter
import com.example.infrastructure.tools.SandboxOutputStaging
import com.example.infrastructure.tools.SandboxPlanBuilder
import com.example.infrastructure.tools.SandboxRunnerTrust
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONArray
import org.json.JSONObject

class FakeSecrets : SecureCredentialStoragePort {
    val values = java.util.concurrent.ConcurrentHashMap<String, String>()
    override suspend fun storeSecret(alias: String, secret: String): Outcome<Unit, String> {
        values[alias] = secret
        return Outcome.Success(Unit)
    }
    override suspend fun getSecret(alias: String): Outcome<String?, String> = Outcome.Success(values[alias])
    override suspend fun deleteSecret(alias: String): Outcome<Unit, String> {
        values.remove(alias)
        return Outcome.Success(Unit)
    }
    override fun hasSecret(alias: String): Boolean = values.containsKey(alias)
}

/** Only the wire is scripted. [isRunner] = false models an ordinary MCP server. */
class FakeRunnerWire(var isRunner: Boolean = true) : McpTransport {
    var runnerId = "runner-1"
    var backendVersion = "0.9.0"
    var reason = "EXITED"
    var exitCode = 0
    var outputs = JSONArray()
    var text = "42\n[exit code 0, 0.01s]"
    var hold: CompletableDeferred<Unit>? = null
    val commands = java.util.concurrent.CopyOnWriteArrayList<JSONObject>()
    var deletes = 0

    override suspend fun send(method: String, body: String?, headers: Map<String, String>): McpHttpReply {
        if (method == "DELETE") {
            deletes++
            return McpHttpReply(200, "", null)
        }
        val json = JSONObject(body ?: "{}")
        if (!json.has("id")) return McpHttpReply(202, "", null)
        val result = when (json.getString("method")) {
            "initialize" -> JSONObject("""{"serverInfo":{"name":"any"}}""")
            "tools/list" -> JSONObject("""{"tools":[{"name":"run_command"}]}""")
            "aiv0/runner.describe" -> {
                if (!isRunner) {
                    val error = """{"jsonrpc":"2.0","id":${json.getLong("id")},"error":{"code":-32601,"message":"method not found"}}"""
                    return McpHttpReply(200, error, "s")
                }
                JSONObject(
                    """{"runnerId":"$runnerId","version":"2.0","protocol":1,"policyDigest":"p","network":"none",
                    "backend":{"name":"bubblewrap","version":"$backendVersion"},"selfTest":true,"maxTimeoutMs":30000,
                    "memoryBytes":805306368,"maxProcesses":64,"maxDiskBytes":104857600,"toolchains":{"python":"3.12"}}"""
                )
            }
            else -> {
                commands.add(json.getJSONObject("params").getJSONObject("arguments"))
                hold?.await()
                JSONObject()
                    .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", text)))
                    .put(
                        "structuredContent",
                        JSONObject().put("reason", reason).put("exitCode", exitCode).put("outputs", outputs)
                    )
            }
        }
        val reply = JSONObject().put("jsonrpc", "2.0").put("id", json.getLong("id")).put("result", result)
        return McpHttpReply(200, reply.toString(), "s")
    }
}

class SandboxFixture(
    val wire: FakeRunnerWire = FakeRunnerWire(),
    val storage: FakeWorkspaceStorage = FakeWorkspaceStorage(),
    consent: ConsentGrantPort? = null,
    private val transport: McpTransport = wire
) {
    var now = 1_000L
    var server = McpServerDescriptor(id = "mcp_1", name = "pc", endpointUri = "https://runner.test/mcp")
    val secrets = FakeSecrets()
    val auditLines = java.util.concurrent.CopyOnWriteArrayList<String>()
    val gate = HumanApprovalGate(InMemoryHumanApprovalStore())
    private val session: (McpServerDescriptor) -> McpSession = { McpSession(it.endpointUri, transport) }
    val trust = SandboxRunnerTrust(secrets, { listOf(server) }, session, { now })
    val staging = SandboxOutputStaging(storage)
    val planner = SandboxPlanBuilder(storage, trust, staging)

    private val refusing = object : IsolatedExecutionRunnerPort {
        override suspend fun submit(request: IsolatedExecutionRunnerPort.RunnerRequest) =
            IsolatedExecutionRunnerPort.RunnerSubmission.Refused("no runner")
        override fun events(runId: String) =
            kotlinx.coroutines.flow.emptyFlow<IsolatedExecutionRunnerPort.RunnerEvent>()
        override suspend fun status(runId: String): IsolatedExecutionRunnerPort.RunnerStatus? = null
        override suspend fun cancel(runId: String) = false
    }

    val runner = McpSandboxRunnerAdapter(
        planner, staging, session, refusing,
        audit = { _, line -> auditLines.add(line); Unit }
    )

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
        sandboxPlanner = SandboxPlanPort { tool, arguments, projectId -> planner.plan(tool, arguments, projectId) },
        auditSink = AdmissionAuditPort { _, _, _, _, _, _, _, _, _ -> },
        consentGrantPort = consent
    )

    val toolchain = CodingToolchainService(admission, storage, runner, staging)

    suspend fun trustRunner() {
        trust.approve(server.id, trust.inspect(server.id).getOrThrow()).getOrThrow()
    }

    suspend fun write(path: String, content: String) {
        storage.writeFile(1L, path, content)
    }

    suspend fun call(
        tool: String,
        arguments: Map<String, Any?>,
        executionId: String = "e1",
        token: String? = null
    ): Outcome<ToolOutput, ToolFailure> = toolchain.executeTool(
        executionId = executionId, principalId = "agent", toolName = tool, arguments = arguments,
        projectId = 1L, workspaceId = "ws", approvalTokenId = token
    )

    /** Pause, approve, run with the token: the whole human loop. */
    suspend fun approveAndRun(tool: String, arguments: Map<String, Any?>, executionId: String = "e1"): Outcome<ToolOutput, ToolFailure> {
        call(tool, arguments, executionId)
        val pending = gate.pendingApprovals().single()
        gate.approve(pending.approvalId, "user")
        return call(tool, arguments, executionId, pending.approvalId)
    }
}

fun Outcome<ToolOutput, ToolFailure>.denial(): String =
    ((this as Outcome.Error).failure as ToolFailure.SecurityDenied).let { "${it.ruleName} ${it.message}" }

fun python(code: String, vararg files: String): Map<String, Any?> =
    mapOf("language" to "python", "code" to code, "input_files" to files.toList())
