package com.example.domain.core.security.sandbox

/** What the runner says about itself. A declaration, never a proof. */
data class SandboxRunnerDescriptor(
    val runnerId: String,
    val runnerVersion: String,
    val protocol: Int,
    val backendName: String,
    val backendVersion: String,
    /** Digest of the policy the runner declares it enforces. */
    val policyDigest: String,
    val network: String,
    val selfTestPassed: Boolean,
    val maxTimeoutMs: Long,
    val memoryBytes: Long,
    val maxProcesses: Int,
    val maxDiskBytes: Long,
    /** Toolchain name -> version, as detected inside the sandbox. */
    val toolchains: Map<String, String>
)

/** The user's explicit, local decision to treat one endpoint as a sandbox runner. */
data class SandboxTrustRecord(
    val serverId: String,
    val endpoint: String,
    val runnerId: String,
    val protocol: Int,
    val backendName: String,
    val backendVersion: String,
    val policyDigest: String,
    val approvedAtEpochMs: Long,
    val expiresAtEpochMs: Long
) {
    /** Why [seen] at [seenEndpoint] is no longer what the user approved, or null. */
    fun mismatch(seenEndpoint: String, seen: SandboxRunnerDescriptor, now: Long): String? = when {
        now >= expiresAtEpochMs -> "انتهت صلاحية اعتماد المشغّل"
        seenEndpoint != endpoint -> "تغيّر عنوان المشغّل"
        seen.runnerId != runnerId -> "تغيّرت هوية المشغّل"
        seen.protocol != protocol -> "تغيّر إصدار البروتوكول"
        seen.backendName != backendName || seen.backendVersion != backendVersion -> "تغيّر مشغّل العزل أو إصداره"
        seen.policyDigest != policyDigest -> "تغيّرت سياسة المشغّل"
        else -> null
    }
}

/** A descriptor this app is able to drive safely at all. */
fun SandboxRunnerDescriptor.incompatibility(): String? = when {
    protocol != SandboxProtocol.VERSION -> "إصدار بروتوكول غير مدعوم ($protocol)"
    backendName != SandboxProtocol.SUPPORTED_BACKEND -> "مشغّل عزل غير مدعوم ($backendName)"
    network != "none" -> "المشغّل لا يعلن منع الشبكة"
    !selfTestPassed -> "فشل الفحص الذاتي لعزل المشغّل"
    runnerId.isBlank() || policyDigest.isBlank() -> "وصف المشغّل ناقص"
    else -> null
}

object SandboxProtocol {
    const val VERSION = 1
    const val SUPPORTED_BACKEND = "bubblewrap"
    const val TRUST_LIFETIME_MS = 90L * 24 * 60 * 60 * 1000

    /** Tools whose approval is bound to their exact content and can never be "always allowed". */
    val BOUND_TOOLS = setOf("run_code", "run_tests", "run_terminal", "apply_run_outputs")
}

data class SandboxManifestEntry(val path: String, val sizeBytes: Int, val sha256: String)

/** Everything one approval covers. */
data class SandboxPlan(
    /** Hash over tool, code/command, files, runner, policy and limits. */
    val binding: String,
    /** What the user reads before consenting. */
    val prompt: String,
    val manifest: List<SandboxManifestEntry>
)

sealed interface SandboxPlanResult {
    /** No runner was ever trusted: the in-app isolation rules decide. */
    data object NoRunner : SandboxPlanResult
    data class Refused(val reason: String) : SandboxPlanResult
    data class Ready(val plan: SandboxPlan) : SandboxPlanResult
}

/** Builds the plan of a bound tool call, from current workspace bytes. */
fun interface SandboxPlanPort {
    suspend fun plan(toolName: String, arguments: Map<String, Any?>, projectId: Long): SandboxPlanResult
}

/** Applies files a run produced, after their own content-bound approval. */
interface SandboxOutputPort {
    suspend fun apply(runId: String, projectId: Long, approvedBinding: String?): Result<String>
}
