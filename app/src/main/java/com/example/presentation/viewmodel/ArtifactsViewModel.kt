package com.example.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.application.artifacts.ArtifactService
import com.example.application.project.ProjectRuntimeService
import com.example.domain.core.artifact.ArtifactDescriptor
import com.example.domain.core.artifact.ArtifactPage
import com.example.domain.core.artifact.ArtifactPageCursor
import com.example.domain.core.artifact.ProjectArtifactAccess
import com.example.presentation.state.UiText
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ============================================================================
 * PHASE 5 (Contract V1.2 §4.3 / §10.1 — P5-F3) — ArtifactsViewModel, the
 * independent owner of the PROJECT ARTIFACT BROWSER
 * ============================================================================
 *
 *  - The browser is bound to ONE project through a typed, non-null
 *    [ProjectArtifactAccess] pinned when the screen opens ([open]). Every
 *    call goes through the ArtifactService's project-browser API, which
 *    re-verifies the project's ownership on EVERY request — the list, the
 *    versions, the reads and the rollback share one authorization level.
 *  - The listing is a SNAPSHOT (Contract §4.3.5): loaded on open, reloaded
 *    on explicit refresh and after a mutation (rollback). It is never
 *    described as live. Pages are fetched on demand with a keyset cursor;
 *    [ArtifactsUiState.nextCursor] is non-null EXACTLY when more rows exist,
 *    so the first page is never presented as the complete list.
 *  - Rows carry only REAL data: name, type, size, timestamps and the
 *    producing session/turn ids when the row has them — nothing is
 *    invented. A missing body is a STATE ([BodyState.MISSING]), never a
 *    hidden row (§4.3.6).
 *  - Artifacts without a Session/Turn source are previewed HERE only; no
 *    session is fabricated for them (§4.3.3 rules 5–6).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ArtifactsViewModel(
    private val artifactService: ArtifactService,
    private val projectRuntimeService: ProjectRuntimeService,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** Preview cap for the browser's own text preview (the canvas stays the editor). */
    private val previewMaxChars: Int = 20_000
) : ViewModel() {

    /** §4.3.6: the body state of one row — unknown until checked, then available or missing. */
    enum class BodyState { UNKNOWN, AVAILABLE, MISSING }

    data class ArtifactRow(
        val descriptor: ArtifactDescriptor,
        val bodyState: BodyState = BodyState.UNKNOWN
    )

    /** The browser's own read-only text preview (§4.3.3 rule 5). */
    data class ArtifactPreview(
        val artifactId: String,
        val name: String,
        val version: Int?,
        val content: String,
        val isTruncated: Boolean
    )

    data class ArtifactsUiState(
        /** The pinned scope (null until [open]). */
        val scope: ProjectArtifactAccess? = null,
        /** The owning project's REAL name (one read per open). */
        val projectName: String? = null,
        val items: List<ArtifactRow> = emptyList(),
        /** Non-null EXACTLY when more rows exist beyond the loaded pages. */
        val nextCursor: ArtifactPageCursor? = null,
        /** Initial load / refresh in flight. */
        val isLoading: Boolean = false,
        /** Next page in flight. */
        val isLoadingMore: Boolean = false,
        /** Durable envelope of a failed listing (dismissed by the screen). */
        val error: UiText? = null,
        /** True once the first page landed (drives Empty vs Loading). */
        val hasLoaded: Boolean = false,
        // ---- versions sheet ----
        val versionTarget: ArtifactRow? = null,
        val versions: List<ArtifactService.ArtifactVersionInfo>? = null,
        val isLoadingVersions: Boolean = false,
        val versionsError: UiText? = null,
        val isRollingBack: Boolean = false,
        // ---- browser preview ----
        val preview: ArtifactPreview? = null,
        val isPreviewLoading: Boolean = false,
        val previewError: UiText? = null,
        /** Honest success confirmation (dismissed by the screen). */
        val successMessage: UiText? = null
    )

    private val _state = MutableStateFlow(ArtifactsUiState())
    val state: StateFlow<ArtifactsUiState> = _state.asStateFlow()

    /** Request serial: a response landing after the scope/target moved is discarded. */
    /** Listing request serial: a page landing after the scope moved (or a newer listing started) is discarded. */
    private var listSerial = 0L
    /** Detail request serial (preview / versions): a response landing after the target moved is discarded. */
    private var detailSerial = 0L

    /**
     * Opens the browser for [access]. The previous scope's rows, versions
     * and preview are dropped FIRST — another project's data can never be
     * shown under the new scope, even transiently.
     */
    fun open(access: ProjectArtifactAccess) {
        detailSerial += 1
        val serial = ++listSerial
        _state.value = ArtifactsUiState(scope = access, isLoading = true)
        viewModelScope.launch {
            val project = runCatching { projectRuntimeService.getProject(access.workspaceId, access.projectId) }.getOrNull()
            if (serial != listSerial) return@launch
            val page = runCatching { withContext(ioDispatcher) { artifactService.browseProjectArtifacts(access) } }
            if (serial != listSerial) return@launch
            page
                .onSuccess { loaded ->
                    _state.update {
                        it.copy(
                            projectName = project?.name,
                            items = loaded?.items?.map { d -> ArtifactRow(d) } ?: emptyList(),
                            nextCursor = loaded?.nextCursor,
                            isLoading = false,
                            hasLoaded = true,
                            error = if (loaded == null) UiText.Res("art_vm_project_not_accessible") else null
                        )
                    }
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(
                            projectName = project?.name,
                            isLoading = false,
                            hasLoaded = true,
                            error = UiText.Res("art_vm_load_failed", listOf(e.localizedMessage ?: ""))
                        )
                    }
                }
        }
    }

    /** §4.3.5: an explicit refresh (the listing is a snapshot, not a flow). */
    fun refresh() {
        val access = _state.value.scope ?: return
        val serial = ++listSerial
        _state.update { it.copy(isLoading = true, isLoadingMore = false, error = null, isPreviewLoading = false) }
        viewModelScope.launch {
            val page = runCatching { withContext(ioDispatcher) { artifactService.browseProjectArtifacts(access) } }
            if (serial != listSerial) return@launch
            page
                .onSuccess { loaded ->
                    // Keep the body states already verified for rows that are still listed.
                    val known = _state.value.items.associate { it.descriptor.id to it.bodyState }
                    _state.update {
                        it.copy(
                            items = loaded?.items?.map { d -> ArtifactRow(d, known[d.id] ?: BodyState.UNKNOWN) } ?: emptyList(),
                            nextCursor = loaded?.nextCursor,
                            isLoading = false,
                            hasLoaded = true,
                            error = if (loaded == null) UiText.Res("art_vm_project_not_accessible") else null
                        )
                    }
                }
                .onFailure { e ->
                    _state.update { it.copy(isLoading = false, hasLoaded = true, error = UiText.Res("art_vm_load_failed", listOf(e.localizedMessage ?: ""))) }
                }
        }
    }

    /** Retry after a failed listing (same read, same scope). */
    fun retry() = refresh()

    /** §4.3.5: fetch the next page when (and only when) the cursor says more rows exist. */
    fun loadMore() {
        val current = _state.value
        val access = current.scope ?: return
        val cursor = current.nextCursor ?: return
        if (current.isLoadingMore) return
        val serial = listSerial
        _state.update { it.copy(isLoadingMore = true) }
        viewModelScope.launch {
            val page = runCatching { withContext(ioDispatcher) { artifactService.browseProjectArtifacts(access, cursor) } }
            if (serial != listSerial) return@launch
            page
                .onSuccess { loaded ->
                    val known = _state.value.items.associate { it.descriptor.id to it.bodyState }
                    _state.update { s ->
                        val merged = (s.items + (loaded?.items ?: emptyList()).map { d -> ArtifactRow(d, known[d.id] ?: BodyState.UNKNOWN) })
                            .distinctBy { it.descriptor.id }
                        s.copy(
                            items = merged,
                            nextCursor = loaded?.nextCursor,
                            isLoadingMore = false,
                            error = if (loaded == null) UiText.Res("art_vm_project_not_accessible") else null
                        )
                    }
                }
                .onFailure { e ->
                    _state.update { it.copy(isLoadingMore = false, error = UiText.Res("art_vm_load_more_failed", listOf(e.localizedMessage ?: ""))) }
                }
        }
    }

    /** Verifies the row's body (§4.3.6) and opens the browser's own read-only preview. */
    fun preview(row: ArtifactRow) {
        val access = _state.value.scope ?: return
        if (row.descriptor.id != _state.value.versionTarget?.descriptor?.id) closeVersions()
        val serial = ++detailSerial
        _state.update { it.copy(isPreviewLoading = true, previewError = null, preview = null) }
        viewModelScope.launch {
            val available = runCatching { withContext(ioDispatcher) { artifactService.projectArtifactBodyAvailable(access, row.descriptor.id) } }
                .getOrNull()
            val bytes = runCatching { withContext(ioDispatcher) { artifactService.readProjectArtifactContent(access, row.descriptor.id) } }
                .getOrNull()
            if (serial != detailSerial) return@launch
            markBody(row.descriptor.id, if (available == true && bytes != null) BodyState.AVAILABLE else BodyState.MISSING)
            if (bytes == null) {
                _state.update { it.copy(isPreviewLoading = false, previewError = UiText.Res("art_vm_content_unavailable")) }
                return@launch
            }
            val raw = bytes.toString(Charsets.UTF_8)
            val truncated = raw.length > previewMaxChars
            _state.update {
                it.copy(
                    isPreviewLoading = false,
                    preview = ArtifactPreview(row.descriptor.id, row.descriptor.name, null, if (truncated) raw.take(previewMaxChars) else raw, truncated)
                )
            }
        }
    }

    fun closePreview() {
        detailSerial += 1
        _state.update { it.copy(preview = null, previewError = null, isPreviewLoading = false) }
    }

    /** Opens the version sheet for [row] (§4.3.2: the listing is scope-authorized by the service). */
    fun openVersions(row: ArtifactRow) {
        val access = _state.value.scope ?: return
        val serial = ++detailSerial
        _state.update { it.copy(versionTarget = row, versions = null, isLoadingVersions = true, versionsError = null, preview = null, previewError = null) }
        viewModelScope.launch {
            val loaded = runCatching { withContext(ioDispatcher) { artifactService.listProjectArtifactVersions(access, row.descriptor.id) } }
                .getOrNull()
            if (serial != detailSerial) return@launch
            _state.update {
                it.copy(
                    isLoadingVersions = false,
                    versions = loaded,
                    versionsError = if (loaded == null) UiText.Res("art_vm_versions_unavailable") else null
                )
            }
        }
    }

    fun closeVersions() {
        detailSerial += 1
        _state.update { it.copy(versionTarget = null, versions = null, isLoadingVersions = false, versionsError = null, isRollingBack = false) }
    }

    /** Reads ONE version into the browser preview (never edits; the canvas stays the editor). */
    fun previewVersion(version: Int) {
        val access = _state.value.scope ?: return
        val row = _state.value.versionTarget ?: return
        val serial = ++detailSerial
        _state.update { it.copy(isPreviewLoading = true, previewError = null, preview = null) }
        viewModelScope.launch {
            val bytes = runCatching { withContext(ioDispatcher) { artifactService.readProjectArtifactVersion(access, row.descriptor.id, version) } }
                .getOrNull()
            if (serial != detailSerial) return@launch
            if (bytes == null) {
                _state.update { it.copy(isPreviewLoading = false, previewError = UiText.Res("art_vm_content_unavailable")) }
                return@launch
            }
            val raw = bytes.toString(Charsets.UTF_8)
            val truncated = raw.length > previewMaxChars
            _state.update {
                it.copy(
                    isPreviewLoading = false,
                    preview = ArtifactPreview(row.descriptor.id, row.descriptor.name, version, if (truncated) raw.take(previewMaxChars) else raw, truncated)
                )
            }
        }
    }

    /**
     * Rollback (§4.3.2 / §8.2): append-only, authorized by the service for
     * the pinned scope only. The listing and the versions are reloaded
     * afterwards — the UI never advances ahead of durable truth.
     */
    fun rollbackTo(version: Int) {
        val access = _state.value.scope ?: return
        val row = _state.value.versionTarget ?: return
        if (_state.value.isRollingBack) return
        _state.update { it.copy(isRollingBack = true, versionsError = null) }
        viewModelScope.launch {
            val result = runCatching { withContext(ioDispatcher) { artifactService.rollbackProjectArtifactVersion(access, row.descriptor.id, version) } }
                .getOrNull()
            if (_state.value.scope != access) return@launch
            // The user may have closed the sheet (or moved on) while this ran.
            fun sheetStillOnRow() = _state.value.versionTarget?.descriptor?.id == row.descriptor.id
            if (result == null) {
                if (sheetStillOnRow()) {
                    _state.update { it.copy(isRollingBack = false, versionsError = UiText.Res("art_vm_rollback_rejected")) }
                }
                return@launch
            }
            _state.update { it.copy(isRollingBack = false, successMessage = UiText.Res("art_vm_rolled_back", listOf(result.version))) }
            // The snapshot changed: reload the listing and the versions (each
            // under its own request serial — neither discards the other).
            refresh()
            if (sheetStillOnRow()) openVersions(row)
        }
    }

    private fun markBody(artifactId: String, body: BodyState) {
        _state.update { s ->
            s.copy(
                items = s.items.map { if (it.descriptor.id == artifactId) it.copy(bodyState = body) else it },
                versionTarget = s.versionTarget?.let { if (it.descriptor.id == artifactId) it.copy(bodyState = body) else it }
            )
        }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    fun dismissSuccess() {
        _state.update { it.copy(successMessage = null) }
    }
}
