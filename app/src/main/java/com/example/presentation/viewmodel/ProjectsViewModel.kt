package com.example.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.application.project.ProjectRuntimeService
import com.example.application.session.ConversationSessionService
import com.example.application.workspace.WorkspaceRuntimeService
import com.example.domain.core.project.Project
import com.example.domain.core.project.ProjectLifecycleState
import com.example.domain.core.uitext.ServiceMessageCodec
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * ============================================================================
 * ProjectsViewModel — the PROJECTS feature ViewModel (UI Design Closure,
 * phase B — defect D-01)
 * ============================================================================
 *
 * The workspace → project → session hierarchy was complete in the backend
 * (ProjectRuntimeService §27 lifecycle + WorkspaceRuntimeService.setActiveProject
 * with durable lastActiveProjectId scoping) but had NO UI surface at all —
 * the PROJECTS bottom-bar destination opened the Tasks board. This feature
 * ViewModel is the missing owner of that surface, following the ADR-6 rule
 * frozen since GAP-11/TasksViewModel: a new feature gets its OWN ViewModel —
 * nothing moves into the MainViewModel shell.
 *
 * OWNED here (single source of truth for this screen):
 *  - the ACTIVE-workspace project list (Room-backed flow, re-scoped with
 *    flatMapLatest semantics via collectLatest — the SessionsViewModel
 *    precedent: a workspace switch cancels the previous collector before the
 *    new one starts, so a stale workspace can never bleed in);
 *  - the CURRENT project mirror (the activeProjectId binding resolved
 *    through the REAL project row — an honest Project, not a workspace
 *    relabeled as a project, which is exactly what the old shell mirror
 *    was: defect D-02);
 *  - evidence-derived session count for the current project (one live
 *    ConversationSessionService flow — no fabricated metrics);
 *  - the mutations this surface offers: create / open(switch) / rename /
 *    archive / trash — every one routed through the AUTHORITATIVE services,
 *    never a local write.
 *
 * SCOPE-SAVE CONTRACT (the package's explicit requirement): switching the
 * active project goes through WorkspaceRuntimeService.setActiveProject — the
 * durable lastActiveProjectId column is written, so the choice survives
 * process death AND re-scopes every feature that observes the active
 * workspace (sessions, files, knowledge…).
 *
 * ERROR HONESTY: ProjectRuntimeService.lastError is the authoritative
 * rejection channel (duplicate names, invalid transitions, foreign refs);
 * every mutation surfaces it verbatim into this feature's own error channel
 * — no silent no-ops.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProjectsViewModel(
    private val projectRuntimeService: ProjectRuntimeService,
    private val workspaceRuntimeService: WorkspaceRuntimeService,
    private val conversationSessionService: ConversationSessionService,
    /**
     * CLOSURE §4.4: the transfer workflow surface (export/import/move/clone/
     * snapshot/restore). Null ⇒ the transfer UI is honestly UNAVAILABLE
     * (no fake buttons — the previous state was a fully hidden backend).
     */
    private val projectPackageService: com.example.application.transfer.ProjectPackageService? = null,
    private val projectTransferCoordinator: com.example.application.transfer.ProjectTransferCoordinator? = null,
    /**
     * PHASE 5 (P5-F1) TEST SEAM: overrides the lifecycle snapshot read
     * ([ProjectRuntimeService.listProjectsInState]) so a test can inject a
     * REAL read failure (an IOException) and exercise the section's honest
     * Error → Retry path. Null (production) ⇒ the authoritative service.
     */
    private val lifecycleSnapshotReader: (suspend (workspaceId: String, state: ProjectLifecycleState) -> List<Project>)? = null
) : ViewModel() {

    /**
     * PHASE 5 (Contract V1.2 §8 — applies to F1 too): late-bound unsaved-work
     * snapshot from the owning feature ViewModels (attached by the composition
     * root). A project switch that would discard unsaved work is HELD for an
     * explicit user decision.
     */
    private var unsavedWorkProvider: (() -> com.example.presentation.state.UnsavedWork)? = null

    fun attachUnsavedWorkProvider(provider: () -> com.example.presentation.state.UnsavedWork) {
        unsavedWorkProvider = provider
    }

    private fun unsavedWorkSnapshot(): com.example.presentation.state.UnsavedWork =
        runCatching { unsavedWorkProvider?.invoke() }.getOrNull() ?: com.example.presentation.state.UnsavedWork.NONE

    /**
     * PHASE 5 (§8): a project switch held because unsaved work would be
     * discarded — [openProject] for the target, [createProject] (the new
     * project is activated, which re-scopes every feature), or the
     * archive/trash of the CURRENT project (which clears the binding and
     * re-scopes every feature).
     */
    data class PendingProjectSwitch(
        val action: PendingAction,
        /** The target project; 0 for [PendingAction.CREATE] (not created yet — nothing is created while held). */
        val projectId: Long,
        val unsavedWork: com.example.presentation.state.UnsavedWork,
        /** CREATE only: the typed name/description, kept so the held request runs exactly as typed. */
        val targetName: String? = null,
        val targetDescription: String? = null
    ) {
        enum class PendingAction { OPEN, CREATE, ARCHIVE, TRASH }
    }

    private var heldProjectSwitch: PendingProjectSwitch? = null
    private val _pendingProjectSwitch = MutableStateFlow<PendingProjectSwitch?>(null)
    /** The project switch awaiting the user's explicit decision (null = none). */
    val pendingProjectSwitch: StateFlow<PendingProjectSwitch?> = _pendingProjectSwitch.asStateFlow()

    /** §8.1.2: the user confirms — the held project action runs. */
    fun confirmPendingProjectSwitch() {
        val pending = heldProjectSwitch ?: return
        clearPendingProjectSwitch()
        when (pending.action) {
            PendingProjectSwitch.PendingAction.OPEN -> openProject(pending.projectId, guardUnsavedWork = false)
            PendingProjectSwitch.PendingAction.CREATE ->
                performCreateProject(pending.targetName ?: return, pending.targetDescription ?: "")
            PendingProjectSwitch.PendingAction.ARCHIVE -> archiveProject(pending.projectId, guardUnsavedWork = false)
            PendingProjectSwitch.PendingAction.TRASH -> trashProject(pending.projectId, guardUnsavedWork = false)
        }
    }

    /** The user stays; nothing changes. */
    fun cancelPendingProjectSwitch() = clearPendingProjectSwitch()

    private fun clearPendingProjectSwitch() {
        heldProjectSwitch = null
        _pendingProjectSwitch.value = null
    }

    private fun holdForUnsavedWork(
        action: PendingProjectSwitch.PendingAction,
        projectId: Long,
        targetName: String? = null,
        targetDescription: String? = null
    ): Boolean {
        val unsaved = unsavedWorkSnapshot()
        if (!unsaved.isPresent) return false
        val pending = PendingProjectSwitch(action, projectId, unsaved, targetName, targetDescription)
        heldProjectSwitch = pending
        _pendingProjectSwitch.value = pending
        return true
    }

    /** CLOSURE §4.4: a snapshot the user can restore. */
    data class SnapshotEntry(
        val id: String,
        val label: String,
        val reason: String,
        val createdAtEpochMs: Long
    )

    data class ProjectsUiState(
        /** Honest loading flag until the first active-workspace landing. */
        val isLoading: Boolean = true,
        /** ACTIVE projects of the ACTIVE workspace (the only picker list — §27). */
        val projects: List<Project> = emptyList(),
        /** The workspace's activeProjectId resolved to a REAL Project row (null = no binding). */
        val currentProject: Project? = null,
        /** Live session count for the current project (evidence; null = no current project). */
        val currentProjectSessionCount: Int? = null,
        /** In-flight project id (open/switch button spinner). */
        val isSwitchingProjectId: Long? = null,
        /** Honest rejection/error channel (dismissed by the screen). */
        val errorMessage: String? = null,
        /** Success confirmation channel (dismissed by the screen). */
        val successMessage: String? = null,
        // ---- CLOSURE §4.4: transfer workflow state ----
        /** True while ANY transfer workflow is in flight (progress surface). */
        val isTransferring: Boolean = false,
        /** What is in flight (rendered inside the progress surface). */
        val transferProgressLabel: String? = null,
        /** The other workspaces a project may MOVE to. */
        val availableWorkspaces: List<com.example.domain.core.workspace.Workspace> = emptyList(),
        /** The current project's snapshots (restore surface). */
        val projectSnapshots: List<SnapshotEntry> = emptyList(),
        // ---- PHASE 5 (Contract V1.2 §4.1 — P5-F1): lifecycle visibility & restore ----
        /** ARCHIVED section expansion (user-toggled; opening loads a SNAPSHOT — never a live Flow). */
        val isArchivedSectionExpanded: Boolean = false,
        /** ARCHIVED projects of the ACTIVE workspace — a snapshot ([ProjectRuntimeService.listProjectsInState]). */
        val archivedProjects: List<Project> = emptyList(),
        val isArchivedLoading: Boolean = false,
        /** Durable envelope (ServiceMessageCodec) when the archived snapshot failed to load. */
        val archivedError: String? = null,
        /** TRASHED section expansion (snapshot semantics identical to the archived section). */
        val isTrashedSectionExpanded: Boolean = false,
        /** TRASHED projects of the ACTIVE workspace — a snapshot (§27: recoverable). */
        val trashedProjects: List<Project> = emptyList(),
        val isTrashedLoading: Boolean = false,
        /** Durable envelope when the trashed snapshot failed to load. */
        val trashedError: String? = null,
        /** P5-F1: the project whose restore is in flight (restore-button spinner). */
        val isRestoringProjectId: Long? = null
    )

    private val _state = MutableStateFlow(ProjectsUiState())
    val state: StateFlow<ProjectsUiState> = _state.asStateFlow()

    init {
        observeWorkspaceScope()
    }

    /**
     * Single flat-scope observation: the ACTIVE workspace drives both the
     * project list and the current-project mirror. collectLatest cancels the
     * previous scope's collectors on every workspace re-emission (which also
     * happens on every active-project switch, because setActiveProject
     * updates the activeWorkspace StateFlow) — the GAP-04 re-scope pattern.
     */
    private fun observeWorkspaceScope() {
        viewModelScope.launch {
            runCatching {
                workspaceRuntimeService.activeWorkspace.collectLatest { workspace ->
                    if (workspace == null) {
                        _state.update {
                            it.copy(
                                isLoading = false,
                                projects = emptyList(),
                                currentProject = null,
                                currentProjectSessionCount = null
                            )
                        }
                        return@collectLatest
                    }
                    // P5-F1: the lifecycle sections are scoped to ONE workspace. A
                    // WORKSPACE change (not a project-only re-emission) drops the
                    // previous workspace's snapshots and reloads the open sections
                    // under the new scope — another workspace's archived/trashed
                    // projects can never bleed in.
                    if (sectionWorkspaceId != workspace.id) {
                        sectionWorkspaceId = workspace.id
                        _state.update {
                            it.copy(
                                // Another workspace's project names are never
                                // displayed, not even for the one emission
                                // before the re-scoped list lands.
                                projects = emptyList(),
                                archivedProjects = emptyList(),
                                archivedError = null,
                                isArchivedLoading = false,
                                trashedProjects = emptyList(),
                                trashedError = null,
                                isTrashedLoading = false,
                                isRestoringProjectId = null
                            )
                        }
                        reloadOpenLifecycleSections()
                    }
                    // Resolve the binding to the REAL project row (honest
                    // mirror — never workspace data relabeled as a project).
                    val boundId = workspace.activeProjectId.takeIf { it > 0L }
                    val current = boundId?.let { projectRuntimeService.getProject(workspace.id, it) }
                    // PHASE 5 (5B-1 diagnosis): a SUPERSEDED emission's block can
                    // finish its Room read after collectLatest cancelled it and
                    // then write a STALE mirror over the newer block's write
                    // (the probe: binding 1→2→1, mirror=2). Cooperative
                    // cancellation before the write — a cancelled block never
                    // lands its mirror. (The stale mirror also made
                    // lifecycleMutation's wasActive decision wrong.)
                    ensureActive()
                    _state.update {
                        it.copy(
                            isLoading = false,
                            currentProject = current,
                            currentProjectSessionCount = null
                        )
                    }
                    // Two LIVE collectors for this scope; join both so the
                    // collectLatest body stays alive until re-scoped. The
                    // current-project mirror is RECOMPUTED from every live
                    // list emission (a rename inside the bound project
                    // reflects immediately — the mirror is never a stale
                    // one-shot read).
                    // PHASE 5 (5B-1 diagnosis — collector leak + last-writer race):
                    // these two collectors must be CHILDREN of THIS block. A bare
                    // `launch` here resolved to the enclosing viewModelScope, so
                    // superseding the block (every project/workspace switch)
                    // never cancelled them — each switch stacked another live
                    // Room collector and whichever emitted LAST wrote
                    // `projects`/`currentProject` (the probe: a stale bound=2
                    // collector writing the restored project as current). The
                    // coroutineScope below owns them: a re-scope cancels the
                    // previous scope's collectors before the new ones start.
                    coroutineScope {
                    val listJob = launch {
                        projectRuntimeService.observeActiveProjects(workspace.id).collect { list ->
                            ensureActive()
                            _state.update { state ->
                                val fromList = boundId?.let { id -> list.firstOrNull { p -> p.id == id } }
                                state.copy(
                                    projects = list,
                                    currentProject = fromList
                                        ?: state.currentProject?.takeIf { p -> p.id == boundId }
                                )
                            }
                        }
                    }
                    val sessionsJob = launch {
                        val pid = boundId ?: return@launch
                        runCatching {
                            conversationSessionService
                                .observeSessionsForProject(workspace.id, pid)
                                .collect { sessions ->
                                    _state.update { it.copy(currentProjectSessionCount = sessions.size) }
                                }
                        }
                    }
                    listJob.join()
                    sessionsJob.join()
                    }
                }
            }.onFailure { e ->
                _state.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = ServiceMessageCodec.encode("proj_vm_load_failed", listOf(e.localizedMessage ?: ""))
                    )
                }
            }
        }
    }

    /**
     * Creates a project and ACTIVATES it. Creation is delegated to
     * ProjectRuntimeService (transactional: row + sandbox root + name
     * collision checks); the activation is then routed through
     * WorkspaceRuntimeService.setActiveProject so the activeWorkspace
     * StateFlow mirror — every feature's re-scope trigger — actually moves.
     */
    fun createProject(name: String, description: String) {
        val workspace = workspaceRuntimeService.activeWorkspace.value
        if (workspace == null) {
            _state.update { it.copy(errorMessage = ServiceMessageCodec.encode("proj_vm_create_no_workspace")) }
            return
        }
        if (name.isBlank()) {
            _state.update { it.copy(errorMessage = ServiceMessageCodec.encode("proj_vm_create_name_required")) }
            return
        }
        // PHASE 5 (§8): the new project is ACTIVATED, which re-scopes Studio —
        // hold the whole request (nothing is created yet) for an explicit
        // decision when unsaved work would be lost.
        if (holdForUnsavedWork(PendingProjectSwitch.PendingAction.CREATE, 0L, name, description)) return
        performCreateProject(name, description)
    }

    private fun performCreateProject(name: String, description: String) {
        val workspace = workspaceRuntimeService.activeWorkspace.value
            ?: return
        viewModelScope.launch {
            val created = runCatching {
                projectRuntimeService.createProject(
                    workspaceId = workspace.id,
                    name = name,
                    description = description.trim().ifEmpty { null },
                    activate = true
                )
            }.getOrElse { e ->
                _state.update { it.copy(errorMessage = ServiceMessageCodec.encode("proj_vm_create_failed", listOf(e.localizedMessage ?: ""))) }
                null
            } ?: run {
                // The service's honest rejection channel (duplicate name…).
                _state.update { it.copy(errorMessage = projectRuntimeService.lastError.value ?: ServiceMessageCodec.encode("proj_vm_create_failed_generic")) }
                return@launch
            }
            // Route the activation through the authoritative service so the
            // workspace mirror (and every scoped collector) re-scopes now.
            runCatching { workspaceRuntimeService.setActiveProject(created.id) }
                .onFailure { e ->
                    _state.update { it.copy(errorMessage = ServiceMessageCodec.encode("proj_vm_created_not_activated", listOf(e.localizedMessage ?: ""))) }
                }
            _state.update { it.copy(successMessage = ServiceMessageCodec.encode("proj_vm_created_active", listOf(created.name))) }
        }
    }

    /**
     * Opens (switches to) a project — the SCOPE-SAVE path: the validated
     * selection lands in the durable lastActiveProjectId column through
     * setActiveProject, and the activeWorkspace mirror re-emits so this
     * feature (and every other scoped feature) re-scopes.
     */
    fun openProject(projectId: Long) = openProject(projectId, guardUnsavedWork = true)

    private fun openProject(projectId: Long, guardUnsavedWork: Boolean) {
        val workspace = workspaceRuntimeService.activeWorkspace.value
        if (workspace == null) {
            _state.update { it.copy(errorMessage = ServiceMessageCodec.encode("proj_vm_no_active_workspace")) }
            return
        }
        if (projectId == _state.value.currentProject?.id) {
            _state.update { it.copy(errorMessage = ServiceMessageCodec.encode("proj_vm_already_active")) }
            return
        }
        // PHASE 5 (§8): switching the active project re-scopes Studio — hold the
        // switch for an explicit decision when unsaved work would be lost.
        if (guardUnsavedWork && holdForUnsavedWork(PendingProjectSwitch.PendingAction.OPEN, projectId)) return
        _state.update { it.copy(isSwitchingProjectId = projectId) }
        viewModelScope.launch {
            // setActiveProject returns Unit (a rejected selection is a
            // documented honest no-op there), so the OUTCOME is observed
            // through the authoritative mirror: validate through the
            // project runtime (Boolean), then move the workspace mirror.
            val validated = runCatching {
                projectRuntimeService.selectProject(workspace.id, projectId)
            }.getOrElse { false }
            if (validated) {
                runCatching { workspaceRuntimeService.setActiveProject(projectId) }
            }
            _state.update { it.copy(isSwitchingProjectId = null) }
            if (validated) {
                val name = _state.value.projects.firstOrNull { it.id == projectId }?.name
                _state.update {
                    it.copy(
                        successMessage = if (name != null) {
                            ServiceMessageCodec.encode("proj_vm_switched", listOf(name))
                        } else {
                            ServiceMessageCodec.encode("proj_vm_switched_unnamed")
                        }
                    )
                }
            } else {
                _state.update {
                    it.copy(errorMessage = projectRuntimeService.lastError.value ?: ServiceMessageCodec.encode("proj_vm_open_failed"))
                }
            }
        }
    }

    /** Renames a project (authoritative service; honest rejection channel). */
    fun renameProject(projectId: Long, newName: String, newDescription: String?) {
        val workspace = workspaceRuntimeService.activeWorkspace.value
        if (workspace == null) {
            _state.update { it.copy(errorMessage = ServiceMessageCodec.encode("proj_vm_no_active_workspace")) }
            return
        }
        viewModelScope.launch {
            val ok = runCatching {
                projectRuntimeService.renameProject(workspace.id, projectId, newName, newDescription)
            }.getOrElse { false }
            if (ok) {
                _state.update { it.copy(successMessage = ServiceMessageCodec.encode("proj_vm_renamed")) }
            } else {
                _state.update { it.copy(errorMessage = projectRuntimeService.lastError.value ?: ServiceMessageCodec.encode("proj_vm_update_failed")) }
            }
        }
    }

    /**
     * Archives a project. If it was the ACTIVE one, the binding is honestly
     * cleared through setActiveProject(null) so the UI never points at a
     * hidden project (§27: archived projects are refused by selectProject).
     */
    fun archiveProject(projectId: Long) {
        archiveProject(projectId, guardUnsavedWork = true)
    }

    private fun archiveProject(projectId: Long, guardUnsavedWork: Boolean) {
        // PHASE 5 (§8): archiving the CURRENT project clears the binding (§27) and
        // re-scopes Studio — hold it for an explicit decision when unsaved work exists.
        if (guardUnsavedWork && _state.value.currentProject?.id == projectId &&
            holdForUnsavedWork(PendingProjectSwitch.PendingAction.ARCHIVE, projectId)
        ) return
        lifecycleMutation(projectId, ServiceMessageCodec.encode("proj_vm_archived")) { ws -> projectRuntimeService.archiveProject(ws, projectId) }
    }

    /** Soft-delete to trash; an active binding is cleared first (§27). */
    fun trashProject(projectId: Long) {
        trashProject(projectId, guardUnsavedWork = true)
    }

    private fun trashProject(projectId: Long, guardUnsavedWork: Boolean) {
        if (guardUnsavedWork && _state.value.currentProject?.id == projectId &&
            holdForUnsavedWork(PendingProjectSwitch.PendingAction.TRASH, projectId)
        ) return
        lifecycleMutation(projectId, ServiceMessageCodec.encode("proj_vm_trashed")) { ws ->
            projectRuntimeService.trashProject(ws, projectId)
        }
    }

    private fun lifecycleMutation(projectId: Long, successMessage: String, mutation: suspend (String) -> Boolean) {
        val workspace = workspaceRuntimeService.activeWorkspace.value
        if (workspace == null) {
            _state.update { it.copy(errorMessage = ServiceMessageCodec.encode("proj_vm_no_active_workspace")) }
            return
        }
        viewModelScope.launch {
            val ok = runCatching { mutation(workspace.id) }.getOrElse { false }
            if (ok) {
                // The AUTHORITATIVE binding decides (the runtime service's own
                // StateFlow, written right after the durable column) — never
                // the display mirror, which can lag a rapid re-scope.
                val wasActive = workspaceRuntimeService.activeWorkspace.value?.activeProjectId == projectId
                if (wasActive) {
                    // §27 honesty: never keep an active binding into a
                    // hidden project — clear it through the authoritative
                    // service so every scoped feature re-scopes.
                    runCatching { workspaceRuntimeService.setActiveProject(null) }
                }
                // P5-F1: the lifecycle snapshots changed — refresh the open
                // sections so the row surfaces where it now lives.
                reloadOpenLifecycleSections()
                _state.update { it.copy(successMessage = successMessage) }
            } else {
                _state.update {
                    it.copy(errorMessage = projectRuntimeService.lastError.value ?: ServiceMessageCodec.encode("proj_vm_mutation_failed"))
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // PHASE 5 (Contract V1.2 §4.1 — P5-F1): lifecycle visibility & restore
    // ------------------------------------------------------------------

    /**
     * `runCatching` for the F1 snapshot/restore reads that NEVER swallows a
     * coroutine cancellation (a cancelled read must stay cancelled — it is
     * not a "failed load").
     */
    private inline fun <T> snapshotCatching(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (t: Throwable) {
        Result.failure(t)
    }

    /**
     * The workspace the lifecycle snapshots currently belong to. Compared on
     * every active-workspace emission: a WORKSPACE change re-scopes the
     * sections, a project-only re-emission leaves them alone.
     */
    private var sectionWorkspaceId: String? = null

    /**
     * Opens or closes the ARCHIVED section. Opening loads a SNAPSHOT through
     * [ProjectRuntimeService.listProjectsInState] (the contract's "load on
     * open, refresh after restore or retry" rule — no standing observer on
     * archived rows); the result is a one-shot list, never a live Flow.
     */
    fun toggleArchivedSection(expanded: Boolean? = null) {
        val next = expanded ?: !_state.value.isArchivedSectionExpanded
        _state.update { it.copy(isArchivedSectionExpanded = next) }
        if (next) loadLifecycleSnapshot(ProjectLifecycleState.ARCHIVED)
        else _state.update { it.copy(archivedProjects = emptyList(), archivedError = null, isArchivedLoading = false) }
    }

    /** Opens or closes the TRASHED section (snapshot semantics identical to [toggleArchivedSection]). */
    fun toggleTrashedSection(expanded: Boolean? = null) {
        val next = expanded ?: !_state.value.isTrashedSectionExpanded
        _state.update { it.copy(isTrashedSectionExpanded = next) }
        if (next) loadLifecycleSnapshot(ProjectLifecycleState.TRASHED)
        else _state.update { it.copy(trashedProjects = emptyList(), trashedError = null, isTrashedLoading = false) }
    }

    /** Explicit refresh of the ARCHIVED snapshot (open section only). */
    fun reloadArchived() {
        if (_state.value.isArchivedSectionExpanded) loadLifecycleSnapshot(ProjectLifecycleState.ARCHIVED)
    }

    /** Explicit refresh of the TRASHED snapshot (open section only). */
    fun reloadTrashed() {
        if (_state.value.isTrashedSectionExpanded) loadLifecycleSnapshot(ProjectLifecycleState.TRASHED)
    }

    private fun reloadOpenLifecycleSections() {
        reloadArchived()
        reloadTrashed()
    }

    /**
     * One snapshot read for [state]. The workspace id is pinned at acceptance;
     * a result that lands after the active workspace moved is discarded (the
     * re-scope already cleared the sections and issued its own read).
     */
    private fun loadLifecycleSnapshot(state: ProjectLifecycleState) {
        val workspace = workspaceRuntimeService.activeWorkspace.value ?: return
        val pinnedWorkspaceId = workspace.id
        val archived = state == ProjectLifecycleState.ARCHIVED
        _state.update {
            if (archived) it.copy(isArchivedLoading = true, archivedError = null)
            else it.copy(isTrashedLoading = true, trashedError = null)
        }
        viewModelScope.launch {
            val reader = lifecycleSnapshotReader
            val result = snapshotCatching {
                reader?.invoke(pinnedWorkspaceId, state)
                    ?: projectRuntimeService.listProjectsInState(pinnedWorkspaceId, state)
            }
            if (workspaceRuntimeService.activeWorkspace.value?.id != pinnedWorkspaceId) return@launch
            result
                .onSuccess { list ->
                    // Defense in depth: the listing carries ONLY the requested
                    // state (a DELETED/PURGED row can never sneak in as restorable).
                    val exact = list.filter { it.lifecycleState == state && it.workspaceId == pinnedWorkspaceId }
                    _state.update {
                        if (archived) it.copy(isArchivedLoading = false, archivedProjects = exact)
                        else it.copy(isTrashedLoading = false, trashedProjects = exact)
                    }
                }
                .onFailure { e ->
                    val envelope = ServiceMessageCodec.encode("proj_vm_section_load_failed", listOf(e.localizedMessage ?: ""))
                    _state.update {
                        if (archived) it.copy(isArchivedLoading = false, archivedError = envelope)
                        else it.copy(isTrashedLoading = false, trashedError = envelope)
                    }
                }
        }
    }

    /**
     * P5-F1: restores an ARCHIVED or TRASHED project to ACTIVE (§27).
     *
     *  - the workspace is pinned at acceptance (a mid-flight switch cannot
     *    retarget the mutation at another workspace);
     *  - the §27 transition table in [ProjectRuntimeService] decides — ACTIVE,
     *    DELETED and PURGED rows are refused there and the service's honest
     *    rejection surfaces verbatim in this feature's error channel;
     *  - the restored project is NEVER activated here: opening it stays an
     *    explicit user act ([openProject]) — the active binding is untouched;
     *  - the live ACTIVE list re-emits on its own (Room flow) and the open
     *    snapshot sections are reloaded, so the new state is what the user
     *    sees next.
     */
    fun restoreProject(projectId: Long) {
        val workspace = workspaceRuntimeService.activeWorkspace.value
        if (workspace == null) {
            _state.update { it.copy(errorMessage = ServiceMessageCodec.encode("proj_vm_no_active_workspace")) }
            return
        }
        val pinnedWorkspaceId = workspace.id
        val name = with(_state.value) {
            (archivedProjects + trashedProjects + projects).firstOrNull { it.id == projectId }?.name
        }
        _state.update { it.copy(isRestoringProjectId = projectId) }
        viewModelScope.launch {
            val ok = snapshotCatching { projectRuntimeService.restoreProject(pinnedWorkspaceId, projectId) }.getOrElse { false }
            _state.update { it.copy(isRestoringProjectId = null) }
            if (workspaceRuntimeService.activeWorkspace.value?.id != pinnedWorkspaceId) return@launch
            if (ok) {
                reloadOpenLifecycleSections()
                _state.update {
                    it.copy(successMessage = ServiceMessageCodec.encode("proj_vm_restored", listOf(name ?: projectId.toString())))
                }
            } else {
                _state.update {
                    it.copy(errorMessage = projectRuntimeService.lastError.value ?: ServiceMessageCodec.encode("proj_vm_project_restore_failed"))
                }
            }
        }
    }

    fun dismissError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun dismissSuccess() {
        _state.update { it.copy(successMessage = null) }
    }

    // ------------------------------------------------------------------
    // CLOSURE §4.4 — the transfer workflows (Export / Import / Move / Clone
    // / Snapshot / Restore) — previously hidden backend capabilities with
    // ZERO production callers.
    // ------------------------------------------------------------------

    /** Loads the move-target workspaces (all but the active one). */
    fun loadAvailableWorkspaces() {
        viewModelScope.launch {
            val workspaces = runCatching {
                workspaceRuntimeService.allWorkspaces.value ?: emptyList()
            }.getOrDefault(emptyList())
            val activeId = workspaceRuntimeService.activeWorkspace.value?.id
            _state.update {
                it.copy(availableWorkspaces = workspaces.filter { ws -> ws.id != activeId })
            }
        }
    }

    /** Loads the current project's snapshots (the restore surface). */
    fun loadSnapshots() {
        val packages = projectPackageService ?: return
        val workspace = workspaceRuntimeService.activeWorkspace.value ?: return
        val projectId = _state.value.currentProject?.id ?: return
        viewModelScope.launch {
            runCatching {
                // Snapshots live in the package service's snapshot store —
                // surfaced through the Room entity list.
                val db = appDatabaseForSnapshots ?: return@launch
                val entities = db.projectSnapshotDao().forProject(projectId)
                _state.update {
                    it.copy(
                        projectSnapshots = entities.map { e ->
                            SnapshotEntry(e.id, e.label, e.reason, e.createdAtEpochMs)
                        }
                    )
                }
                // Keep the workspace reference honest (unused var guard).
                workspace.id
            }
        }
    }

    /** EXPORT: streams the project package to [destination] (SAF stream). */
    fun exportProjectTo(projectId: Long, destination: java.io.OutputStream, onFinished: () -> Unit = {}) {
        val packages = projectPackageService ?: run {
            _state.update { it.copy(errorMessage = ServiceMessageCodec.encode("proj_vm_export_unavailable")) }
            return
        }
        val workspace = workspaceRuntimeService.activeWorkspace.value ?: return
        _state.update { it.copy(isTransferring = true, transferProgressLabel = ServiceMessageCodec.encode("proj_vm_progress_export")) }
        viewModelScope.launch {
            val outcome = runCatching {
                packages.exportProject(workspace.id, projectId, destination)
            }.getOrElse { e ->
                com.example.application.transfer.TransferOutcome.Failure(
                    "EXPORT_EXCEPTION", ServiceMessageCodec.encode("proj_vm_export_exception", listOf(e.localizedMessage ?: "")), true
                )
            }
            _state.update { it.copy(isTransferring = false, transferProgressLabel = null) }
            when (outcome) {
                is com.example.application.transfer.TransferOutcome.Success ->
                    _state.update { it.copy(successMessage = outcome.message) }
                is com.example.application.transfer.TransferOutcome.Failure ->
                    _state.update { it.copy(errorMessage = outcome.message) }
            }
            onFinished()
        }
    }

    /** IMPORT: imports a package from [source] (SAF stream) into the ACTIVE workspace. */
    fun importProjectFrom(source: java.io.InputStream) {
        val packages = projectPackageService ?: run {
            _state.update { it.copy(errorMessage = ServiceMessageCodec.encode("proj_vm_import_unavailable")) }
            return
        }
        val workspace = workspaceRuntimeService.activeWorkspace.value ?: return
        _state.update { it.copy(isTransferring = true, transferProgressLabel = ServiceMessageCodec.encode("proj_vm_progress_import")) }
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            // A3 (CLOSURE FINAL STAGE §5/item 3): explicit ownership + IO — the
            // SAF stream is closed on EVERY path (`use`; `readBytes()` alone
            // does NOT close it — previously every project import leaked the
            // SAF pipe's file descriptor) and the blocking read no longer
            // runs on the Main dispatcher.
            val buffered = runCatching { source.use { it.readBytes() } }.getOrNull()
            if (buffered == null) {
                _state.update {
                    it.copy(isTransferring = false, transferProgressLabel = null, errorMessage = ServiceMessageCodec.encode("proj_vm_import_read_failed"))
                }
                return@launch
            }
            val (newId, report) = runCatching {
                packages.importProject(
                    targetWorkspaceId = workspace.id,
                    packageStream = java.io.ByteArrayInputStream(buffered),
                    conflictPolicy = com.example.application.transfer.ImportConflictPolicy.RENAME
                )
            }.getOrElse { e ->
                null to com.example.application.transfer.ProjectPackageService.ImportReport.error(
                    "IMPORT_EXCEPTION", ServiceMessageCodec.encode("proj_vm_import_exception", listOf(e.localizedMessage ?: ""))
                )
            }
            _state.update { it.copy(isTransferring = false, transferProgressLabel = null) }
            if (newId != null && report.ok) {
                // PHASE 3 (closure wave): the composed import report — the service's
                // envelope + the localized counts sentence as NESTED envelopes;
                // the degraded notes ride verbatim (machine channel).
                val details = buildString {
                    append(report.message)
                    append(' ')
                    append(ServiceMessageCodec.encode(
                        "proj_vm_import_counts",
                        listOf(
                            report.importedFiles, report.importedSessions,
                            report.importedTurns, report.importedKnowledge,
                            report.importedTasks, report.importedArtifacts
                        )
                    ))
                    if (report.reingestedDocuments > 0) {
                        append(' ')
                        append(ServiceMessageCodec.encode("proj_vm_import_reingested", listOf(report.reingestedChunks)))
                    }
                    report.degradedNotes.forEach { append("\n• $it") }
                }
                _state.update { it.copy(successMessage = details) }
            } else {
                _state.update { it.copy(errorMessage = report.message) }
            }
        }
    }

    /** MOVE: identity-preserving verified move to another workspace. */
    fun moveProjectToWorkspace(projectId: Long, targetWorkspaceId: String) {
        val coordinator = projectTransferCoordinator ?: run {
            _state.update { it.copy(errorMessage = ServiceMessageCodec.encode("proj_vm_move_unavailable")) }
            return
        }
        val workspace = workspaceRuntimeService.activeWorkspace.value ?: return
        _state.update { it.copy(isTransferring = true, transferProgressLabel = ServiceMessageCodec.encode("proj_vm_progress_move")) }
        viewModelScope.launch {
            val outcome = coordinator.moveProjectVerifiedIdentity(projectId, workspace.id, targetWorkspaceId)
            _state.update { it.copy(isTransferring = false, transferProgressLabel = null) }
            when (outcome) {
                is com.example.application.transfer.ProjectTransferCoordinator.MoveOutcome.IdentityPreserved -> {
                    _state.update {
                        it.copy(
                            successMessage = ServiceMessageCodec.encode(
                                    "proj_vm_move_identity_preserved",
                                    listOf(
                                        outcome.verifiedCounts.sessions,
                                        outcome.verifiedCounts.knowledgeDocuments,
                                        outcome.verifiedCounts.tasks,
                                        outcome.verifiedCounts.artifacts
                                    )
                                )
                        )
                    }
                    loadAvailableWorkspaces()
                }
                is com.example.application.transfer.ProjectTransferCoordinator.MoveOutcome.NewIdentity ->
                    _state.update { it.copy(successMessage = ServiceMessageCodec.encode("proj_vm_move_new_identity")) }
                is com.example.application.transfer.ProjectTransferCoordinator.MoveOutcome.Failed ->
                    _state.update { it.copy(errorMessage = "[${outcome.code}] ${outcome.message}") }
            }
        }
    }

    /** CLONE: same-workspace copy through the real package pipeline. */
    fun cloneProject(projectId: Long) {
        val packages = projectPackageService ?: run {
            _state.update { it.copy(errorMessage = ServiceMessageCodec.encode("proj_vm_clone_unavailable")) }
            return
        }
        val workspace = workspaceRuntimeService.activeWorkspace.value ?: return
        _state.update { it.copy(isTransferring = true, transferProgressLabel = ServiceMessageCodec.encode("proj_vm_progress_clone")) }
        viewModelScope.launch {
            val (newId, outcome) = runCatching {
                packages.cloneProject(workspace.id, projectId)
            }.getOrElse { e ->
                null to com.example.application.transfer.TransferOutcome.Failure(
                    "CLONE_EXCEPTION", ServiceMessageCodec.encode("proj_vm_clone_exception", listOf(e.localizedMessage ?: "")), true
                )
            }
            _state.update { it.copy(isTransferring = false, transferProgressLabel = null) }
            if (newId != null) {
                _state.update { it.copy(successMessage = (outcome as com.example.application.transfer.TransferOutcome.Success).message) }
            } else {
                val message = (outcome as? com.example.application.transfer.TransferOutcome.Failure)?.message
                    ?: ServiceMessageCodec.encode("proj_vm_clone_failed")
                _state.update { it.copy(errorMessage = message) }
            }
        }
    }

    /** SNAPSHOT: creates a REAL restorable snapshot (payload persisted). */
    fun snapshotProject(projectId: Long, label: String) {
        val packages = projectPackageService ?: run {
            _state.update { it.copy(errorMessage = ServiceMessageCodec.encode("proj_vm_snapshot_unavailable")) }
            return
        }
        val workspace = workspaceRuntimeService.activeWorkspace.value ?: return
        _state.update { it.copy(isTransferring = true, transferProgressLabel = ServiceMessageCodec.encode("proj_vm_progress_snapshot")) }
        viewModelScope.launch {
            val snapshotId = runCatching {
                packages.createSnapshot(
                    workspaceId = workspace.id,
                    projectId = projectId,
                    label = label.ifBlank { "لقطة يدوية" },
                    reason = "USER_INITIATED"
                )
            }.getOrNull()
            _state.update { it.copy(isTransferring = false, transferProgressLabel = null) }
            if (snapshotId != null) {
                _state.update { it.copy(successMessage = ServiceMessageCodec.encode("proj_vm_snapshot_created", listOf(label))) }
                loadSnapshots()
            } else {
                _state.update { it.copy(errorMessage = ServiceMessageCodec.encode("proj_vm_snapshot_failed")) }
            }
        }
    }

    /** RESTORE: replaces the current project state with the snapshot's payload. */
    fun restoreSnapshot(snapshotId: String) {
        val packages = projectPackageService ?: run {
            _state.update { it.copy(errorMessage = ServiceMessageCodec.encode("proj_vm_restore_unavailable")) }
            return
        }
        _state.update { it.copy(isTransferring = true, transferProgressLabel = ServiceMessageCodec.encode("proj_vm_progress_restore")) }
        viewModelScope.launch {
            val (newId, outcome) = runCatching { packages.restoreSnapshot(snapshotId) }.getOrElse { e ->
                null to com.example.application.transfer.TransferOutcome.Failure(
                    "RESTORE_EXCEPTION", ServiceMessageCodec.encode("proj_vm_restore_exception", listOf(e.localizedMessage ?: "")), true
                )
            }
            _state.update { it.copy(isTransferring = false, transferProgressLabel = null) }
            if (newId != null) {
                _state.update { it.copy(successMessage = (outcome as com.example.application.transfer.TransferOutcome.Success).message) }
                loadSnapshots()
            } else {
                val message = (outcome as? com.example.application.transfer.TransferOutcome.Failure)?.message
                    ?: ServiceMessageCodec.encode("proj_vm_project_restore_failed")
                _state.update { it.copy(errorMessage = message) }
            }
        }
    }

    /** CLOSURE §4.4: the database handle for the snapshot list (composition
     *  root wires the package service's database — the ViewModel reads the
     *  same snapshot DAO). */
    var appDatabaseForSnapshots: com.example.infrastructure.persistence.AppDatabase? = null
}
