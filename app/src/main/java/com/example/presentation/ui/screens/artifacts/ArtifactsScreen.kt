package com.example.presentation.ui.screens.artifacts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.core.artifact.ArtifactDescriptor
import com.example.domain.core.artifact.ArtifactType
import com.example.presentation.state.ChatArtifactRef
import com.example.presentation.state.UiText
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.format.displayDateTime
import com.example.presentation.ui.format.displayFileSize
import com.example.presentation.viewmodel.ArtifactsViewModel

/**
 * PHASE 5 (Contract V1.2 §4.3 / §9 — P5-F3): the project-scoped Artifact
 * Browser. Composition only — every read, authorization and mutation lives
 * in [ArtifactsViewModel] and the ArtifactService; this screen renders the
 * feature's real states (Loading / Empty / Error + Retry / Success, a
 * reliable "more results exist" footer, a MISSING-body state that is never
 * hidden) and never invents a value a row does not carry.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtifactsScreen(
    viewModel: ArtifactsViewModel,
    /** The LIVE active workspace (null = none) — decides whether Studio may open a row. */
    activeWorkspaceId: String?,
    /** The LIVE active project (null = none). */
    activeProjectId: Long?,
    /** True when the browser's project IS the live active project of the live active workspace. */
    owningProjectIsActive: Boolean,
    /** Explicit user act: switch the active project to the browser's project. */
    onSwitchToOwningProject: () -> Unit,
    /** Opens the row in Studio — only ever called when [owningProjectIsActive]. */
    onOpenInStudio: (ChatArtifactRef) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    var rollbackTarget by remember { mutableStateOf<Int?>(null) }

    Scaffold(
        modifier = modifier.testTag("artifacts_screen"),
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("btn_artifacts_back")) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.art_back_cd)
                        )
                    }
                },
                title = {
                    Column {
                        Text(stringResource(R.string.art_title), style = MaterialTheme.typography.titleMedium)
                        state.projectName?.let {
                            Text(
                                stringResource(R.string.art_project_subtitle, it),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.refresh() },
                        enabled = !state.isLoading,
                        modifier = Modifier.testTag("btn_artifacts_refresh")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.art_refresh_cd))
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            // The Studio-context line: honest about whether a row may be opened here.
            StudioContextLine(
                activeWorkspaceId = activeWorkspaceId,
                scopeWorkspaceId = state.scope?.workspaceId,
                owningProjectIsActive = owningProjectIsActive,
                onSwitchToOwningProject = onSwitchToOwningProject
            )
            val listError: UiText? = state.error
            if (state.isLoading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .testTag("artifacts_loading"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(stringResource(R.string.art_loading), style = MaterialTheme.typography.bodyMedium)
                }
            } else if (listError != null && state.items.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .testTag("artifacts_error")
                ) {
                    Text(
                        text = uiString(listError),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = { viewModel.retry() },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("btn_artifacts_retry")
                    ) { Text(stringResource(R.string.art_retry)) }
                }
            } else if (state.hasLoaded && state.items.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .testTag("artifacts_empty")
                ) {
                    Text(stringResource(R.string.art_empty_title), style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(R.string.art_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().testTag("artifacts_list"),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(state.items, key = { it.descriptor.id }) { row ->
                        ArtifactRowCard(
                            row = row.descriptor,
                            bodyState = row.bodyState,
                            onPreview = { viewModel.preview(row) },
                            onVersions = { viewModel.openVersions(row) },
                            onOpenInStudio = { onOpenInStudio(row.descriptor.toRef()) },
                            owningProjectIsActive = owningProjectIsActive
                        )
                    }
                    item(key = "__footer") {
                        when {
                            state.isLoadingMore -> Text(
                                stringResource(R.string.art_loading_more),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                            state.nextCursor != null -> OutlinedButton(
                                onClick = { viewModel.loadMore() },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .heightIn(min = 48.dp)
                                    .testTag("btn_artifacts_load_more")
                            ) { Text(stringResource(R.string.art_load_more)) }
                            else -> Text(
                                stringResource(R.string.art_end_of_list),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .padding(16.dp)
                                    .testTag("artifacts_end_of_list")
                            )
                        }
                    }
                }
            }
            listError?.takeIf { state.items.isNotEmpty() }?.let { err ->
                Text(
                    text = uiString(err),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
        }
    }

    // ---- versions sheet ----
    val versionTarget = state.versionTarget
    if (versionTarget != null) {
        ModalBottomSheet(
            onDismissRequest = { viewModel.closeVersions() },
            modifier = Modifier.testTag("artifact_versions_sheet")
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
                Text(
                    stringResource(R.string.art_versions_title, versionTarget.descriptor.name),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                val versionsError: UiText? = state.versionsError
                when {
                    state.isLoadingVersions -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(stringResource(R.string.art_versions_loading))
                    }
                    versionsError != null -> Text(
                        text = uiString(versionsError),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("artifact_versions_error")
                    )
                    else -> LazyColumn(
                        modifier = Modifier.heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(state.versions.orEmpty(), key = { it.version }) { v ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("artifact_version_${v.version}"),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (v.isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                                )
                            ) {
                                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            stringResource(R.string.art_version_label, v.version) +
                                                if (v.isCurrent) " • " + stringResource(R.string.art_version_current) else "",
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = listOfNotNull(
                                                v.sizeBytes.let { displayFileSize(it) },
                                                v.createdAtEpochMs.let { displayDateTime(it) },
                                                v.note
                                            ).joinToString(" • "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TextButton(
                                        onClick = { viewModel.previewVersion(v.version) },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("btn_preview_version_${v.version}")
                                    ) { Text(stringResource(R.string.art_preview)) }
                                    TextButton(
                                        onClick = { rollbackTarget = v.version },
                                        enabled = !v.isCurrent && !state.isRollingBack,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("btn_rollback_version_${v.version}")
                                    ) { Text(stringResource(R.string.art_rollback)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    rollbackTarget?.let { target ->
        val name = state.versionTarget?.descriptor?.name.orEmpty()
        AlertDialog(
            onDismissRequest = { rollbackTarget = null },
            title = { Text(stringResource(R.string.art_rollback_confirm_title)) },
            text = { Text(stringResource(R.string.art_rollback_confirm_body, target, name)) },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.rollbackTo(target); rollbackTarget = null },
                    modifier = Modifier.testTag("btn_confirm_rollback")
                ) { Text(stringResource(R.string.art_rollback)) }
            },
            dismissButton = {
                TextButton(onClick = { rollbackTarget = null }) { Text(stringResource(R.string.art_cancel)) }
            }
        )
    }

    // ---- browser preview (read-only; the canvas stays the editor) ----
    val preview = state.preview
    if (preview != null || state.isPreviewLoading || state.previewError != null) {
        AlertDialog(
            onDismissRequest = { viewModel.closePreview() },
            title = {
                Text(
                    preview?.name ?: stringResource(R.string.art_preview),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column {
                    val previewError: UiText? = state.previewError
                    when {
                        state.isPreviewLoading -> Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(stringResource(R.string.art_preview_loading))
                        }
                        previewError != null -> Text(
                            text = uiString(previewError),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("artifact_preview_error")
                        )
                        else -> Text(
                            text = preview?.content.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 24,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("artifact_preview_content")
                        )
                    }
                    if (preview?.isTruncated == true) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.art_preview_truncated),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.closePreview() }) { Text(stringResource(R.string.art_close)) }
            }
        )
    }
}

/** The Studio-context line — says plainly whether rows may be opened in Studio from here. */
@Composable
private fun StudioContextLine(
    activeWorkspaceId: String?,
    scopeWorkspaceId: String?,
    owningProjectIsActive: Boolean,
    onSwitchToOwningProject: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        when {
            owningProjectIsActive -> Text(
                stringResource(R.string.art_context_ready),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("art_context_ready")
            )
            scopeWorkspaceId != null && activeWorkspaceId == scopeWorkspaceId -> {
                Text(
                    stringResource(R.string.art_context_other_project),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = onSwitchToOwningProject,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_switch_to_owning_project")
                ) { Text(stringResource(R.string.art_switch_to_owning_project)) }
            }
            else -> Text(
                stringResource(R.string.art_context_other_workspace),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("art_context_other_workspace")
            )
        }
    }
}

@Composable
private fun ArtifactRowCard(
    row: ArtifactDescriptor,
    bodyState: ArtifactsViewModel.BodyState,
    onPreview: () -> Unit,
    onVersions: () -> Unit,
    onOpenInStudio: () -> Unit,
    owningProjectIsActive: Boolean
) {
    val bodyStateLabel = when (bodyState) {
        ArtifactsViewModel.BodyState.MISSING -> stringResource(R.string.art_body_missing)
        ArtifactsViewModel.BodyState.AVAILABLE -> stringResource(R.string.art_body_available)
        ArtifactsViewModel.BodyState.UNKNOWN -> null
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("artifact_row_${row.id}")
            .semantics { if (bodyStateLabel != null) stateDescription = bodyStateLabel },
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = row.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = artifactTypeLabel(row.type),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1
                )
            }
            Text(
                text = listOfNotNull(
                    row.sizeBytes.let { displayFileSize(it) },
                    row.updatedAtEpochMs.takeIf { it > 0L }?.let { displayDateTime(it) }
                ).joinToString(" • "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            // Source: ONLY what the row really carries (never fabricated).
            Text(
                text = if (row.turnId != null) stringResource(R.string.art_source_turn, row.turnId)
                else stringResource(R.string.art_source_none),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("artifact_source_${row.id}")
            )
            bodyStateLabel?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (bodyState == ArtifactsViewModel.BodyState.MISSING) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("artifact_body_${row.id}")
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 4.dp)
            ) {
                TextButton(
                    onClick = onPreview,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_preview_artifact_${row.id}")
                ) { Text(stringResource(R.string.art_preview)) }
                TextButton(
                    onClick = onVersions,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_versions_artifact_${row.id}")
                ) { Text(stringResource(R.string.art_versions)) }
                // Disabled controls explain why (§9.7): the reason is spelled out
                // right below the row and carried on the control's semantics.
                val blockedReason = if (!owningProjectIsActive) stringResource(R.string.art_open_in_studio_blocked)
                else if (bodyState == ArtifactsViewModel.BodyState.MISSING) stringResource(R.string.art_body_missing)
                else null
                TextButton(
                    onClick = onOpenInStudio,
                    enabled = blockedReason == null,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_open_in_studio_${row.id}")
                        .semantics { if (blockedReason != null) contentDescription = blockedReason },
                ) { Text(stringResource(R.string.art_open_in_studio)) }
            }
            if (!owningProjectIsActive) {
                Text(
                    text = stringResource(R.string.art_open_in_studio_blocked),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("artifact_open_blocked_${row.id}")
                )
            }
        }
    }
}

/** The REAL type enum as text (an unknown value is shown as-is, never guessed). */
@Composable
private fun artifactTypeLabel(type: ArtifactType): String = when (type) {
    ArtifactType.FILE -> stringResource(R.string.art_type_file)
    ArtifactType.FOLDER -> stringResource(R.string.art_type_folder)
    ArtifactType.SESSION_TRANSCRIPT -> stringResource(R.string.art_type_transcript)
    ArtifactType.PROJECT_PACKAGE -> stringResource(R.string.art_type_package)
    ArtifactType.SNAPSHOT -> stringResource(R.string.art_type_snapshot)
    ArtifactType.GENERATED_REPORT -> stringResource(R.string.art_type_report)
    ArtifactType.IMAGE -> stringResource(R.string.art_type_image)
    ArtifactType.ATTACHMENT -> stringResource(R.string.art_type_attachment)
    ArtifactType.DATASET -> stringResource(R.string.art_type_dataset)
    ArtifactType.GENERATED_ARTIFACT -> stringResource(R.string.art_type_generated)
}

private fun ArtifactDescriptor.toRef(): ChatArtifactRef = ChatArtifactRef(
    artifactId = id,
    name = name,
    type = type.name,
    mimeType = mimeType,
    sizeBytes = sizeBytes,
    storageUri = storageUri
)

/** The defensive no-scope state (never a fabricated listing). */
@Composable
fun ArtifactsUnavailable(onBack: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp).testTag("artifacts_unavailable")) {
        Text(stringResource(R.string.art_unavailable), style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp).testTag("btn_artifacts_back")) {
            Text(stringResource(R.string.art_back))
        }
    }
}

