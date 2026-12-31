package com.example.infrastructure.tools

import com.example.domain.core.Outcome
import com.example.domain.core.security.sandbox.SandboxOutputPort
import com.example.domain.core.security.sandbox.SandboxPlan
import com.example.domain.core.security.sandbox.SandboxPlanResult
import com.example.domain.core.security.sandbox.SandboxTransferPolicy
import com.example.domain.ports.storage.WorkspaceStoragePort
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import kotlin.io.encoding.Base64

/**
 * Quarantine for files a run created or changed (§A3). Nothing reaches the
 * workspace until [apply] with its own content-bound approval. Deletions are
 * never applied. In memory only: a restart discards the quarantine.
 */
class SandboxOutputStaging(private val storage: WorkspaceStoragePort) : SandboxOutputPort {

    /** [baseline] = hash of the workspace file that was sent, null for a new file. */
    class StagedFile(val path: String, val text: String, val sha256: String, val baseline: String?)
    class StagedRun(val projectId: Long, val files: List<StagedFile>, val rejected: List<String>)

    private val runs = LinkedHashMap<String, StagedRun>()
    private val applyMutex = Mutex()

    fun get(runId: String): StagedRun? = synchronized(runs) { runs[runId] }

    /** Validates runner-supplied outputs. [sent] maps each uploaded path to its hash. */
    fun stage(runId: String, projectId: Long, outputs: JSONArray, sent: Map<String, String>): StagedRun {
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
                    bytes.size > SandboxTransferPolicy.MAX_FILE_BYTES -> "أكبر من 1MB"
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
        val run = StagedRun(projectId, accepted, rejected)
        synchronized(runs) {
            if (accepted.isNotEmpty()) runs[runId] = run
            while (runs.size > KEPT_RUNS) runs.remove(runs.keys.first())
        }
        return run
    }

    /** Current workspace bytes of every target, or the reason they can't be replaced. */
    private suspend fun targets(run: StagedRun): Pair<List<Pair<StagedFile, ByteArray?>>, String?> {
        val result = mutableListOf<Pair<StagedFile, ByteArray?>>()
        for (file in run.files) {
            if (storage.realRelativePath(run.projectId, file.path) != file.path) {
                return result to "المسار يمر عبر رابط: ${file.path}"
            }
            val current = if (!storage.fileExists(run.projectId, file.path)) null else {
                (storage.readFileBytes(run.projectId, file.path) as? Outcome.Success)?.value
                    ?: return result to "تعذّرت قراءة: ${file.path}"
            }
            if (file.baseline == null && current != null) {
                return result to "ملف موجود لم يُرسل إلى المشغّل، لا يُستبدل: ${file.path}"
            }
            if (file.baseline != null && current?.let { SandboxTransferPolicy.sha256(it) } != file.baseline) {
                return result to "تغيّر الملف في المشروع بعد إرساله: ${file.path}"
            }
            result += file to current
        }
        return result to null
    }

    private fun binding(runId: String, targets: List<Pair<StagedFile, ByteArray?>>) = SandboxTransferPolicy.sha256(
        targets.joinToString("", prefix = runId) { (file, current) ->
            "${file.path.length}:${file.path}${file.sha256}${current?.let { SandboxTransferPolicy.sha256(it) } ?: "-"}"
        }
    )

    suspend fun plan(runId: String, projectId: Long): SandboxPlanResult {
        val run = get(runId)?.takeIf { it.projectId == projectId }
            ?: return SandboxPlanResult.Refused("لا توجد ملفات محجورة لهذا التشغيل: $runId")
        val (targets, problem) = targets(run)
        if (problem != null) return SandboxPlanResult.Refused(problem)
        val prompt = "تطبيق ${targets.size} ملفاً من التشغيل $runId على المشروع:\n" + targets.joinToString("\n") { (f, current) ->
            val change = if (current == null) "جديد" else "تعديل (${current.size} ← ${f.text.toByteArray().size} بايت)"
            "• ${f.path} — $change — ${f.sha256.take(12)}"
        } + targets.firstOrNull()?.first?.let { "\n---\n" + it.path + ":\n" + it.text.take(1200) }.orEmpty()
        return SandboxPlanResult.Ready(SandboxPlan(binding(runId, targets), prompt, emptyList()))
    }

    /** All files or none: any write failure restores what was there. */
    override suspend fun apply(runId: String, projectId: Long, approvedBinding: String?): Result<String> =
        applyMutex.withLock {
            val run = get(runId)?.takeIf { it.projectId == projectId }
                ?: return@withLock Result.failure(IllegalStateException("لا توجد ملفات محجورة: $runId"))
            val (targets, problem) = targets(run)
            if (problem != null) return@withLock Result.failure(IllegalStateException(problem))
            if (approvedBinding != binding(runId, targets)) {
                return@withLock Result.failure(IllegalStateException("تغيّر المحتوى بعد الموافقة"))
            }
            val previous = targets.map { (file, current) ->
                val text = current?.let {
                    decodeText(it) ?: return@withLock Result.failure(IllegalStateException("ملف غير نصي: ${file.path}"))
                }
                file to text
            }
            withContext(NonCancellable) {
                val written = mutableListOf<Pair<StagedFile, String?>>()
                for ((file, old) in previous) {
                    // Recorded before writing so a partial write is rolled back too.
                    written += file to old
                    if (storage.writeFile(projectId, file.path, file.text) is Outcome.Error) {
                        written.forEach { (f, before) ->
                            if (before == null) storage.deleteFile(projectId, f.path)
                            else storage.writeFile(projectId, f.path, before)
                        }
                        return@withContext Result.failure(IllegalStateException("فشلت الكتابة؛ أُعيدت الملفات كما كانت"))
                    }
                }
                synchronized(runs) { runs.remove(runId) }
                Result.success("طُبّقت ${written.size} ملفات: " + written.joinToString { it.first.path })
            }
        }

    private companion object {
        const val KEPT_RUNS = 8
    }
}
