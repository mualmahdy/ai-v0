package com.example.presentation.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.application.artifacts.ArtifactService
import com.example.application.execution.AgentExecutionForegroundService
import com.example.application.execution.ExecutionHost
import com.example.application.execution.ExecutionInspectionService
import com.example.application.operation.OperationRegistry
import com.example.application.orchestration.AgentOrchestrator
import com.example.domain.core.context.ResourceScope
import com.example.domain.core.task.TaskLifecycleState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * ============================================================================
 * ExecutionDetailViewModel — D-FIW-8 (FIW Stage 4: the unified execution
 * center)
 * ============================================================================
 *
 * The ONE control surface for a single execution (keyed by taskId — the
 * ExecutionHost registry key and the tasks row id). It aggregates through
 * [ExecutionInspectionService] (read-only) and exposes only the controls
 * with a REAL backing operation:
 *
 *  - RESUME  → [AgentOrchestrator.resumeTask] (durable checkpoint restore +
 *              idempotency-ledger replay — the same authority the Tasks
 *              board uses).
 *  - CANCEL  → [OperationRegistry.requestCancellation] + [ExecutionHost.cancel]
 *              + the foreground-service stop (the same triple the chat
 *              surface's cancelExecution applies — order-preserving).
 *
 * There is deliberately NO "Retry" action: the task model has no fresh-
 * execution retry operation (attempt increments only through resume), and
 * an action without a backend is forbidden.
 *
 * The snapshot refreshes when the live registry changes for this task and
 * (while live) on a 2s bounded poll that picks up the task-row progress the
 * orchestrator persists — read-only, never a write of its own.
 */
class ExecutionDetailViewModel(
    private val inspection: ExecutionInspectionService,
    private val orchestrator: AgentOrchestrator?,
    private val operationRegistry: OperationRegistry?,
    private val appContext: Context?,
    private val artifactService: ArtifactService? = null,
    /**
     * D-FIW-8 continuation — the ACTIVE workspace scope (null = no
     * workspace yet / legacy build): the detail load is workspace-gated so
     * another workspace's execution is an honest not-found, never a leak.
     */
    private val activeWorkspaceId: suspend () -> String? = { null },
    private val taskId: String
) : ViewModel() {

    data class UiState(
        val isLoading: Boolean = true,
        val notFound: Boolean = false,
        val snapshot: ExecutionInspectionService.ExecutionDetailSnapshot? = null,
        val isResuming: Boolean = false,
        val message: String? = null,
        val preview: ArtifactPreview? = null,
        /** Set once at construction: whether a real orchestrator is wired. */
        val orchestratorAvailable: Boolean = true
    ) {
        val isLive: Boolean get() = snapshot?.isLive == true

        /** The honest, derived control availability (never a static guess). */
        val canResume: Boolean
            get() {
                val snap = snapshot ?: return false
                if (isLive || isResuming) return false
                if (!orchestratorAvailable) return false
                val state = runCatching { TaskLifecycleState.valueOf(snap.task.lifecycleState) }
                    .getOrNull()
                return state != null && state in TaskLifecycleState.RESUMABLE
            }
        val canCancel: Boolean get() = isLive && !isResuming
    }

    private val _state = MutableStateFlow(UiState(orchestratorAvailable = orchestrator != null))
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        refresh()
        // Registry-driven refresh: the transition into/out of "live" for
        // THIS task (launch elsewhere, cancel, completion) re-reads the
        // final persisted state.
        viewModelScope.launch {
            var lastLive: Boolean? = null
            ExecutionHost.activeExecutions.collect { live ->
                val nowLive = live.containsKey(taskId)
                if (nowLive != lastLive) {
                    lastLive = nowLive
                    refresh()
                }
            }
        }
        // While live: a bounded poll reads the task-row progress the kernel
        // persists (currentStepIndex / state / tokens). While idle this
        // ticker only checks a boolean and sleeps — no writes, no queries.
        viewModelScope.launch {
            while (isActive) {
                if (_state.value.isLive) {
                    refresh()
                    delay(2_000)
                } else {
                    delay(5_000)
                }
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            val scope = runCatching { activeWorkspaceId() }.getOrNull()
            val snapshot = runCatching { inspection.executionDetail(taskId, scope) }.getOrNull()
            _state.value = _state.value.copy(
                isLoading = false,
                notFound = snapshot == null,
                snapshot = snapshot
            )
        }
    }

    /**
     * Resume through the durable-execution authority. Events flow through
     * the orchestrator's telemetry bus (the same as the Tasks board path);
     * when the flow completes the snapshot re-reads the persisted outcome.
     */
    fun resume() {
        val orchestrator = orchestrator ?: return
        if (_state.value.isResuming || _state.value.canResume.not()) return
        _state.value = _state.value.copy(isResuming = true, message = null)
        viewModelScope.launch {
            try {
                val error = runCatching {
                    orchestrator.resumeTask(taskId).collect { /* telemetry bus owns the events */ }
                }.exceptionOrNull()
                _state.value = _state.value.copy(
                    isResuming = false,
                    message = error?.let { "تعذّر الاستئناف: ${it.message ?: "خطأ غير معروف"}" }
                        ?: "انتهى الاستئناف — الحالة أدناه هي آخر ما دُوّن فعلياً."
                )
            } finally {
                refresh()
            }
        }
    }

    /**
     * Cancel mirrors the chat surface's proven triple: the registry request
     * (cooperative), the host kill (authoritative), and the foreground
     * service stop. No-op when not live — never a fake success.
     */
    fun cancel() {
        if (!_state.value.canCancel) return
        operationRegistry?.requestCancellation(taskId)
        ExecutionHost.cancel(taskId)
        appContext?.let { runCatching { AgentExecutionForegroundService.stop(it) } }
        refresh()
    }

    fun dismissMessage() {
        _state.value = _state.value.copy(message = null)
    }

    /**
     * A TEXT preview of one produced artifact (scope-AUTHORIZED through the
     * real [ArtifactService.readContent]; bounded). Binary/unknown types
     * render their honest reason — never a lossy decode.
     */
    data class ArtifactPreview(
        val artifactId: String,
        val title: String,
        val text: String?,
        val unavailableReason: String?
    )

    fun previewArtifact(artifactId: String) {
        val artifactService = artifactService ?: return
        val snap = _state.value.snapshot ?: return
        val context = snap.context
        val artifact = snap.artifacts.firstOrNull { it.id == artifactId } ?: return
        if (context == null) {
            _state.value = _state.value.copy(
                preview = ArtifactPreview(
                    artifactId = artifactId,
                    title = artifact.name,
                    text = null,
                    unavailableReason = "لا يمكن التحقق من نطاق الوصول لهذا المخرج (لا سياق تنفيذ معروف)."
                )
            )
            return
        }
        viewModelScope.launch {
            val scope = ResourceScope.Task(
                workspaceId = context.workspaceId,
                projectId = context.projectId,
                sessionId = context.sessionId,
                taskId = context.taskId.value
            )
            val bytes = runCatching { artifactService.readContent(scope, artifactId) }.getOrNull()
            val mime = artifact.mimeType ?: ""
            val isTextual = mime.startsWith("text/") ||
                mime.equals("application/json", ignoreCase = true) ||
                listOf("md", "txt", "json", "csv", "kt", "java", "py", "js", "ts", "xml", "yml", "yaml", "sh", "sql", "html", "css")
                    .any { artifact.name.endsWith(".$it", ignoreCase = true) }
            val preview = when {
                bytes == null -> ArtifactPreview(
                    artifactId = artifactId,
                    title = artifact.name,
                    text = null,
                    unavailableReason = "تعذّر قراءة محتوى المخرج (غير موجود أو خارج النطاق المصرّح به)."
                )
                !isTextual -> ArtifactPreview(
                    artifactId = artifactId,
                    title = artifact.name,
                    text = null,
                    unavailableReason = "هذا النوع ($mime) غير قابل للمعاينة النصية — افتحه من شاشة الملفات أو بطاقة المخرج في المحادثة."
                )
                else -> ArtifactPreview(
                    artifactId = artifactId,
                    title = artifact.name,
                    text = runCatching { String(bytes, Charsets.UTF_8) }.getOrNull()
                        ?.take(8_000),
                    unavailableReason = null
                )
            }
            _state.value = _state.value.copy(preview = preview)
        }
    }

    fun dismissPreview() {
        _state.value = _state.value.copy(preview = null)
    }
}
