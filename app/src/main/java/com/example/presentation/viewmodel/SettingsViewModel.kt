package com.example.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.application.execution.ExecutionHost
import com.example.application.workspace.WorkspaceRuntimeService
import com.example.domain.core.network.NetworkPolicy
import com.example.domain.core.task.AutonomyPolicy
import com.example.domain.core.workspace.Workspace
import com.example.presentation.state.UnsavedWork
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ============================================================================
 * SettingsViewModel — the SETTINGS feature ViewModel (ADR-6 slice 1, Design
 * Closure 2026 UI-redesign track)
 * ============================================================================
 *
 * GAP-19/21 (Design Closure 2026 — ADR-6 "تفكيك تدريجي متزامن"): the
 * multi-workspace manager leaves the MainViewModel and gets its OWN feature
 * ViewModel, following the TasksViewModel (GAP-11) and FilesViewModel
 * precedents. It owns the workspace-management mutations:
 *
 *  - switchWorkspace / createWorkspace / renameWorkspace (PHASE 5) /
 *    updateNetworkPolicy / updateAutonomyPolicy — every mutation goes through
 *    the AUTHORITATIVE [WorkspaceRuntimeService] (persisted columns +
 *    transactional switch, REPAIR ORDER §20/§GAP-16 semantics), never
 *    through UI-local state.
 *
 * PHASE 5 (Contract V1.2 §4.4 / §8 — P5-F4):
 *  - Pre-switch execution check (§4.4.B, OD-P5-03): BEFORE a workspace
 *    switch the ViewModel inspects the executions attributed to the CURRENT
 *    workspace ONLY ([ExecutionHost.executionsFor] — a snapshot) and never
 *    shows or infers any other workspace's execution state. When an
 *    execution is live the switch is held as a PENDING decision the user
 *    confirms explicitly; the confirmation states what is proven (the
 *    invocation stays bound to its pinned original context and is not
 *    re-bound to the new workspace — StudioViewModelFunctionalClosureTest
 *    "a mid-execution workspace switch … keeps the pinned turn") and nothing
 *    more. There is NO per-workspace execution indicator.
 *  - Unsaved work (§8): the switch asks for an explicit confirmation when
 *    the owning features report unsaved work (Composer draft, attachment
 *    drafts, an import in flight, Artifact Canvas edits). The snapshot comes
 *    from the feature owners through [unsavedWorkProvider] (composition-root
 *    wiring); this ViewModel never reads another feature's state itself.
 *  - Workspace rename (§4.4.C): validated (non-blank, bounded length),
 *    routed through [WorkspaceRuntimeService.renameWorkspace]; the name
 *    lands in the switcher and the top bar through the authoritative flows;
 *    identity and content never change; no DataStore key is involved. The
 *    typed draft is OWNED here (§8 — rename-dialog input is unsaved work):
 *    the dialog is stateless, so the draft survives an Activity recreation.
 *
 * Deliberately NOT moved (documented deferral, next ADR-6 slices):
 *  - setNetworkPolicy — the SESSION network policy is an execution-time
 *    input consumed by MainViewModel's decision/execution paths; it moves
 *    with the StudioViewModel/decision decomposition.
 *  - provisionLocalSemanticModel — semanticModelReady is shared read state
 *    (Knowledge/Explorer); it moves with the KnowledgeViewModel slice.
 */
class SettingsViewModel(
    private val workspaceRuntimeService: WorkspaceRuntimeService,
    /**
     * PHASE 5 (P5-F4) TEST SEAM: the live executions attributed to a workspace
     * (a SNAPSHOT — [ExecutionHost.executionsFor]). Production default is the
     * real host; tests inject a controllable count.
     */
    private val activeExecutionsForWorkspace: (workspaceId: String) -> Int = { id -> ExecutionHost.executionsFor(id).size },
    /** PHASE 5 (P5-F4) — the owning features' unsaved-work snapshot (null = none wired). */
    private val unsavedWorkProvider: (() -> UnsavedWork)? = null
) : ViewModel() {

    /**
     * PHASE 5 (P5-F4): late-bound unsaved-work snapshot from the OWNING
     * feature ViewModels (Studio, Chat capabilities). The composition root
     * (MainActivity) attaches it once those activity-scoped ViewModels exist;
     * this ViewModel never reads their state directly.
     */
    private var attachedUnsavedWorkProvider: (() -> UnsavedWork)? = null

    fun attachUnsavedWorkProvider(provider: () -> UnsavedWork) {
        attachedUnsavedWorkProvider = provider
    }

    private fun unsavedWorkSnapshot(): UnsavedWork =
        runCatching { (attachedUnsavedWorkProvider ?: unsavedWorkProvider)?.invoke() }.getOrNull() ?: UnsavedWork.NONE

    /**
     * PHASE 5 (§4.4.B / §8): a workspace switch held for an explicit user
     * decision — because executions are live in the CURRENT workspace and/or
     * unsaved work would be discarded. Never a silent switch, never a
     * per-workspace indicator.
     */
    data class PendingWorkspaceSwitch(
        val targetWorkspaceId: String,
        val targetWorkspaceName: String,
        /** Live executions in the CURRENT workspace at the time of the request (never another workspace's). */
        val activeExecutionCount: Int,
        val unsavedWork: UnsavedWork,
        /** Non-null when the held action is CREATING the target (which also switches to it). */
        val createDescription: String? = null
    )

    /** This feature's own transient surface state (errors from mutations). */
    data class SettingsUiState(
        val errorMessage: String? = null,
        val isSwitchingWorkspace: Boolean = false,
        /** PHASE 5 (P5-F4): a switch awaiting the user's explicit decision. */
        val pendingWorkspaceSwitch: PendingWorkspaceSwitch? = null,
        /** PHASE 5 (P5-F4): the workspace whose rename dialog is open (null = closed). */
        val renamingWorkspaceId: String? = null,
        /**
         * PHASE 5 (P5-F4, §8): the rename draft — the user's typed input, owned
         * here so it survives an Activity recreation and the dialog's own
         * popup lifetime (never dropped silently). Null while no rename is open.
         */
        val renameDraft: String? = null,
        /** PHASE 5 (P5-F4): honest rejection of a rename attempt (durable key). */
        val renameRejection: String? = null,
        /** PHASE 5 (P5-F4): the last rename that succeeded (dismissed by the screen). */
        val renameSuccess: String? = null
    )

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    /** The full workspace registry (live, Room-backed). */
    val allWorkspaces: StateFlow<List<Workspace>> = workspaceRuntimeService.allWorkspaces

    /** The active workspace (live, authoritative). */
    val activeWorkspace: StateFlow<Workspace?> = workspaceRuntimeService.activeWorkspace

    /**
     * Requests a switch to [workspaceId]. GAP-16 semantics live in the
     * service: the switch is transactional and reconciles the pinned
     * execution session; the UI flag here only disables the row mid-switch.
     *
     * PHASE 5 (§4.4.B): the request is HELD as a pending decision when
     * executions are live in the CURRENT workspace or unsaved work exists;
     * [confirmPendingSwitch] performs it, [cancelPendingSwitch] drops it.
     * The service returns false for a MISSING target row (graceful, no
     * throw) — the VM surfaces that outcome honestly instead of failing
     * silently.
     */
    fun switchWorkspace(workspaceId: String) {
        val current = activeWorkspace.value
        val currentExecutions = current?.let { runCatching { activeExecutionsForWorkspace(it.id) }.getOrDefault(0) } ?: 0
        val unsaved = unsavedWorkSnapshot()
        if (currentExecutions > 0 || unsaved.isPresent) {
            val targetName = allWorkspaces.value.firstOrNull { it.id == workspaceId }?.name ?: workspaceId
            _state.update {
                it.copy(
                    pendingWorkspaceSwitch = PendingWorkspaceSwitch(
                        targetWorkspaceId = workspaceId,
                        targetWorkspaceName = targetName,
                        activeExecutionCount = currentExecutions,
                        unsavedWork = unsaved
                    )
                )
            }
            return
        }
        performSwitch(workspaceId)
    }

    /** §4.4.B.3: the user's explicit decision — performs the held switch. */
    fun confirmPendingSwitch() {
        val pending = _state.value.pendingWorkspaceSwitch ?: return
        _state.update { it.copy(pendingWorkspaceSwitch = null) }
        val description = pending.createDescription
        if (description != null) performCreate(pending.targetWorkspaceName, description)
        else performSwitch(pending.targetWorkspaceId)
    }

    /** The user stays in the current workspace; nothing changes. */
    fun cancelPendingSwitch() {
        _state.update { it.copy(pendingWorkspaceSwitch = null) }
    }

    private fun performSwitch(workspaceId: String) {
        viewModelScope.launch {
            _state.update { it.copy(isSwitchingWorkspace = true) }
            runCatching { workspaceRuntimeService.switchWorkspace(workspaceId) }
                .onSuccess { switched ->
                    if (!switched) {
                        _state.update {
                            it.copy(errorMessage = "تعذر تبديل مساحة العمل: المساحة غير موجودة أو غير متاحة.")
                        }
                    }
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(errorMessage = "تعذر تبديل مساحة العمل: ${e.localizedMessage}")
                    }
                }
            _state.update { it.copy(isSwitchingWorkspace = false) }
        }
    }

    /** Creates a new workspace (its own sandbox project + budget + memory). */
    fun createWorkspace(name: String, description: String) {
        if (name.isBlank()) return
        // Creating also switches (GAP-16), so §8 applies exactly as for a switch.
        val current = activeWorkspace.value
        val currentExecutions = current?.let { runCatching { activeExecutionsForWorkspace(it.id) }.getOrDefault(0) } ?: 0
        val unsaved = unsavedWorkSnapshot()
        if (currentExecutions > 0 || unsaved.isPresent) {
            _state.update {
                it.copy(pendingWorkspaceSwitch = PendingWorkspaceSwitch("", name, currentExecutions, unsaved, description))
            }
            return
        }
        performCreate(name, description)
    }

    private fun performCreate(name: String, description: String) {
        viewModelScope.launch {
            runCatching { workspaceRuntimeService.createWorkspace(name = name, description = description) }
                .onFailure { e ->
                    _state.update {
                        it.copy(errorMessage = "تعذر إنشاء مساحة العمل: ${e.localizedMessage}")
                    }
                }
        }
    }

    // ------------------------------------------------------------------
    // PHASE 5 (Contract V1.2 §4.4.C — P5-F4): Workspace rename
    // ------------------------------------------------------------------

    /** The longest workspace name the rename accepts (guard, not a product rule). */
    private val maxWorkspaceNameLength: Int = 80

    /**
     * Bumped whenever the dialog is opened, closed or its draft changes. A
     * save that completes under an older revision must not touch the dialog:
     * no stale rejection, and no newer draft is closed or dropped.
     */
    private var renameRevision = 0

    /**
     * Opens (workspaceId != null) or closes (null) the rename dialog. Opening
     * seeds the draft with the workspace's CURRENT name from the authoritative
     * registry; the dialog itself is stateless and edits the draft through
     * [updateRenameDraft].
     */
    fun startRename(workspaceId: String?) {
        renameRevision++
        if (workspaceId == null) {
            _state.update { it.copy(renamingWorkspaceId = null, renameDraft = null, renameRejection = null) }
            return
        }
        val currentName = allWorkspaces.value.firstOrNull { it.id == workspaceId }?.name ?: ""
        _state.update { it.copy(renamingWorkspaceId = workspaceId, renameDraft = currentName, renameRejection = null) }
    }

    /**
     * Records the typed draft (bounded by the dialog's input cap; typing
     * clears a previous rejection). Ignored while no rename is open.
     */
    fun updateRenameDraft(value: String) {
        if (_state.value.renamingWorkspaceId == null) return
        if (value != _state.value.renameDraft) renameRevision++
        _state.update {
            it.copy(
                renameDraft = value.take(com.example.presentation.state.RenameWorkspaceDraft.INPUT_CAP),
                renameRejection = null
            )
        }
    }

    /**
     * Renames a workspace through the authoritative service. The name is
     * validated (trimmed, non-blank, bounded); a rejection is reported as a
     * durable key the screen resolves and the DRAFT IS KEPT for the user to
     * fix. Identity (the id) and content are untouched; the new name reaches
     * the switcher and the top bar through the service's own flows.
     */
    fun renameWorkspace(workspaceId: String, newName: String) {
        val trimmed = newName.trim()
        val rejection = when {
            trimmed.isEmpty() -> "set_vm_rename_blank"
            trimmed.length > maxWorkspaceNameLength -> "set_vm_rename_too_long"
            else -> null
        }
        if (rejection != null) {
            _state.update { it.copy(renameRejection = rejection) }
            return
        }
        val revision = renameRevision
        viewModelScope.launch {
            val ok = runCatching { workspaceRuntimeService.renameWorkspace(workspaceId, trimmed) }.getOrElse { false }
            if (revision != renameRevision) {
                // The rename itself is durable; only confirm it.
                if (ok) _state.update { it.copy(renameSuccess = trimmed) }
            } else if (ok) {
                _state.update { it.copy(renamingWorkspaceId = null, renameDraft = null, renameRejection = null, renameSuccess = trimmed) }
            } else {
                _state.update { it.copy(renameRejection = "set_vm_rename_failed") }
            }
        }
    }

    fun dismissRenameRejection() {
        _state.update { it.copy(renameRejection = null) }
    }

    fun dismissRenameSuccess() {
        _state.update { it.copy(renameSuccess = null) }
    }

    /**
     * Updates the persisted network policy of the ACTIVE workspace — the
     * egress-governing authority (every governed client consults it).
     */
    fun updateWorkspaceNetworkPolicy(policy: NetworkPolicy) {
        viewModelScope.launch {
            runCatching { workspaceRuntimeService.updateNetworkPolicy(policy) }
                .onFailure { e ->
                    _state.update {
                        it.copy(errorMessage = "تعذر تحديث سياسة الشبكة: ${e.localizedMessage}")
                    }
                }
        }
    }

    /**
     * REPAIR ORDER §20 — updates the AUTHORITATIVE autonomy policy
     * (persisted column consumed by the execution pipeline). MainViewModel
     * keeps only a DISPLAY mirror synced from the authoritative flow, so
     * this mutation previously living there is gone for good.
     */
    fun setAutonomyPolicy(policy: AutonomyPolicy) {
        viewModelScope.launch {
            runCatching { workspaceRuntimeService.updateAutonomyPolicy(policy) }
                .onFailure { e ->
                    _state.update {
                        it.copy(errorMessage = "تعذر تحديث سياسة الاستقلالية: ${e.localizedMessage}")
                    }
                }
        }
    }

    fun dismissError() {
        _state.update { it.copy(errorMessage = null) }
    }
}
