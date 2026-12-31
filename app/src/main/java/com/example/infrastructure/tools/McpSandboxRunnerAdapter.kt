package com.example.infrastructure.tools

import com.example.domain.core.Outcome
import com.example.domain.core.rethrowIfCancellation
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerEvent
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerSubmission
import com.example.domain.ports.storage.WorkspaceStoragePort
import com.example.infrastructure.mcp.McpSession
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Text files of one project, bounded. Binary files are skipped, not corrupted. */
class ProjectSnapshot(val files: Map<String, String>, val skipped: List<String>)

suspend fun snapshotProject(storage: WorkspaceStoragePort, projectId: Long): ProjectSnapshot {
    val files = LinkedHashMap<String, String>()
    val skipped = mutableListOf<String>()
    var total = 0L
    val pending = ArrayDeque<String?>().apply { add(null) }
    while (pending.isNotEmpty()) {
        currentCoroutineContext().ensureActive()
        val entries = when (val listed = storage.listFiles(projectId, pending.removeFirst())) {
            is Outcome.Success -> listed.value
            else -> error("تعذّر سرد ملفات المشروع")
        }
        for (entry in entries) {
            if (entry.isDirectory) {
                if (entry.relativePath.substringAfterLast('/') !in SKIPPED_DIRS) pending.add(entry.relativePath)
                continue
            }
            total += entry.sizeBytes
            check(files.size < MAX_FILES && total <= MAX_BYTES) {
                "المشروع أكبر من حد المشغّل ($MAX_FILES ملف / ${MAX_BYTES / 1024 / 1024}MB)"
            }
            val bytes = (storage.readFileBytes(projectId, entry.relativePath) as? Outcome.Success)?.value
            val text = bytes?.takeIf { data -> data.none { it == 0.toByte() } }?.let { data ->
                runCatching {
                    Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(data)).toString()
                }.getOrNull()
            }
            if (text == null) skipped.add(entry.relativePath) else files[entry.relativePath] = text
        }
    }
    return ProjectSnapshot(files, skipped)
}

private val SKIPPED_DIRS = setOf(".git", "node_modules", "build", ".gradle", "__pycache__")
private const val MAX_FILES = 300
private const val MAX_BYTES = 4L * 1024 * 1024

/**
 * run_code / run_tests on the external sandbox runner (tools/sandbox-runner).
 * Every run gets a fresh session (fresh directory) which is closed afterwards.
 * With no runner connected it delegates to [fallback], which refuses and audits.
 */
class McpSandboxRunnerAdapter(
    private val storage: WorkspaceStoragePort,
    private val newSession: suspend () -> McpSession?,
    private val fallback: IsolatedExecutionRunnerPort,
    private val audit: suspend (IsolatedExecutionRunnerPort.RunnerRequest, String) -> Unit = { _, _ -> }
) : IsolatedExecutionRunnerPort {

    private class Run(val session: McpSession, val request: IsolatedExecutionRunnerPort.RunnerRequest, val args: JSONObject) {
        val startedAt = System.currentTimeMillis()
    }

    private val runs = ConcurrentHashMap<String, Run>()

    override suspend fun submit(request: IsolatedExecutionRunnerPort.RunnerRequest): RunnerSubmission {
        val session = newSession() ?: return fallback.submit(request)
        val args = try {
            buildArguments(request)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            audit(request, "REFUSED: ${e.message}")
            return RunnerSubmission.Refused(e.message ?: "تعذّر تجهيز التشغيل")
        }
        val runId = "run_" + UUID.randomUUID()
        runs[runId] = Run(session, request, args)
        audit(request, "ACCEPTED: $runId")
        return RunnerSubmission.Accepted(runId)
    }

    private suspend fun buildArguments(request: IsolatedExecutionRunnerPort.RunnerRequest): JSONObject {
        val projectId = requireNotNull(request.projectId) { "لا يوجد مشروع مرتبط بالتشغيل" }
        val files = LinkedHashMap(snapshotProject(storage, projectId).files)
        val code = request.code
        val command = if (code != null) {
            val (name, run) = when (request.environmentSpec) {
                "python" -> "_aiv0_main.py" to "python3 _aiv0_main.py"
                "java" -> "_aiv0/Main.java" to "java _aiv0/Main.java"
                "kotlin" -> "_aiv0_main.main.kts" to "kotlinc -script _aiv0_main.main.kts"
                else -> throw IllegalArgumentException("لغة غير مدعومة: ${request.environmentSpec}")
            }
            files[name] = code
            run
        } else {
            val target = request.entryFile
            if (target.isNullOrBlank()) {
                "python3 -m unittest discover -v"
            } else {
                require(!target.startsWith("-")) { "هدف اختبار غير صالح" }
                "python3 -m unittest -v '" + target.replace("'", "'\\''") + "'"
            }
        }
        return JSONObject().put("command", command).put("files", JSONObject(files as Map<*, *>))
    }

    override fun events(runId: String): Flow<RunnerEvent> = flow {
        val run = runs[runId] ?: return@flow
        try {
            val result = run.session.callTool("run_command", run.args)
            result.text.lineSequence().forEach { emit(RunnerEvent.LogLine(runId, it)) }
            val exit = EXIT_LINE.find(result.text)?.groupValues?.get(1)?.toIntOrNull()
            val event = when {
                !result.isError && exit == 0 ->
                    RunnerEvent.Completed(runId, 0, emptyList(), System.currentTimeMillis() - run.startedAt)
                !result.isError && TIMEOUT_LINE.containsMatchIn(result.text) ->
                    RunnerEvent.TimedOut(runId, run.request.timeoutMs)
                else -> RunnerEvent.Failed(runId, exit, "فشل التشغيل (exit ${exit ?: "?"})")
            }
            audit(run.request, "FINISHED: $runId exit=$exit")
            emit(event)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            audit(run.request, "FAILED: $runId ${e.message}")
            emit(RunnerEvent.Failed(runId, null, "تعذّر الاتصال بالمشغّل: ${e.message}"))
        } finally {
            runs.remove(runId)
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                runCatching { run.session.close() }
            }
        }
    }

    override suspend fun status(runId: String): IsolatedExecutionRunnerPort.RunnerStatus? {
        val run = runs[runId] ?: return null
        return IsolatedExecutionRunnerPort.RunnerStatus(runId, run.request, "RUNNING", run.startedAt, null, null, emptyList())
    }

    /** Closing the session makes the runner kill the command. */
    override suspend fun cancel(runId: String): Boolean {
        val run = runs.remove(runId) ?: return false
        run.session.close()
        return true
    }

    private companion object {
        val EXIT_LINE = Regex("""\[exit code (-?\d+), [0-9.]+s]\s*$""")
        val TIMEOUT_LINE = Regex("""\[timed out after [^\]]*]\s*$""")
    }
}
