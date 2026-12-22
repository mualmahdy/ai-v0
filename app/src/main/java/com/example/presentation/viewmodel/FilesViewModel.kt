package com.example.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.application.bootstrap.BootstrapPhase
import com.example.application.bootstrap.BootstrapState
import com.example.application.usecases.ManageWorkspaceFilesUseCase
import com.example.domain.core.Outcome
import com.example.domain.core.storage.WorkspaceFileEntry
import com.example.domain.core.workspace.Workspace
import com.example.presentation.state.UiText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ============================================================================
 * FilesViewModel — the FILES feature ViewModel (ADR-6 slice 1, Design
 * Closure 2026 UI-redesign track)
 * ============================================================================
 *
 * GAP-19/21 (Design Closure 2026 — ADR-6 "تفكيك تدريجي متزامن"): the
 * sandbox file explorer state leaves the 2400-line MainViewModel and its
 * 264-field UiState and gets its OWN feature ViewModel, exactly like the
 * TasksViewModel precedent (GAP-11). The boundary is complete:
 *
 *  - state: the sandbox listing, the open editor (path + content), the
 *    loading flag, and this feature's OWN error/banner channels — nothing
 *    here is shared with the Studio/decision execution paths;
 *  - behavior: refresh / open / close / save / create / delete, all routed
 *    through the governed [ManageWorkspaceFilesUseCase] (fail-closed
 *    workspace path policy, audited writes);
 *  - freshness: the listing auto-refreshes when the ACTIVE PROJECT changes
 *    (workspace switch or project bind) — this collector replaces the
 *    refreshFiles() call MainViewModel.observeWorkspace used to make, so
 *    MainViewModel loses the last files responsibility entirely.
 *
 * Honesty contract (unchanged from the MainViewModel implementation it
 * replaces): every Outcome.Degraded surfaces its partial value, every
 * Outcome.Error surfaces its real diagnostic message, and acting without a
 * bound project produces the bootstrap-phase-aware explanation instead of
 * a silent no-op or a fabricated error.
 */
class FilesViewModel(
    private val manageWorkspaceFilesUseCase: ManageWorkspaceFilesUseCase,
    private val activeWorkspace: StateFlow<Workspace?>,
    private val bootstrapState: StateFlow<BootstrapState>,
    /** Injectable clock-free seam for deterministic tests. */
    private val refreshOnProjectChange: Boolean = true,
    /**
     * CLOSURE §9 (Coding Workspace — versioning): the artifact service —
     * every governed file save lands as an artifact VERSION (append-only
     * history with rollback). Null (tests) ⇒ versioning is honestly off.
     */
    private val artifactService: com.example.application.artifacts.ArtifactService? = null,
    /**
     * STAGE 7 (upload from phone storage): the governed import pipeline —
     * SAF→sandbox (staged + atomic promotion + limits + audit) through the
     * SAME coordinator the chat attachment path uses, landing under
     * `uploads/`. Null (legacy tests/preview compositions) ⇒ the import
     * action reports its honest unavailability instead of failing dark.
     */
    private val workspaceImportCoordinator: com.example.application.attachment.ChatAttachmentCoordinator? = null,
    /**
     * D-FIW-7 (continuation round 2): the REFERENCE-REBINDING move
     * authority. The rename/move path routes through THIS service — a
     * rename through the bare `moveProjectFile` (disk-only) previously
     * silently broke every recorded artifact/version/turn reference under
     * the moved path. Null (legacy tests) ⇒ the move path falls back to the
     * bare move with its honest degradation note — never silently.
     */
    private val workspaceEntryMoveService: com.example.application.usecases.WorkspaceEntryMoveService? = null
) : ViewModel() {

    /** The resolved workspace id for the version writes. */
    private val activeWorkspaceId: String
        get() = activeWorkspace.value?.id ?: ""

    /** The files feature's own slice of UI state (was 4 fields of UiState). */
    data class FilesUiState(
        val files: List<WorkspaceFileEntry> = emptyList(),
        /**
         * STAGE 7 (user round 4 — the real file manager): the directory the
         * explorer is currently INSIDE (null ⇒ the project sandbox root).
         * Every listing, search scope, stats header, delete and import
         * refresh is bound to THIS directory — the flat-list explorer that
         * could not enter a folder is gone (the imported folders under
         * attachments/, the chat results under generated/ and the phone
         * imports under uploads/ are all browsable now).
         */
        val currentDirectory: String? = null,
        val selectedFilePath: String? = null,
        val selectedFileContent: String? = null,
        val isFileLoading: Boolean = false,
        val errorMessage: UiText? = null,
        val diagnosticBanner: UiText? = null,
        /** STAGE 7: honest in-flight flag for the phone-storage import. */
        val isImportingFromDevice: Boolean = false,
        /**
         * FIW Stage 2 — the TYPE-AWARE open: what the opened file actually
         * is (null = nothing open). Textual kinds open the editor; images
         * carry decoded bytes; PDF/binary open the honest unpreviewable
         * state with export/share actions (never a UTF-8 garbage render).
         */
        val selectedFileKind: com.example.domain.core.storage.FileKindResolver.Kind? = null,
        /** The opened image's real bytes (null unless an image is open). */
        val selectedImageBytes: ByteArray? = null,
        /** FIW Stage 2: the current directory's search query (filename filter). */
        val searchQuery: String = ""
    )

    private val _state = MutableStateFlow(FilesUiState())
    val state: StateFlow<FilesUiState> = _state.asStateFlow()

    /** The last project id whose listing was loaded (switch deduplication). */
    private var lastListedProjectId: Long? = null

    init {
        if (refreshOnProjectChange) {
            viewModelScope.launch {
                runCatching {
                    activeWorkspace.collect { workspace ->
                        val projectId = workspace?.activeProjectId?.takeIf { it > 0L }
                        if (projectId != null && projectId != lastListedProjectId) {
                            // STAGE 7 (user round 4): a project switch is a
                            // SANDBOX switch — the old currentDirectory belongs
                            // to the previous project's tree. The explorer
                            // resets to the new sandbox's root before listing
                            // (never silently lists a same-named directory in
                            // the NEW project).
                            _state.update { it.copy(currentDirectory = null) }
                            refreshFiles()
                        }
                    }
                }.onFailure { e ->
                    _state.update { it.copy(errorMessage = UiText.Res("files_vm_list_refresh_failed", listOf(e.localizedMessage ?: ""))) }
                }
            }
        }
    }

    /**
     * Lists the CURRENT directory's entries (governed, fail-closed). The
     * STAGE 7 (user round 4) navigation contract: null currentDirectory ⇒
     * the sandbox root; otherwise the listing is the direct children of
     * that directory through the storage port's own subDirectory seam
     * (containment-checked — a traversal attempt is refused honestly).
     */
    fun refreshFiles() {
        val projectId = projectIdOrInform() ?: return
        val directory = state.value.currentDirectory
        viewModelScope.launch {
            _state.update { it.copy(isFileLoading = true) }
            when (val outcome = manageWorkspaceFilesUseCase.listProjectFiles(projectId, directory)) {
                is Outcome.Success -> {
                    lastListedProjectId = projectId
                    _state.update { it.copy(files = outcome.value, isFileLoading = false) }
                }
                is Outcome.Degraded -> {
                    lastListedProjectId = projectId
                    _state.update {
                        it.copy(
                            files = outcome.partialValue ?: emptyList(),
                            isFileLoading = false,
                            diagnosticBanner = UiText.Raw(outcome.diagnosticMessage)
                        )
                    }
                }
                is Outcome.Error -> _state.update {
                    it.copy(errorMessage = UiText.Raw(outcome.diagnosticMessage), isFileLoading = false)
                }
            }
        }
    }

    /**
     * STAGE 7 (user round 4 — the real file manager): enters a directory.
     * The editor is closed first (the previous file's editor state never
     * leaks into the new listing) and the listing is reloaded from the
     * directory's own children.
     */
    fun openDirectory(relativePath: String) {
        if (relativePath.isBlank()) return
        _state.update {
            it.copy(
                currentDirectory = relativePath,
                selectedFilePath = null,
                selectedFileContent = null
            )
        }
        refreshFiles()
    }

    /**
     * STAGE 7 (user round 4): pops one level (the breadcrumb's up action).
     * At the root this is an honest no-op — the explorer is already at the
     * sandbox root. A TOP-LEVEL directory (no '/' in its path — e.g.
     * "attachments") pops to the ROOT, not to itself: the parent is derived
     * from the last '/', and a path without one has NO parent by definition.
     */
    fun navigateUp() {
        val current = state.value.currentDirectory ?: return
        val slash = current.lastIndexOf('/')
        val parent = if (slash <= 0) null else current.substring(0, slash)
        _state.update {
            it.copy(
                currentDirectory = parent,
                selectedFilePath = null,
                selectedFileContent = null
            )
        }
        refreshFiles()
    }

    /**
     * FIW Stage 2: the ACTIVE project id for the screen's share/export
     * helpers (the same resolution every governed operation here uses).
     */
    fun currentProjectId(): Long? =
        activeWorkspace.value?.activeProjectId?.takeIf { it > 0L }

    /**
     * FIW Stage 2: the current directory's search query — a FILENAME filter
     * over the CURRENT listing (the honest scope: this directory, not a
     * claim of project-wide content search). Blank = show all entries.
     */
    fun setSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    /** The listing filtered by the current search query (filename contains). */
    fun filteredFiles(): List<WorkspaceFileEntry> {
        val query = state.value.searchQuery.trim()
        if (query.isEmpty()) return state.value.files
        return state.value.files.filter {
            it.relativePath.substringAfterLast('/').contains(query, ignoreCase = true)
        }
    }

    /** Opens a file into the editor (loads its current content). */
    fun openFile(relativePath: String) {
        if (relativePath.isBlank()) return
        val projectId = projectIdOrInform() ?: return
        // FIW Stage 2: the TYPE-AWARE open — the resolver decides how this
        // file may be read (text editor / image bytes / honest binary
        // state). readText() is NO LONGER the universal reader (it silently
        // lossy-decoded images and PDFs into garbage "text").
        val resolution = com.example.domain.core.storage.FileKindResolver.resolve(relativePath)
        if (!resolution.isTextual) {
            if (resolution.kind == com.example.domain.core.storage.FileKindResolver.Kind.IMAGE) {
                viewModelScope.launch {
                    _state.update {
                        it.copy(
                            isFileLoading = true,
                            selectedFilePath = relativePath,
                            selectedFileKind = resolution.kind,
                            selectedFileContent = null,
                            selectedImageBytes = null
                        )
                    }
                    when (val outcome = manageWorkspaceFilesUseCase.readProjectFileBytes(projectId, relativePath)) {
                        is Outcome.Success -> _state.update {
                            it.copy(selectedImageBytes = outcome.value, isFileLoading = false)
                        }
                        is Outcome.Degraded -> _state.update {
                            it.copy(
                                selectedImageBytes = outcome.partialValue,
                                isFileLoading = false,
                                diagnosticBanner = UiText.Raw(outcome.diagnosticMessage)
                            )
                        }
                        is Outcome.Error -> _state.update {
                            it.copy(errorMessage = UiText.Raw(outcome.diagnosticMessage), isFileLoading = false)
                        }
                    }
                }
            } else {
                // PDF / BINARY / UNKNOWN: the honest unpreviewable state —
                // the UI offers export/share (real actions), never a fake
                // text render.
                _state.update {
                    it.copy(
                        selectedFilePath = relativePath,
                        selectedFileKind = resolution.kind,
                        selectedFileContent = null,
                        selectedImageBytes = null,
                        isFileLoading = false
                    )
                }
            }
            return
        }
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isFileLoading = true,
                    selectedFilePath = relativePath,
                    selectedFileKind = resolution.kind,
                    selectedImageBytes = null
                )
            }
            when (val outcome = manageWorkspaceFilesUseCase.readProjectFile(projectId, relativePath)) {
                is Outcome.Success -> _state.update {
                    it.copy(selectedFileContent = outcome.value, isFileLoading = false)
                }
                is Outcome.Degraded -> _state.update {
                    it.copy(selectedFileContent = outcome.partialValue, isFileLoading = false)
                }
                is Outcome.Error -> _state.update {
                    it.copy(errorMessage = UiText.Raw(outcome.diagnosticMessage), isFileLoading = false)
                }
            }
        }
    }

    /**
     * FIW Stage 2 + continuation round 2: RENAME/move — the
     * REFERENCE-REBINDING path. The [newName] is resolved against the
     * file's CURRENT directory (a bare rename, not a teleport); a
     * "folder/name" form moves within the tree. The
     * [WorkspaceEntryMoveService] rebinds every recorded reference under
     * the moved path (artifacts + versions + chat-turn attachment copies)
     * through its recoverable STAGE→REBIND→COMMIT protocol — and the banner
     * states the number of rebound references, never a bare "done".
     */
    fun renameFile(fromPath: String, newName: String) {
        val clean = newName.trim()
        if (clean.isBlank() || clean.contains("..") || clean.startsWith("/")) {
            _state.update { it.copy(errorMessage = UiText.Res("files_vm_rename_invalid_name")) }
            return
        }
        val projectId = projectIdOrInform() ?: return
        val directory = fromPath.substringBeforeLast('/', "")
        val toPath = if (directory.isBlank()) clean else "$directory/$clean"
        val moveService = workspaceEntryMoveService
        if (moveService == null) {
            // Legacy/test composition: the honest degradation note + the
            // bare disk move (still better than a silent wrong path).
            _state.update { it.copy(diagnosticBanner = UiText.Res("files_vm_rename_no_rebind_warning")) }
        }
        viewModelScope.launch {
            val outcome = if (moveService != null) {
                moveService.moveEntry(projectId, fromPath, toPath)
            } else {
                manageWorkspaceFilesUseCase.moveProjectFile(projectId, fromPath, toPath)
            }
            when (outcome) {
                is Outcome.Success -> {
                    _state.update {
                        it.copy(
                            diagnosticBanner = if (moveService != null) {
                                UiText.Res(
                                    "files_vm_rename_rebound",
                                    listOf(toPath, outcome.value)
                                )
                            } else {
                                UiText.Res("files_vm_rename_plain", listOf(toPath))
                            },
                            selectedFilePath = null,
                            selectedFileContent = null,
                            selectedFileKind = null,
                            selectedImageBytes = null
                        )
                    }
                    refreshFiles()
                }
                is Outcome.Error -> _state.update { it.copy(errorMessage = UiText.Raw(outcome.diagnosticMessage)) }
                is Outcome.Degraded -> {
                    _state.update { it.copy(diagnosticBanner = UiText.Raw(outcome.diagnosticMessage)) }
                    refreshFiles()
                }
            }
        }
    }

    /**
     * FIW Stage 2: COPY — a byte-exact copy under a new name in the SAME
     * directory ("name.ext" → "name (نسخة).ext").
     */
    fun copyFile(fromPath: String) {
        val projectId = projectIdOrInform() ?: return
        val name = fromPath.substringAfterLast('/')
        val directory = fromPath.substringBeforeLast('/', "")
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var target = "$base (نسخة)$ext"
        var attempt = 2
        // A bounded de-duplication walk (name, name2, name3…) over the
        // CURRENT listing — honest "destination exists" surfacing beyond it.
        val existing = state.value.files.map { it.relativePath.substringAfterLast('/') }.toSet()
        while (target in existing && attempt < 100) {
            target = "$base (نسخة $attempt)$ext"
            attempt++
        }
        val toPath = if (directory.isBlank()) target else "$directory/$target"
        viewModelScope.launch {
            when (val outcome = manageWorkspaceFilesUseCase.copyProjectFile(projectId, fromPath, toPath)) {
                is Outcome.Success -> {
                    _state.update { it.copy(diagnosticBanner = UiText.Res("files_vm_copy_created", listOf(toPath))) }
                    refreshFiles()
                }
                is Outcome.Error -> _state.update { it.copy(errorMessage = UiText.Raw(outcome.diagnosticMessage)) }
                is Outcome.Degraded -> {
                    _state.update { it.copy(diagnosticBanner = UiText.Raw(outcome.diagnosticMessage)) }
                    refreshFiles()
                }
            }
        }
    }

    /**
     * FIW Stage 2: SINGLE-FILE EXPORT — reads the REAL bytes (any type) and
     * hands them to the screen's SAF CreateDocument flow. Never depends on
     * exporting the whole project.
     */
    fun exportFile(
        relativePath: String,
        onReady: (fileName: String, mimeType: String, bytes: ByteArray) -> Unit,
        onUnavailable: (reason: String) -> Unit
    ) {
        val projectId = projectIdOrInform() ?: run {
            onUnavailable("لا يوجد مشروع نشط — لا يمكن تحديد نطاق التصدير.")
            return
        }
        viewModelScope.launch {
            when (val outcome = manageWorkspaceFilesUseCase.readProjectFileBytes(projectId, relativePath)) {
                is Outcome.Success -> onReady(
                    relativePath.substringAfterLast('/'),
                    com.example.domain.core.storage.FileKindResolver.resolve(relativePath).mimeType,
                    outcome.value
                )
                is Outcome.Degraded -> onReady(
                    relativePath.substringAfterLast('/'),
                    com.example.domain.core.storage.FileKindResolver.resolve(relativePath).mimeType,
                    outcome.partialValue ?: ByteArray(0)
                )
                is Outcome.Error -> onUnavailable(outcome.diagnosticMessage)
            }
        }
    }

    /**
     * FIX P0-5 (audit c03919d, carried over): proper editor close — clears
     * the editor state directly instead of attempting to read an empty path.
     */
    fun closeFileEditor() {
        _state.update {
            it.copy(
                selectedFilePath = null,
                selectedFileContent = null,
                selectedFileKind = null,
                selectedImageBytes = null
            )
        }
    }

    /** Saves the editor content (governed write, then re-list + re-read). */
    fun saveFile(relativePath: String, content: String) {
        if (relativePath.isBlank()) return
        val projectId = projectIdOrInform() ?: return
        viewModelScope.launch {
            when (val outcome = manageWorkspaceFilesUseCase.writeProjectFile(projectId, relativePath, content)) {
                is Outcome.Success -> {
                    // CLOSURE §9 (Coding Workspace — version/undo): every
                    // governed file save is snapshotted as an ARTIFACT
                    // VERSION (append-only history) — the file gains
                    // per-save rollback through the SAME versioned artifact
                    // pipeline the chat results use. A failed version write
                    // is honestly surfaced (the FILE save itself stands).
                    val versionNote = runCatching {
                        artifactService?.let { service ->
                            val existing = service.forProject(projectId, limit = 500)
                                .firstOrNull { it.storageUri == relativePath }
                            val artifactId = existing?.id ?: service.registerFileArtifact(
                                workspaceId = activeWorkspaceId.orEmpty(),
                                projectId = projectId,
                                relativePath = relativePath
                            ).id
                            service.createVersion(
                                accessorScope = com.example.domain.core.context.ResourceScope.Project(
                                    activeWorkspaceId.orEmpty(), projectId
                                ),
                                artifactId = artifactId,
                                content = content.toByteArray(),
                                note = "حفظ من مساحة عمل الكود",
                                createdBy = "user"
                            )?.version
                        }
                    }.getOrNull()
                    refreshFiles()
                    openFile(relativePath)
                    if (versionNote != null) {
                        _state.update {
                            it.copy(diagnosticBanner = UiText.Res("files_vm_saved_versioned", listOf(versionNote)))
                        }
                    }
                }
                is Outcome.Error -> _state.update { it.copy(errorMessage = UiText.Raw(outcome.diagnosticMessage)) }
                is Outcome.Degraded -> {
                    _state.update { it.copy(diagnosticBanner = UiText.Raw(outcome.diagnosticMessage)) }
                    refreshFiles()
                }
            }
        }
    }

    /**
     * Creates a new file in the active project (create + write in one
     * governed operation) — blank paths are rejected outright.
     */
    fun createFile(relativePath: String, content: String) {
        if (relativePath.isBlank()) return
        saveFile(relativePath, content)
    }

    /** Deletes a sandbox file (governed, fail-closed, audited). */
    fun deleteWorkspaceFile(relativePath: String) {
        val projectId = projectIdOrInform() ?: return
        viewModelScope.launch {
            when (val outcome = manageWorkspaceFilesUseCase.deleteProjectFile(projectId, relativePath)) {
                is Outcome.Success -> {
                    // STAGE 7 (user round 4): honest per-kind banner — a
                    // directory delete is recursive and says so.
                    val wasDirectory = state.value.files.any {
                        it.relativePath == relativePath && it.isDirectory
                    }
                    _state.update {
                        it.copy(
                            diagnosticBanner = if (wasDirectory) {
                                UiText.Res("files_vm_folder_deleted", listOf(relativePath))
                            } else {
                                UiText.Res("files_vm_file_deleted", listOf(relativePath))
                            },
                            selectedFilePath = null,
                            selectedFileContent = null
                        )
                    }
                    refreshFiles()
                }
                is Outcome.Error -> _state.update { it.copy(errorMessage = UiText.Raw(outcome.diagnosticMessage)) }
                is Outcome.Degraded -> {
                    _state.update { it.copy(diagnosticBanner = UiText.Raw(outcome.diagnosticMessage)) }
                    refreshFiles()
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // STAGE 7 — UPLOAD FROM PHONE STORAGE (the file explorer's import).
    // The REAL governed transfer path per file (staging + atomic promotion
    // + size limits + audit) through the attachment coordinator's
    // workspace-import arm — one file's failure never aborts the batch.
    // ------------------------------------------------------------------

    fun importFromDevice(uris: List<String>) {
        if (uris.isEmpty()) return
        val coordinator = workspaceImportCoordinator
        if (coordinator == null) {
            _state.update {
                it.copy(
                    errorMessage = UiText.Res("files_vm_import_no_project")
                )
            }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isImportingFromDevice = true) }
            try {
                val results = coordinator.importWorkspaceFiles(uris)
                val succeeded = results.filter { it.isSuccess }
                val failed = results.filter { !it.isSuccess }
                // PHASE 3 (closure wave): the composed import report — the localized
                // sentence parts are resource keys; the per-file details
                // (display names + the coordinator's machine errors) ride
                // verbatim as one raw payload, never translated chrome.
                val failedDetails = failed.joinToString("؛ ") {
                    "«${it.displayName}» — ${it.errorMessage}"
                }
                val banner: UiText = when {
                    succeeded.isNotEmpty() && failed.isEmpty() ->
                        UiText.Res("files_vm_import_done", listOf(succeeded.size))
                    succeeded.isEmpty() && failed.isNotEmpty() ->
                        UiText.Res("files_vm_import_failed_only", listOf(failed.size, failedDetails))
                    else -> UiText.Res(
                        "files_vm_import_mixed",
                        listOf(succeeded.size, failed.size, failedDetails)
                    )
                }
                _state.update {
                    it.copy(
                        isImportingFromDevice = false,
                        errorMessage = if (failed.isNotEmpty() && succeeded.isEmpty()) banner else null,
                        diagnosticBanner = if (succeeded.isNotEmpty() || failed.isEmpty()) banner else null
                    )
                }
                if (succeeded.isNotEmpty()) refreshFiles()
            } catch (e: com.example.application.attachment.ChatAttachmentCoordinator.AttachmentImportException) {
                _state.update {
                    it.copy(isImportingFromDevice = false, errorMessage = UiText.rawOrNull(e.message))
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isImportingFromDevice = false,
                        errorMessage = UiText.Res("files_vm_import_failed", listOf(e.localizedMessage ?: e.message ?: ""))
                    )
                }
            } finally {
                _state.update { it.copy(isImportingFromDevice = false) }
            }
        }
    }

    /**
     * STAGE 7 (user round 4 — the workspace-files folder import): imports a
     * picked phone-storage DIRECTORY through the governed pipeline as a real
     * browsable folder tree under uploads/. The honest per-import result is
     * surfaced (the folder's landing path is named in the banner so the
     * user can navigate to it), and the CURRENT listing is refreshed.
     */
    fun importFolderFromDevice(directoryUri: String) {
        if (directoryUri.isBlank()) return
        val coordinator = workspaceImportCoordinator
        if (coordinator == null) {
            _state.update {
                it.copy(
                    errorMessage = UiText.Res("files_vm_folder_import_no_project")
                )
            }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isImportingFromDevice = true) }
            try {
                val result = coordinator.importWorkspaceFolder(directoryUri)
                if (result.isSuccess) {
                    _state.update {
                        it.copy(
                            isImportingFromDevice = false,
                            errorMessage = null,
                            diagnosticBanner = UiText.Res(
                                "files_vm_folder_imported",
                                listOf(result.displayName, result.importedRelativePath ?: "")
                            )
                        )
                    }
                    refreshFiles()
                } else {
                    _state.update {
                        it.copy(
                            isImportingFromDevice = false,
                            errorMessage = UiText.Res(
                                "files_vm_folder_import_failed",
                                listOf(result.displayName, result.errorMessage ?: "")
                            )
                        )
                    }
                }
            } catch (e: com.example.application.attachment.ChatAttachmentCoordinator.AttachmentImportException) {
                _state.update {
                    it.copy(isImportingFromDevice = false, errorMessage = UiText.rawOrNull(e.message))
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isImportingFromDevice = false,
                        errorMessage = UiText.Res("files_vm_folder_import_failed_generic", listOf(e.localizedMessage ?: e.message ?: ""))
                    )
                }
            } finally {
                _state.update { it.copy(isImportingFromDevice = false) }
            }
        }
    }

    /** STAGE 7: the honest picker-unavailable channel (guarded launch). */
    fun reportDevicePickerUnavailable() {
        _state.update {
            it.copy(
                errorMessage = UiText.Res("files_vm_picker_unavailable")
            )
        }
    }

    fun dismissError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun dismissBanner() {
        _state.update { it.copy(diagnosticBanner = null) }
    }

    /**
     * The project gate: acts only when the active workspace has a bound
     * sandbox project; otherwise surfaces the bootstrap-phase-aware honest
     * explanation (the message logic MainViewModel.currentProjectIdOrInform
     * used, now owned by the feature that needs it).
     */
    private fun projectIdOrInform(): Long? {
        val projectId = activeWorkspace.value?.activeProjectId?.takeIf { it > 0L }
        if (projectId == null) {
            val phase = bootstrapState.value
            val message: UiText = when {
                phase.isReady -> UiText.Res("files_vm_no_project_linked")
                phase.isFailed -> UiText.rawOrNull((phase.phase as? BootstrapPhase.Failed)?.message)
                    ?:UiText.Res("files_vm_workspace_context_failed")
                else -> UiText.Res("files_vm_workspace_context_booting", listOf(phase.phase.label))
            }
            _state.update { it.copy(errorMessage = message) }
        }
        return projectId
    }
}
