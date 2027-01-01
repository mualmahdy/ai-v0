package com.example.application.governed

import com.example.application.security.SecurityGuardService
import com.example.domain.core.Outcome
import com.example.domain.core.extension.McpServerDescriptor
import com.example.domain.core.runtime.IsolationLevel
import com.example.domain.core.security.governance.BudgetAuthorizationVerdict
import com.example.domain.core.security.sandbox.SandboxApprovalScope
import com.example.domain.core.security.sandbox.SandboxPlanPort
import com.example.domain.core.security.sandbox.SandboxProtocol
import com.example.domain.core.storage.StorageFailure
import com.example.domain.core.tools.ToolFailure
import com.example.domain.core.tools.ToolOutput
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort
import com.example.domain.ports.governed.AdmissionAuditPort
import com.example.domain.ports.governed.HumanApprovalRequest
import com.example.domain.ports.governed.PrincipalAuthorizationPort
import com.example.domain.ports.provider.SecureCredentialStoragePort
import com.example.domain.ports.storage.VerifiedFileBytes
import com.example.domain.ports.storage.WorkspaceStoragePort
import com.example.infrastructure.governed.InMemoryHumanApprovalStore
import com.example.infrastructure.mcp.McpHttpReply
import com.example.infrastructure.mcp.McpSession
import com.example.infrastructure.mcp.McpTransport
import com.example.infrastructure.tools.McpSandboxRunnerAdapter
import com.example.infrastructure.tools.RunnerConnection
import com.example.infrastructure.tools.SandboxOutputStaging
import com.example.infrastructure.tools.SandboxPlanBuilder
import com.example.infrastructure.tools.SandboxRunnerTrust
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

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

/**
 * Only the wire is scripted. [isRunner] = false models an ordinary MCP server. Everything the
 * runner protocol v2 offers is answered from here so the app's real chain runs unchanged.
 */
class FakeRunnerWire(var isRunner: Boolean = true) : McpTransport {
    var runnerId = "runner-1"
    var runnerVersion = "3.0"
    var backendVersion = "0.13.1"
    var reason = "EXITED"
    var exitCode = 0
    var outputs = JSONArray()
    var text = "42\n[exit code 0, 0.01s]"
    var hold: CompletableDeferred<Unit>? = null
    val commands = CopyOnWriteArrayList<JSONObject>()
    val deletes = CopyOnWriteArrayList<Int>()          // HTTP statuses answered to DELETE
    var deleteStatus = 200
    var calls = 0
    /** Limits the fake runner does NOT enforce by the kernel (enforcement value "none"). */
    val unenforced = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    var probeProblems: List<String> = emptyList()
    /** Throw a transport error on the Nth tools/call (1-based) to model a dropped connection. */
    var dropCallNumber: Int? = null
    /** What aiv0/run.status answers for a run after a dropped call (state; result comes from the recorded reply). */
    var statusAfterDrop = "UNKNOWN"
    /** Whether the fake runner had already finished the run when the reply was lost. */
    var finishedBeforeDrop = true
    var duplicateRunIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    var wrongPolicyDigest = false
    /** Per-limit evidence the fake runner reports for a run (the shape of server.py's evidence object). */
    var evidence: JSONObject? = null
    /** When set, tools/call answers with an error result carrying this text (the runner's own refusal). */
    var refuseWith: String? = null
    private val recorded = ConcurrentHashMap<String, JSONObject>()
    var lastPin: String? = null
    var pinsSeen = CopyOnWriteArrayList<String?>()

    /** The policy document as the runner declares it (mirrors server.py's shape). */
    fun enforcement(): Map<String, String> = SandboxProtocol.REQUIRED_ENFORCEMENT.associateWith { key ->
        if (key in unenforced) "none" else when (key) {
            "network" -> "netns"; "filesystem" -> "bwrap:ro-system+tmpfs-work"; "host_proc" -> "pidns+private-procfs"
            "privilege_escalation" -> "caps-dropped+no_new_privs+seccomp"; "wall_clock" -> "timer+kill-pidns-init"
            "process_tree" -> "pidns-teardown"; "file_size" -> "rlimit_fsize"; "open_files" -> "rlimit_nofile"
            "process_memory" -> "rlimit_as"; "tree_memory" -> "cgroup-v2:memory.max"; "processes" -> "cgroup-v2:pids.max"
            "cpu" -> "cgroup-v2:cpu.max"; "disk" -> "tmpfs-size"; else -> "bounded-pipe"
        }
    }

    fun policy(): JSONObject = JSONObject()
        .put("version", runnerVersion).put("protocol", 2)
        .put("enforcement", JSONObject(enforcement()))
        .put("seccomp", JSONObject().put("arch", "x86_64").put("deny", JSONArray(listOf("mount", "unshare"))).put("enosys", JSONArray(listOf("clone3"))).put("cloneNsMask", "0x7e020000"))
        .put("limits", JSONObject().put("timeout", 30).put("processMemory", 536870912).put("treeMemory", 1073741824)
            .put("processes", 64).put("cpuQuotaPct", 200).put("disk", 67108864).put("file", 16777216).put("tmp", 33554432)
            .put("nofile", 256).put("capture", 4194304).put("inFiles", JSONArray(listOf(101, 1048576, 5242880)))
            .put("outFiles", JSONArray(listOf(100, 1048576, 4194304))))
        .put("argv", JSONArray(listOf("bwrap", "--unshare-all", "--proc", "/proc")))
        .put("wrapper", "cp -R /upload/. /work/\n")

    fun policyDigest(): String = com.example.domain.core.security.sandbox.SandboxTransferPolicy.sha256(
        com.example.domain.core.security.sandbox.CanonicalJson.write(SandboxRunnerTrust.toMap(policy()))
    )

    private fun describeJson(): JSONObject {
        val digest = if (wrongPolicyDigest) "0".repeat(64) else policyDigest()
        return JSONObject()
            .put("runnerId", runnerId).put("version", runnerVersion).put("protocol", 2).put("policyDigest", digest)
            .put("policy", policy()).put("network", "none")
            .put("backend", JSONObject().put("name", "bubblewrap").put("version", backendVersion))
            .put("selfTest", probeProblems.isEmpty()).put("selfTestProblems", JSONArray(probeProblems))
            .put("enforcement", JSONObject(enforcement())).put("maxTimeoutMs", 30000).put("processMemoryBytes", 536870912L)
            .put("memoryBytes", 805306368L).put("maxProcesses", 64).put("maxDiskBytes", 104857600L).put("maxFileBytes", 16777216L)
            .put("cpuQuotaPct", 200).put("toolchains", JSONObject("""{"python":"3.12"}"""))
    }

    override suspend fun send(method: String, body: String?, headers: Map<String, String>): McpHttpReply {
        if (method == "DELETE") {
            deletes += deleteStatus
            return McpHttpReply(deleteStatus, "", null)
        }
        pinsSeen += headers["X-Test-Pin"]
        val json = JSONObject(body ?: "{}")
        if (!json.has("id")) return McpHttpReply(202, "", null)
        val id = json.getLong("id")
        fun error(code: Int, message: String) = McpHttpReply(200, JSONObject().put("jsonrpc", "2.0").put("id", id)
            .put("error", JSONObject().put("code", code).put("message", message)).toString(), "s")
        fun ok(result: JSONObject) = McpHttpReply(200, JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result).toString(), "s")
        return when (json.getString("method")) {
            "initialize" -> ok(JSONObject("""{"serverInfo":{"name":"any"}}"""))
            "tools/list" -> ok(JSONObject("""{"tools":[{"name":"run_command"}]}"""))
            "aiv0/runner.describe" -> if (!isRunner) error(-32601, "method not found") else ok(describeJson())
            "aiv0/runner.probe" -> ok(JSONObject().put("problems", JSONArray(probeProblems)).put("enforcement", JSONObject(enforcement())).put("policyDigest", policyDigest()))
            "aiv0/run.status" -> {
                val rid = json.getJSONObject("params").optString("run_id")
                val state = if (statusAfterDrop != "UNKNOWN") statusAfterDrop else if (recorded.containsKey(rid)) "COMPLETED" else "UNKNOWN"
                ok(JSONObject().put("runId", rid).put("state", state).put("result", recorded[rid] ?: JSONObject.NULL))
            }
            else -> {
                calls += 1
                val arguments = json.getJSONObject("params").getJSONObject("arguments")
                commands += arguments
                val runId = arguments.optString("run_id")
                if (duplicateRunIds.add(runId).not()) return error(-32000, "duplicate run_id: a run is executed once")
                val structured = JSONObject().put("runId", runId).put("state", "COMPLETED").put("reason", reason).put("limit", JSONObject.NULL)
                    .put("limitHits", JSONArray()).put("exitCode", if (reason == "EXITED") exitCode else JSONObject.NULL)
                    .put("outputs", outputs).put("skippedOutputs", JSONArray()).put("deleted", JSONArray()).put("text", text)
                    .put("evidence", evidence ?: JSONObject.NULL)
                refuseWith?.let { refusal ->
                    return ok(JSONObject().put("content", JSONArray().put(JSONObject().put("type", "text").put("text", refusal))).put("isError", true))
                }
                // A lost reply: the server may or may not have finished the run before the connection died.
                if (dropCallNumber == calls) {
                    if (finishedBeforeDrop) recorded[runId] = structured
                    throw IOException("connection reset")
                }
                hold?.await()
                recorded[runId] = structured
                ok(JSONObject().put("content", JSONArray().put(JSONObject().put("type", "text").put("text", text)))
                    .put("isError", false).put("structuredContent", structured))
            }
        }
    }
}

/** In-memory workspace with the link, scope and fault-injection knobs the sandbox tests need. */
class SandboxFakeStorage : WorkspaceStoragePort {
    private val files = ConcurrentHashMap<Pair<Long, String>, String>()
    /** path -> the in-project path it really resolves to (a symbolic link). */
    val symlinks = ConcurrentHashMap<String, String>()
    /** Paths that are symbolic links leaving the project. */
    val outsideLinks = ConcurrentHashMap.newKeySet<String>()
    val hardLinks = ConcurrentHashMap.newKeySet<String>()
    var failWriteOn: String? = null
    var failWriteAfterCount: Int? = null
    var failDeleteOn: String? = null
    var failReadOn: String? = null
    /** Fails the second write to this path (models a restore that cannot land). */
    var failSecondWriteOn: String? = null
    private val writesTo = ConcurrentHashMap<String, Int>()
    var writeCount = 0
    var deleteCount = 0
    val lock = Mutex()

    private fun failure(path: String, message: String): Outcome<Unit, StorageFailure> =
        Outcome.Error(StorageFailure.ReadWriteError(path, message))

    private suspend fun read0(projectId: Long, path: String): String? =
        if (path == failReadOn) throw IllegalStateException("read failed")
        else symlinks[path]?.let { files[projectId to it] } ?: files[projectId to path]

    override suspend fun readFile(projectId: Long, relativePath: String): Outcome<String, StorageFailure> = lock.withLock {
        val content = read0(projectId, relativePath)
        if (content == null) Outcome.Error(StorageFailure.FileNotFound(relativePath)) else Outcome.Success(content)
    }

    override suspend fun readFileBytes(projectId: Long, relativePath: String): Outcome<ByteArray, StorageFailure> =
        readFile(projectId, relativePath).let { r -> when (r) {
            is Outcome.Success -> Outcome.Success(r.value.toByteArray())
            is Outcome.Error -> Outcome.Error(r.failure)
            is Outcome.Degraded -> Outcome.Degraded(r.partialValue?.toByteArray(), r.reason, r.diagnosticMessage)
        } }

    override suspend fun openRegularFile(projectId: Long, relativePath: String, maxBytes: Int): Outcome<VerifiedFileBytes, StorageFailure> = lock.withLock {
        if (relativePath == failReadOn) return@withLock Outcome.Error(StorageFailure.ReadWriteError(relativePath, "read failed"))
        if (symlinks.containsKey(relativePath) || relativePath in outsideLinks) {
            return@withLock Outcome.Error(StorageFailure.AccessDenied(relativePath, "الملف ليس ملفاً عادياً بهذا المسار."))
        }
        val content = files[projectId to relativePath]
            ?: return@withLock Outcome.Error(StorageFailure.FileNotFound(relativePath))
        val bytes = content.toByteArray()
        if (bytes.size > maxBytes) return@withLock Outcome.Error(StorageFailure.AccessDenied(relativePath, "الملف أكبر من الحد المسموح."))
        Outcome.Success(VerifiedFileBytes(bytes, com.example.domain.core.security.sandbox.SandboxTransferPolicy.sha256(bytes), if (relativePath in hardLinks) 2 else 1))
    }

    override suspend fun writeFile(projectId: Long, relativePath: String, content: String): Outcome<Unit, StorageFailure> = lock.withLock {
        writeCount += 1
        val nth = writesTo.merge(relativePath, 1, Int::plus)!!
        if (relativePath == failWriteOn || failWriteAfterCount == writeCount || (relativePath == failSecondWriteOn && nth == 2)) {
            return@withLock failure(relativePath, "disk write failed")
        }
        if (relativePath.startsWith("/") || relativePath.split('/').any { it == ".." }) {
            return@withLock Outcome.Error(StorageFailure.AccessDenied(relativePath, "خارج نطاق المشروع."))
        }
        files[projectId to relativePath] = content
        Outcome.Success(Unit)
    }

    override suspend fun writeFileAtomic(projectId: Long, relativePath: String, content: String): Outcome<Unit, StorageFailure> =
        writeFile(projectId, relativePath, content)

    override suspend fun moveFile(projectId: Long, fromPath: String, toPath: String): Outcome<Unit, StorageFailure> =
        lock.withLock {
            val c = files.remove(projectId to fromPath) ?: return@withLock Outcome.Error(StorageFailure.FileNotFound(fromPath))
            files[projectId to toPath] = c
            Outcome.Success(Unit)
        }

    override suspend fun copyFile(projectId: Long, fromPath: String, toPath: String): Outcome<Unit, StorageFailure> =
        lock.withLock {
            val c = files[projectId to fromPath] ?: return@withLock Outcome.Error(StorageFailure.FileNotFound(fromPath))
            files[projectId to toPath] = c
            Outcome.Success(Unit)
        }

    override suspend fun listFiles(projectId: Long, subDirectory: String?): Outcome<List<com.example.domain.core.storage.WorkspaceFileEntry>, StorageFailure> =
        lock.withLock {
            Outcome.Success(files.keys.filter { it.first == projectId && (subDirectory == null || it.second.startsWith(subDirectory)) }
                .map { com.example.domain.core.storage.WorkspaceFileEntry(it.second, false, files[it]!!.length.toLong(), 0L) })
        }

    override suspend fun deleteFile(projectId: Long, relativePath: String): Outcome<Unit, StorageFailure> = lock.withLock {
        deleteCount += 1
        if (relativePath == failDeleteOn) return@withLock failure(relativePath, "delete failed")
        if (files.remove(projectId to relativePath) == null) Outcome.Error(StorageFailure.FileNotFound(relativePath)) else Outcome.Success(Unit)
    }

    override suspend fun fileExists(projectId: Long, relativePath: String): Boolean = lock.withLock {
        symlinks.containsKey(relativePath) || files.containsKey(projectId to relativePath)
    }

    override suspend fun realRelativePath(projectId: Long, relativePath: String): String? =
        if (relativePath in outsideLinks) null else symlinks[relativePath] ?: relativePath

    /** Forgets the setup writes so fault injection counts from the operation under test. */
    fun resetCounters() { writeCount = 0; deleteCount = 0; writesTo.clear() }

    fun content(projectId: Long, path: String): String? = files[projectId to path]
    fun keys(projectId: Long): Set<String> = files.keys.filter { it.first == projectId }.map { it.second }.toSet()
}

class SandboxFixture(
    val wire: FakeRunnerWire = FakeRunnerWire(),
    val storage: SandboxFakeStorage = SandboxFakeStorage(),
    consent: ConsentGrantPort? = null,
    private val transport: McpTransport = wire,
    /** How to reach a runner; the default is the in-memory wire, the live test passes real OkHttp/TLS connections. */
    connect: ((McpServerDescriptor, String?) -> RunnerConnection)? = null
) {
    var now = 1_000L
    var server = McpServerDescriptor(id = "mcp_1", name = "pc", endpointUri = "https://runner.test/mcp")
    val secrets = FakeSecrets()
    val auditLines = CopyOnWriteArrayList<String>()
    val audit: AdmissionAuditPort = AdmissionAuditPort { _, _, action, _, resourceId, decision, reason, _, attrs ->
        auditLines += "$action $resourceId $decision $reason ${attrs["approvalId"] ?: ""}"
    }
    val approvalEvents = CopyOnWriteArrayList<HumanApprovalRequest>()
    val gate = HumanApprovalGate(InMemoryHumanApprovalStore(), { now }, audit)
    private val connection: (McpServerDescriptor, String?) -> RunnerConnection = connect ?: { s, pin ->
        wire.lastPin = pin
        RunnerConnection(McpSession(s.endpointUri, transport)) { pin ?: "pin-from-handshake" }
    }
    val servers = MutableStateFlow(listOf(server))
    val trust = SandboxRunnerTrust(secrets, { servers.value }, connection, { now })
    val staging = SandboxOutputStaging(storage) { line -> auditLines += line; Unit }
    val planner = SandboxPlanBuilder(storage, trust, staging)

    private val refusing = object : IsolatedExecutionRunnerPort {
        val refusals = CopyOnWriteArrayList<String>()
        override suspend fun submit(request: IsolatedExecutionRunnerPort.RunnerRequest): IsolatedExecutionRunnerPort.RunnerSubmission {
            refusals += request.tool.ifBlank { "run" }
            return IsolatedExecutionRunnerPort.RunnerSubmission.Refused("no runner")
        }
        override fun events(runId: String) = kotlinx.coroutines.flow.emptyFlow<IsolatedExecutionRunnerPort.RunnerEvent>()
        override suspend fun status(runId: String): IsolatedExecutionRunnerPort.RunnerStatus? = null
        override suspend fun cancel(runId: String) = false
    }

    val runner = McpSandboxRunnerAdapter(
        planner, staging, { s -> connection(s, null).session }, refusing,
        audit = { request, line -> auditLines.add(line); Unit }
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
        sandboxPlanner = SandboxPlanPort { tool, arguments, projectId, runId -> planner.plan(tool, arguments, projectId, runId) },
        auditSink = audit,
        consentGrantPort = consent
    )

    val toolchain = CodingToolchainService(admission, storage, runner, staging)

    suspend fun trustRunner() {
        trust.approve(server.id, trust.inspect(server.id).getOrThrow().first).getOrThrow()
    }

    suspend fun write(path: String, content: String) {
        storage.writeFile(1L, path, content)
    }

    suspend fun call(
        tool: String,
        arguments: Map<String, Any?>,
        executionId: String = "e1",
        token: String? = null,
        workspaceId: String = "ws",
        projectId: Long = 1L,
        principalId: String = "agent",
        toolCallId: String? = null
    ): Outcome<ToolOutput, ToolFailure> = toolchain.executeTool(
        executionId = executionId, principalId = principalId, toolName = tool, arguments = arguments,
        projectId = projectId, workspaceId = workspaceId, approvalTokenId = token, toolCallId = toolCallId
    )

    /** Pause, approve, run with the token: the whole human loop. Without a runner there is nothing
     *  to consent to and the first call's own refusal is returned. */
    suspend fun approveAndRun(tool: String, arguments: Map<String, Any?>, executionId: String = "e1"): Outcome<ToolOutput, ToolFailure> {
        val first = call(tool, arguments, executionId)
        val pending = gate.pendingApprovals().firstOrNull { it.executionId == executionId } ?: return first
        gate.approve(pending.approvalId, "user")
        return call(tool, arguments, executionId, pending.approvalId)
    }
}

val IsolatedExecutionRunnerPort.RunnerRequest.tool: String
    get() = when {
        command != null -> "run_terminal"
        code != null -> "run_code"
        else -> "run_tests"
    }

fun Outcome<ToolOutput, ToolFailure>.denial(): String =
    ((this as Outcome.Error).failure as ToolFailure.SecurityDenied).let { "${it.ruleName} ${it.message}" }

fun Outcome<ToolOutput, ToolFailure>.error(): String = when (this) {
    is Outcome.Error -> diagnosticMessage.ifBlank { failure.toString() }
    is Outcome.Degraded -> diagnosticMessage
    is Outcome.Success -> "SUCCESS: ${value.content}"
}

fun python(code: String, vararg files: String): Map<String, Any?> =
    mapOf("language" to "python", "code" to code, "input_files" to files.toList())

fun outputJson(path: String, content: String): JSONObject = JSONObject()
    .put("path", path).put("sha256", com.example.domain.core.security.sandbox.SandboxTransferPolicy.sha256(content))
    .put("contentB64", java.util.Base64.getEncoder().encodeToString(content.toByteArray()))
