package com.example.infrastructure.tools

import com.example.domain.core.Outcome
import com.example.domain.core.security.sandbox.SandboxApprovalScope
import com.example.domain.core.security.sandbox.SandboxManifestEntry
import com.example.domain.core.security.sandbox.SandboxOutputPort
import com.example.domain.core.security.sandbox.SandboxPlan
import com.example.domain.core.security.sandbox.SandboxPlanResult
import com.example.domain.core.security.sandbox.SandboxTransferPolicy
import com.example.domain.ports.storage.VerifiedFileBytes
import com.example.domain.ports.storage.WorkspaceStoragePort
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.UUID
import kotlin.io.encoding.Base64

/** How the workspace ended after a failed apply. */
sealed interface RestoreState {
    data object NotNeeded : RestoreState
    data object Restored : RestoreState
    /** The rollback itself failed for some files: the workspace is NOT back to its recorded state. */
    data class Partial(val failures: List<WorkspaceStoragePort.RestoreStep>) : RestoreState
}

class ApplyException(message: String, val restoreState: RestoreState) : IllegalStateException(message)

/**
 * Quarantine for files a run created or changed (§A3). Nothing reaches the
 * workspace until [apply] with its own content- and scope-bound approval. Deletions are
 * never applied. Writes are atomic per file; a failed write rolls back the files already
 * written and every rollback step is VERIFIED — a restore that fails is reported as such,
 * never as success. In memory only: a restart discards the quarantine.
 */
class SandboxOutputStaging(
    private val storage: WorkspaceStoragePort,
    private val audit: (suspend (String) -> Unit)? = null
) : SandboxOutputPort {

    /** [baseline] = hash of the workspace file that was sent, null for a new file. */
    class StagedFile(val path: String, val text: String, val sha256: String, val baseline: String?)
    class StagedRun(
        val projectId: Long,
        val workspaceId: String,
        val principalId: String,
        val files: List<StagedFile>,
        val rejected: List<String>
    )

    private val runs = LinkedHashMap<String, StagedRun>()
    private val applyMutex = Mutex()

    fun get(runId: String): StagedRun? = synchronized(runs) { runs[runId] }

    /** Validates runner-supplied outputs. [sent] maps each uploaded path to its hash. */
    fun stage(
        runId: String,
        projectId: Long,
        workspaceId: String,
        principalId: String,
        outputs: JSONArray,
        sent: Map<String, String>
    ): StagedRun {
        val accepted = mutableListOf<StagedFile>()
        val rejected = mutableListOf<String>()
        var total = 0
        for (i in 0 until outputs.length()) {
            val o = outputs.getJSONObject(i)
            val path = o.optString("path")
            val bytes = runCatching { Base64.Default.decode(o.getString("contentB64")) }.getOrNull()
            val text = bytes?.let { decodeText(it) }
            val reason = SandboxTransferPolicy.pathViolation(path)
                ?: SandboxTransferPolicy.sensitiveViolation(path)
                ?: when {
                    bytes == null -> "محتوى تالف"
                    accepted.size >= SandboxTransferPolicy.MAX_FILES -> "تجاوز عدد الملفات"
                    bytes.size > SandboxTransferPolicy.MAX_FILE_BYTES -> "أكبر من الحد"
                    total + bytes.size > SandboxTransferPolicy.MAX_TOTAL_BYTES -> "تجاوز الحجم الإجمالي"
                    SandboxTransferPolicy.sha256(bytes) != o.optString("sha256") -> "البصمة لا تطابق المحتوى"
                    text == null -> "ملف غير نصي"
                    accepted.any { it.path == path } -> "مسار مكرر"
                    else -> null
                }
            if (reason != null || bytes == null || text == null) {
                rejected += "${path.take(120)}: $reason"
            } else {
                total += bytes.size
                accepted += StagedFile(path, text, o.getString("sha256"), sent[path])
            }
        }
        val run = StagedRun(projectId, workspaceId, principalId, accepted, rejected)
        synchronized(runs) {
            if (accepted.isNotEmpty()) runs[runId] = run
            while (runs.size > KEPT_RUNS) runs.remove(runs.keys.first())
        }
        return run
    }

    private suspend fun own(runId: String, projectId: Long, workspaceId: String): StagedRun? =
        get(runId)?.takeIf { it.projectId == projectId && it.workspaceId == workspaceId }

    /** Current workspace bytes of every target, or the reason they can't be replaced. */
    private class Target(val file: StagedFile, val current: VerifiedFileBytes?)

    private suspend fun targets(run: StagedRun): Pair<List<Target>, String?> {
        val result = mutableListOf<Target>()
        for (file in run.files) {
            if (SandboxTransferPolicy.pathViolation(file.path) != null || SandboxTransferPolicy.sensitiveViolation(file.path) != null) {
                return result to "مسار أو ملف غير مسموح: ${file.path.take(80)}"
            }
            val read = storage.openRegularFile(run.projectId, file.path, SandboxTransferPolicy.MAX_FILE_BYTES)
            val current = when (read) {
                is Outcome.Success -> read.value
                is Outcome.Error -> if (read.failure is com.example.domain.core.storage.StorageFailure.FileNotFound) null
                else return result to "تعذّرت قراءة: ${file.path.take(80)}"
                is Outcome.Degraded -> return result to "تعذّرت قراءة: ${file.path.take(80)}"
            }
            if (current != null && current.linkCount > 1) return result to "الملف الهدف مرتبط بأكثر من اسم: ${file.path.take(80)}"
            if (file.baseline == null && current != null) {
                return result to "ملف موجود لم يُرسل إلى المشغّل، لا يُستبدل: ${file.path.take(80)}"
            }
            if (file.baseline != null && current?.sha256 != file.baseline) {
                return result to "تغيّر الملف في المشروع بعد إرساله: ${file.path.take(80)}"
            }
            result += Target(file, current)
        }
        return result to null
    }

    /** The apply approval's binding: run, destination, every staged file and the current bytes it replaces. */
    private fun binding(runId: String, workspaceId: String, targets: List<Target>): String = SandboxTransferPolicy.sha256(
        targets.joinToString("", prefix = "$runId|$workspaceId|") { t ->
            "${t.file.path.length}:${t.file.path}${t.file.sha256}${t.current?.sha256 ?: "-"}"
        }
    )

    private fun manifestDigest(targets: List<Target>) =
        SandboxTransferPolicy.manifestDigest(targets.map { it.file.path to it.file.sha256 })

    private fun currentText(target: Target): String? = target.current?.let { decodeText(it.bytes) }

    /** The user-readable change set: per file new/modified, sizes, hash, and a line diff for modified text files. */
    fun diff(runId: String, projectId: Long, workspaceId: String): List<String> {
        val run = get(runId)?.takeIf { it.projectId == projectId && it.workspaceId == workspaceId } ?: return emptyList()
        return run.files.map { file ->
            val current = runOfFile(runId, file)
            val before = current?.let { decodeText(it.bytes) }
            val change = if (before == null) "جديد" else "تعديل (${current.bytes.size} ← ${file.text.toByteArray().size} بايت)"
            buildString {
                append("• ").append(file.path).append(" — ").append(change).append(" — ").append(file.sha256.take(12))
                if (before != null && before != file.text) append('\n').append(LineDiff.unified(before, file.text, file.path))
            }
        }
    }

    private fun runOfFile(runId: String, file: StagedFile): VerifiedFileBytes? = stagedCurrent[runId to file.path]

    /** Snapshot of the targets' current bytes, taken when the plan is built (the diff and the binding share it). */
    private val stagedCurrent = java.util.concurrent.ConcurrentHashMap<Pair<String, String>, VerifiedFileBytes>()

    suspend fun plan(runId: String, projectId: Long): SandboxPlanResult {
        val run = get(runId)?.takeIf { it.projectId == projectId }
            ?: return SandboxPlanResult.Refused("لا توجد ملفات محجورة لهذا التشغيل في هذا المشروع: $runId")
        val (targets, problem) = targets(run)
        if (problem != null) return SandboxPlanResult.Refused(problem)
        stagedCurrent.clear()
        targets.forEach { t -> t.current?.let { stagedCurrent[runId to t.file.path] = it } }
        val diff = diff(runId, projectId, run.workspaceId)
        val prompt = buildString {
            appendLine("تطبيق ${targets.size} ملفاً من التشغيل $runId على المشروع (هذه كتابة محلية؛ لا يُرسل شيء إلى الخارج):")
            diff.forEach { appendLine(it) }
            appendLine("الحذف لا يُطبَّق. الملفات تُستبدل ذرّياً؛ أي فشل يُعيد الملفات كما كانت ويُبلَّغ عنه.")
        }
        return SandboxPlanResult.Ready(
            SandboxPlan(
                binding = binding(runId, run.workspaceId, targets),
                prompt = prompt,
                manifest = targets.map { SandboxManifestEntry(it.file.path, it.file.text.toByteArray().size, it.file.sha256) },
                runId = runId,
                manifestDigest = manifestDigest(targets),
                runnerId = null,
                runnerPolicyDigest = null,
                limits = com.example.domain.core.security.sandbox.SandboxResourceLimits(0, 0, 0, 0, 0, 0, 0)
            )
        )
    }

    override suspend fun refusalReason(runId: String, projectId: Long, workspaceId: String): String? {
        val run = own(runId, projectId, workspaceId) ?: return "لا توجد ملفات محجورة لهذا التشغيل في هذا المشروع: $runId"
        val (_, problem) = targets(run)
        return problem
    }

    /** All files or none: any write failure restores what was there — and verifies every restore step. */
    override suspend fun apply(
        runId: String,
        projectId: Long,
        workspaceId: String,
        principalId: String,
        approvedBinding: String?
    ): Result<String> = applyMutex.withLock {
        val run = own(runId, projectId, workspaceId)
            ?: return@withLock Result.failure(ApplyException("لا توجد ملفات محجورة لهذا التشغيل في هذا المشروع والمساحة", RestoreState.NotNeeded))
        if (run.principalId != principalId) {
            return@withLock Result.failure(ApplyException("مخرجات هذا التشغيل تخص هوية أخرى", RestoreState.NotNeeded))
        }
        audit?.let { it("APPLY_REQUESTED run=$runId files=${run.files.size} principal=$principalId workspace=$workspaceId project=$projectId") }
        val (targets, problem) = targets(run)
        if (problem != null) {
            audit?.let { it("APPLY_REFUSED run=$runId reason=$problem") }
            return@withLock Result.failure(ApplyException(problem, RestoreState.NotNeeded))
        }
        if (approvedBinding != binding(runId, workspaceId, targets)) {
            audit?.let { it("APPLY_REFUSED run=$runId reason=content-changed-after-approval") }
            return@withLock Result.failure(ApplyException("تغيّر المحتوى أو الوجهة بعد الموافقة", RestoreState.NotNeeded))
        }
        val previous = targets.map { it to currentText(it) }
        previous.firstOrNull { (t, text) -> t.current != null && text == null }?.let { (t, _) ->
            return@withLock Result.failure(ApplyException("الملف الحالي غير نصي، لا يُستبدل: ${t.file.path}", RestoreState.NotNeeded))
        }
        val outcome = withContext(NonCancellable) { writeAll(runId, projectId, previous) }
        when (outcome.restoreState) {
            RestoreState.NotNeeded -> {
                synchronized(runs) { runs.remove(runId) }
                stagedCurrent.keys.removeAll { it.first == runId }
                Result.success("طُبّقت ${previous.size} ملفات: " + previous.joinToString { it.first.file.path })
            }
            else -> Result.failure(ApplyException(outcome.message, outcome.restoreState))
        }
    }

    private class WriteOutcome(val message: String, val restoreState: RestoreState)

    /** Writes every file atomically; on the first failure restores the ones already written — once — and
     * verifies each restore step against the workspace. */
    private suspend fun writeAll(runId: String, projectId: Long, previous: List<Pair<Target, String?>>): WriteOutcome {
        val written = mutableListOf<Pair<Target, String?>>()
        for ((target, before) in previous) {
            when (val w = storage.writeFileAtomic(projectId, target.file.path, target.file.text)) {
                is Outcome.Success -> written += target to before
                else -> {
                    val reason = (w as? Outcome.Error)?.failure?.toString() ?: "فشلت الكتابة"
                    audit?.let { it("APPLY_WRITE_FAILED run=$runId path=${target.file.path} reason=$reason") }
                    val steps = rollbackSteps(runId, projectId, written)
                    val failed = steps.filter { !it.restored }
                    val state = if (failed.isEmpty()) RestoreState.Restored else RestoreState.Partial(failed)
                    audit?.let { it("ROLLBACK_DONE run=$runId restored=${failed.isEmpty()}") }
                    val tail = if (failed.isEmpty()) "أُعيدت الملفات كما كانت (تُحقّق من كل ملف)."
                    else "تعذّرت استعادة بعض الملفات — قد يكون المشروع في حالة غير مكتملة: " +
                        failed.joinToString { "${it.path} (${it.detail})" }
                    return WriteOutcome("فشل تطبيق الملفات ($reason)؛ $tail", state)
                }
            }
        }
        return WriteOutcome("", RestoreState.NotNeeded)
    }

    private suspend fun rollbackSteps(runId: String, projectId: Long, written: List<Pair<Target, String?>>): List<WorkspaceStoragePort.RestoreStep> {
        val steps = mutableListOf<WorkspaceStoragePort.RestoreStep>()
        for ((target, before) in written.asReversed()) {
            val outcome = if (before == null) storage.deleteFile(projectId, target.file.path)
            else storage.writeFileAtomic(projectId, target.file.path, before)
            val ok = outcome is Outcome.Success && verifiedRestored(projectId, target, before)
            steps += WorkspaceStoragePort.RestoreStep(
                target.file.path, ok, if (ok) null else (outcome as? Outcome.Error)?.failure?.toString() ?: "التحقق بعد الاستعادة فشل"
            )
            audit?.let { it("ROLLBACK_STEP run=$runId path=${target.file.path} restored=$ok") }
        }
        return steps
    }

    /** A restore counts only when the workspace really holds the previous bytes (or no file) again. */
    private suspend fun verifiedRestored(projectId: Long, target: Target, before: String?): Boolean {
        val read = storage.openRegularFile(projectId, target.file.path, SandboxTransferPolicy.MAX_FILE_BYTES)
        return if (before == null) read is Outcome.Error && read.failure is com.example.domain.core.storage.StorageFailure.FileNotFound
        else read is Outcome.Success && read.value.sha256 == SandboxTransferPolicy.sha256(before)
    }

    private companion object {
        const val KEPT_RUNS = 8
    }
}

/** Minimal unified line diff (LCS), bounded: huge inputs show a summary instead of a diff. */
object LineDiff {
    private const val MAX_LINES = 3_000
    private const val MAX_SHOWN = 80

    fun unified(before: String, after: String, path: String): String {
        val a = before.lines()
        val b = after.lines()
        if (a.size > MAX_LINES || b.size > MAX_LINES) return "@@ $path: تغيير كبير (${a.size} ← ${b.size} سطراً) @@"
        val lcs = lcsTable(a, b)
        val ops = mutableListOf<String>()
        var i = 0
        var j = 0
        while (i < a.size || j < b.size) {
            when {
                i < a.size && j < b.size && a[i] == b[j] -> { i++; j++ }
                j < b.size && (i == a.size || lcs[i + 1][j] >= lcs[i][j + 1]) -> { ops += "+ ${b[j]}"; j++ }
                else -> { ops += "- ${a[i]}"; i++ }
            }
        }
        if (ops.isEmpty()) return ""
        val shown = ops.take(MAX_SHOWN)
        return buildString { append("--- a/").append(path).append('\n'); append("+++ b/").append(path).append('\n'); shown.forEach { appendLine(it) } }
            .trimEnd('\n') + if (ops.size > MAX_SHOWN) "\n… (+${ops.size - MAX_SHOWN} سطراً)" else ""
    }

    private fun lcsTable(a: List<String>, b: List<String>): Array<IntArray> {
        val n = a.size
        val m = b.size
        val table = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
            table[i][j] = if (a[i] == b[j]) table[i + 1][j + 1] + 1 else maxOf(table[i + 1][j], table[i][j + 1])
        }
        return table
    }
}
