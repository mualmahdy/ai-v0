package com.example.domain.core.security.sandbox

/**
 * What the runner says about itself — a DECLARATION the app re-checks, never a proof on its own.
 * [enforcement] names, per limit, the kernel mechanism the runner applies ("none" = not enforced here).
 */
data class SandboxRunnerDescriptor(
    val runnerId: String,
    val runnerVersion: String,
    val protocol: Int,
    val backendName: String,
    val backendVersion: String,
    /** Digest over every limit AND the mechanism enforcing it (see [SandboxPolicyDigest]). */
    val policyDigest: String,
    /** The full policy document the digest is computed from; the app re-derives the digest from it. */
    val policy: Map<String, Any?>,
    val network: String,
    val selfTestPassed: Boolean,
    val selfTestProblems: List<String>,
    val enforcement: Map<String, String>,
    val maxTimeoutMs: Long,
    val processMemoryBytes: Long,
    val memoryBytes: Long,
    val maxProcesses: Int,
    val maxDiskBytes: Long,
    val maxFileBytes: Long,
    val cpuQuotaPct: Int,
    /** Toolchain name -> version, as detected inside the sandbox. */
    val toolchains: Map<String, String>
) {
    /** Limits the app insists on that this runner does not enforce by the kernel. */
    fun unenforced(required: Set<String> = SandboxProtocol.REQUIRED_ENFORCEMENT): List<String> =
        required.filter { enforcement[it] == null || enforcement[it] == "none" }.sorted()

    /** The digest the app computes from the declared fields; must equal [policyDigest] for a consistent runner. */
    fun computedPolicyDigest(): String = SandboxPolicyDigest.compute(this)
}

/**
 * The user's explicit, local decision to treat one endpoint as a sandbox runner. Pins everything a
 * later run re-checks: endpoint, runner identity and code version, protocol, backend, the policy digest
 * (all limits + mechanisms), the outcome of the app's own probe, and — for https — the server's
 * certificate key.
 */
data class SandboxTrustRecord(
    val serverId: String,
    val endpoint: String,
    val runnerId: String,
    val runnerVersion: String,
    val protocol: Int,
    val backendName: String,
    val backendVersion: String,
    val policyDigest: String,
    /** What the app observed when it ran the runner's isolation probe at approval time. */
    val probeDigest: String,
    /** "sha256/<base64>" SPKI pin of an https runner; null for loopback (USB) endpoints. */
    val tlsPin: String?,
    val approvedAtEpochMs: Long,
    val expiresAtEpochMs: Long
) {
    /** Why [seen] at [seenEndpoint] is no longer what the user approved, or null. */
    fun mismatch(seenEndpoint: String, seen: SandboxRunnerDescriptor, seenProbeDigest: String, now: Long): String? = when {
        now >= expiresAtEpochMs -> "انتهت صلاحية اعتماد المشغّل"
        seenEndpoint != endpoint -> "تغيّر عنوان المشغّل"
        seen.runnerId != runnerId -> "تغيّرت هوية المشغّل"
        seen.runnerVersion != runnerVersion -> "تغيّر إصدار برنامج المشغّل"
        seen.protocol != protocol -> "تغيّر إصدار البروتوكول"
        seen.backendName != backendName || seen.backendVersion != backendVersion -> "تغيّر مشغّل العزل أو إصداره"
        seen.policyDigest != policyDigest -> "تغيّرت سياسة المشغّل أو آليات فرضها"
        seenProbeDigest != probeDigest -> "تغيّرت نتيجة فحص العزل لدى المشغّل"
        else -> null
    }
}

/** A descriptor this app is able to drive safely at all. */
fun SandboxRunnerDescriptor.incompatibility(): String? = when {
    protocol != SandboxProtocol.VERSION -> "إصدار بروتوكول غير مدعوم ($protocol)"
    backendName != SandboxProtocol.SUPPORTED_BACKEND -> "مشغّل عزل غير مدعوم ($backendName)"
    network != "none" -> "المشغّل لا يعلن منع الشبكة"
    !selfTestPassed -> "فشل الفحص الذاتي لعزل المشغّل: ${selfTestProblems.take(2).joinToString("؛ ")}"
    runnerId.isBlank() || policyDigest.isBlank() -> "وصف المشغّل ناقص"
    computedPolicyDigest() != policyDigest -> "بصمة السياسة لا تطابق الحدود المعلنة"
    unenforced().isNotEmpty() -> "المشغّل لا يفرض بالنواة: ${unenforced().joinToString("، ")}"
    else -> null
}

object SandboxProtocol {
    const val VERSION = 2
    const val SUPPORTED_BACKEND = "bubblewrap"
    const val TRUST_LIFETIME_MS = 90L * 24 * 60 * 60 * 1000

    /** Limits a bound run relies on; the runner refuses the run when any is "none" on its side. */
    val REQUIRED_ENFORCEMENT: Set<String> = setOf(
        "network", "filesystem", "host_proc", "privilege_escalation", "wall_clock", "process_tree",
        "file_size", "open_files", "process_memory", "tree_memory", "processes", "cpu", "disk", "output_capture"
    )

    /** Tools whose approval is bound to their exact content and can never be "always allowed". */
    val BOUND_TOOLS = setOf("run_code", "run_tests", "run_terminal", "apply_run_outputs")
}

/** Canonical JSON (sorted keys, no whitespace, ASCII escapes): the same text server.py hashes. */
object CanonicalJson {
    fun write(value: Any?): String = buildString { writeValue(value) }

    private fun StringBuilder.writeValue(value: Any?) {
        when (value) {
            null -> append("null")
            is Boolean -> append(value.toString())
            is Int, is Long -> append(value.toString())
            is Double -> append(if (value == Math.floor(value) && !value.isInfinite()) value.toLong().toString() else value.toString())
            is String -> writeString(value)
            is Map<*, *> -> {
                append('{')
                value.entries.sortedBy { it.key.toString() }.forEachIndexed { i, (k, v) ->
                    if (i > 0) append(',')
                    writeString(k.toString()); append(':'); writeValue(v)
                }
                append('}')
            }
            is List<*> -> {
                append('[')
                value.forEachIndexed { i, v -> if (i > 0) append(','); writeValue(v) }
                append(']')
            }
            else -> writeString(value.toString())
        }
    }

    private fun StringBuilder.writeString(s: String) {
        append('"')
        for (ch in s) {
            when {
                ch == '"' -> append("\\\"")
                ch == '\\' -> append("\\\\")
                ch == '\n' -> append("\\n")
                ch == '\r' -> append("\\r")
                ch == '\t' -> append("\\t")
                ch == '\b' -> append("\\b")
                ch == '\u000C' -> append("\\f")
                ch.code < 0x20 || ch.code > 0x7f -> {
                    val hex = ch.code.toString(16)
                    append("\\u").append("0".repeat(4 - hex.length)).append(hex)
                }
                else -> append(ch)
            }
        }
        append('"')
    }
}

/** Digest of a runner's declared limits and enforcement mechanisms (mirrors server.py's canonical_json). */
object SandboxPolicyDigest {
    fun compute(d: SandboxRunnerDescriptor): String = SandboxTransferPolicy.sha256(CanonicalJson.write(d.policy))
}

data class SandboxManifestEntry(val path: String, val sizeBytes: Int, val sha256: String)

/** The limits one run runs under, as the user reads them before consenting. */
data class SandboxResourceLimits(
    val timeoutMs: Long,
    val processMemoryBytes: Long,
    val treeMemoryBytes: Long,
    val maxProcesses: Int,
    val diskBytes: Long,
    val fileBytes: Long,
    val cpuQuotaPct: Int
) {
    fun canonical(): String = "timeout=$timeoutMs;processMemory=$processMemoryBytes;treeMemory=$treeMemoryBytes;" +
        "processes=$maxProcesses;disk=$diskBytes;file=$fileBytes;cpuQuotaPct=$cpuQuotaPct"
}

/** Everything one approval covers. */
data class SandboxPlan(
    /** Hash over tool, code/command, files, runner, policy and limits. */
    val binding: String,
    /** What the user reads before consenting. */
    val prompt: String,
    val manifest: List<SandboxManifestEntry>,
    /** Identity of this run; the approval is bound to it and the runner executes it at most once. */
    val runId: String,
    val manifestDigest: String,
    /** Null for a local-only plan (applying quarantined outputs). */
    val runnerId: String?,
    val runnerPolicyDigest: String?,
    val limits: SandboxResourceLimits
)

sealed interface SandboxPlanResult {
    /** No runner was ever trusted: the in-app isolation rules decide. */
    data object NoRunner : SandboxPlanResult
    data class Refused(val reason: String) : SandboxPlanResult
    data class Ready(val plan: SandboxPlan) : SandboxPlanResult
}

/** Builds the plan of a bound tool call, from current workspace bytes. */
fun interface SandboxPlanPort {
    /** [runId]: the run id of an existing approval for this very content (a retry keeps it), or null. */
    suspend fun plan(toolName: String, arguments: Map<String, Any?>, projectId: Long, runId: String?): SandboxPlanResult
}

/** Applies files a run produced, after their own content-bound approval. */
interface SandboxOutputPort {
    suspend fun apply(
        runId: String,
        projectId: Long,
        workspaceId: String,
        principalId: String,
        approvedBinding: String?
    ): Result<String>

    /** Why [runId] cannot be applied right now, or null. */
    suspend fun refusalReason(runId: String, projectId: Long, workspaceId: String): String?
}

/** The scope a sandbox approval is bound to. Every field must match at consumption time. */
data class SandboxApprovalScope(
    val principalId: String,
    val workspaceId: String,
    val projectId: Long,
    val executionId: String,
    val toolName: String,
    val toolCallId: String?,
    val runId: String,
    /** Null for a local-only operation (applying quarantined outputs) that involves no runner. */
    val runnerId: String?,
    val runnerPolicyDigest: String?,
    val contentBinding: String,
    val manifestDigest: String,
    val resourceLimits: String
) {
    fun canonical(): String = listOf(
        principalId, workspaceId, projectId.toString(), executionId, toolName, toolCallId.orEmpty(), runId,
        runnerId.orEmpty(), runnerPolicyDigest.orEmpty(), contentBinding, manifestDigest, resourceLimits
    ).joinToString("|") { "${it.length}:$it" }
}
