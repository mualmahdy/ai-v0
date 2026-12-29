package com.example.presentation.ui.screens.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.presentation.state.ChatArtifactRef
import com.example.presentation.state.UiText
import com.example.presentation.viewmodel.StudioViewModel
import com.example.presentation.ui.format.displayFileSize
import com.example.presentation.ui.format.uiString
import com.example.presentation.state.isTextuallyPreviewable

/**
 * ============================================================================
 * SmartArtifactCanvas — the conversation's ARTIFACT PREVIEW surface
 * (CHAT FINAL CLOSURE §10)
 * ============================================================================
 *
 * THE SCOPE INVARIANT: conversation artifact cards open ONLY through the
 * ViewModel's scope-aware read (the real ArtifactService authorization
 * path). This canvas RENDERS; it never reads, never decodes binary
 * content, and never fabricates a preview for an unsupported type — the
 * honest degradation message is the "preview" for those.
 *
 * THE RENDERING CONTRACT: markdown artifacts ride the SAME unified rich
 * pipeline as assistant messages (one parser, one tolerance contract, one
 * test suite — the frontier series' §9 invariant); every other textual
 * artifact renders as selectable monospace. The preview cap lives in the
 * ViewModel (a visible truncation notice, never a silent cut).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SmartArtifactCanvas(
    artifact: ChatArtifactRef?,
    content: String?,
    isLoading: Boolean,
    /** PHASE 3 (Wave 2): the honest read/preview failure — resource-keyed. */
    error: UiText?,
    /** PHASE 3 (Wave 2): true when the preview text was truncated at the cap. */
    isTruncated: Boolean = false,
    onEdit: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** CLOSURE §8: the artifact's version history (empty = not loaded). */
    versions: List<com.example.application.artifacts.ArtifactService.ArtifactVersionInfo> = emptyList(),
    /** CLOSURE §8: opens/refreshes the version history. */
    onLoadVersions: () -> Unit = {},
    /** CLOSURE §8: persists edited content as the NEXT version. */
    onSaveVersion: (String) -> Unit = {},
    /** CLOSURE §8: rolls the artifact back to an older version. */
    onRollbackVersion: (Int) -> Unit = {},
    /**
     * FIW Stage 1: export-to-device (SAF CreateDocument — a REAL file save,
     * byte-exact for every artifact type). The screen owns the launcher.
     */
    onExport: () -> Unit = {},
    /** FIW Stage 1: share as a REAL stream (FileProvider content uri). */
    onShare: () -> Unit = {},
    /**
     * PHASE 5 (Contract V1.2 §8.2 — P5-F4): reports whether the edit buffer
     * currently differs from the saved content (unsaved edits the user would
     * lose if the canvas closed). Pure report — the canvas keeps its state.
     */
    onUnsavedEditsChanged: (Boolean) -> Unit = {}
) {
    val clipboard = LocalClipboardManager.current
    // CLOSURE §8: the editable edit surface (content + save-as-new-version).
    var editing by rememberSaveable(artifact?.name ?: "") { mutableStateOf(false) }
    var editBuffer by rememberSaveable(artifact?.name ?: "") { mutableStateOf("") }
    var versionsOpen by rememberSaveable(artifact?.name ?: "") { mutableStateOf(false) }
    // Load the version history when an artifact opens (once per artifact).
    LaunchedEffect(artifact?.artifactId) {
        if (artifact != null) onLoadVersions()
    }
    // PHASE 5 (§8.2): unsaved edits = editing with a buffer that differs from
    // the saved content. Reported to the owner so a context switch can ask
    // before discarding; reset whenever the artifact changes or editing ends.
    LaunchedEffect(editing, editBuffer, content, artifact?.artifactId) {
        onUnsavedEditsChanged(artifact != null && editing && editBuffer != (content ?: ""))
    }
    Surface(
        tonalElevation = 2.dp,
        modifier = modifier.testTag("smart_artifact_canvas")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val selected = artifact
            if (selected == null) {
                Text(
                    text = stringResource(R.string.chat_artifact_none_selected),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                // ---- The canvas header: identity + the three actions ----
                // F-03 (responsive): two-line header — the identity Row keeps
                // its weight(1f) name column, and the SIX 48dp actions flow
                // onto their own row so they never starve the name at pane
                // widths. All artifact_* testTags are unchanged.
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (selected.type.equals("FOLDER", ignoreCase = true)) {
                                Icons.Default.Folder
                            } else {
                                Icons.AutoMirrored.Filled.InsertDriveFile
                            },
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = selected.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${selected.mimeType} • ${displayFileSize(selected.sizeBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        IconButton(
                            onClick = { content?.let { clipboard.setText(AnnotatedString(it)) } },
                            enabled = !content.isNullOrEmpty(),
                            modifier = Modifier.testTag("artifact_copy")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.chat_artifact_copy_content_cd))
                        }
                        IconButton(
                            onClick = onEdit,
                            modifier = Modifier.testTag("artifact_request_edit")
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.chat_artifact_request_edit_cd))
                        }
                        // CLOSURE §8 (version lifecycle): the versions surface —
                        // history + rollback for THIS artifact.
                        IconButton(
                            onClick = { versionsOpen = true },
                            modifier = Modifier.testTag("artifact_versions")
                        ) {
                            Icon(Icons.Default.History, contentDescription = stringResource(R.string.chat_artifact_versions_cd))
                        }
                        // FIW Stage 1: the export cycle — a REAL save-to-device
                        // through SAF (byte-exact, works for binary artifacts too).
                        IconButton(
                            onClick = onExport,
                            modifier = Modifier.testTag("artifact_export")
                        ) {
                            Icon(Icons.Default.SaveAlt, contentDescription = stringResource(R.string.chat_artifact_export_cd))
                        }
                        // FIW Stage 1: the share cycle — a REAL file stream through
                        // the FileProvider (never a text-only fake for binaries).
                        IconButton(
                            onClick = onShare,
                            modifier = Modifier.testTag("artifact_share")
                        ) {
                            Icon(Icons.Default.Share, contentDescription = stringResource(R.string.chat_artifact_share_cd))
                        }
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier.testTag("artifact_close")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.chat_artifact_close_cd))
                        }
                    }
                }

                // ---- The canvas body: honest states, exactly one at a time ----
                // PHASE 3 (Wave 2): the error channel resolves at display.
                val resolvedCanvasError = error?.let { uiString(it) }
                when {
                    isLoading -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        }
                    }
                    !resolvedCanvasError.isNullOrBlank() -> {
                        Text(
                            text = resolvedCanvasError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("artifact_error")
                        )
                    }
                    content.isNullOrEmpty() && !selected.isTextuallyPreviewable() -> {
                        Text(
                            text = stringResource(R.string.chat_artifact_preview_unsupported),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    content.isNullOrEmpty() -> {
                        Text(
                            text = stringResource(R.string.chat_artifact_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    selected.mimeType.substringBefore(';').trim().lowercase() == "text/markdown" ||
                        selected.name.endsWith(".md", ignoreCase = true) ||
                        selected.name.endsWith(".markdown", ignoreCase = true) -> {
                        if (editing) {
                            // CLOSURE §8 (Edit → Version): a REVIEWABLE edit —
                            // saving creates the NEXT version; nothing is
                            // silently overwritten.
                            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                                androidx.compose.material3.OutlinedTextField(
                                    value = editBuffer,
                                    onValueChange = { newEditValue -> editBuffer = newEditValue },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 160.dp)
                                        .testTag("artifact_edit_field"),
                                    label = { androidx.compose.material3.Text(stringResource(R.string.chat_artifact_edit_label)) }
                                )
                                androidx.compose.material3.Button(
                                    onClick = {
                                        onSaveVersion(editBuffer)
                                        editing = false
                                    },
                                    enabled = editBuffer.isNotBlank(),
                                    modifier = Modifier
                                        .padding(top = 8.dp)
                                        .testTag("artifact_save_version")
                                ) { androidx.compose.material3.Text(stringResource(R.string.chat_artifact_save_version)) }
                            }
                        } else {
                            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                                RichMarkdownContent(markdown = content, modifier = Modifier.fillMaxWidth())
                                if (isTruncated) {
                                    androidx.compose.material3.Text(
                                        text = stringResource(
                                        R.string.chat_vm_preview_truncated_note,
                                        com.example.presentation.viewmodel.StudioViewModel.ARTIFACT_PREVIEW_MAX_CHARS
                                    ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                                // CLOSURE §8: direct-edit entry — opens the
                                // reviewable edit surface (save = NEW version).
                                androidx.compose.material3.TextButton(
                                    onClick = {
                                        editBuffer = content ?: ""
                                        editing = true
                                    },
                                    modifier = Modifier
                                        .padding(top = 4.dp)
                                        .testTag("artifact_inline_edit")
                                ) {
                                    Icon(
                                        Icons.Default.Edit,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.size(4.dp))
                                    androidx.compose.material3.Text(stringResource(R.string.chat_artifact_inline_edit))
                                }
                            }
                        }
                    }
                    else -> {
                        SelectionContainer {
                            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                                Text(
                                    text = content,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (isTruncated) {
                                    androidx.compose.material3.Text(
                                        text = stringResource(
                                        R.string.chat_vm_preview_truncated_note,
                                        com.example.presentation.viewmodel.StudioViewModel.ARTIFACT_PREVIEW_MAX_CHARS
                                    ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // CLOSURE §8: the VERSIONS SHEET (history + rollback).
                if (versionsOpen) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { versionsOpen = false },
                        title = { androidx.compose.material3.Text(stringResource(R.string.chat_artifact_versions_title)) },
                        text = {
                            androidx.compose.foundation.lazy.LazyColumn {
                                items(
                                    versions.size,
                                    key = { versions[it].version }
                                ) { index ->
                                    val version = versions[index]
                                    androidx.compose.foundation.layout.Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp)
                                    ) {
                                        androidx.compose.foundation.layout.Row(
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            androidx.compose.foundation.layout.Column(
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                androidx.compose.material3.Text(
                                                    stringResource(R.string.chat_artifact_version_entry, version.version) +
                                                            if (version.isCurrent) stringResource(R.string.chat_artifact_version_current) else "",
                                                    fontWeight = FontWeight.Bold,
                                                    style = MaterialTheme.typography.titleSmall
                                                )
                                                androidx.compose.material3.Text(
                                                    text = (version.note ?: "") + " • " +
                                                            displayFileSize(version.sizeBytes),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (!version.isCurrent) {
                                                androidx.compose.material3.TextButton(
                                                    onClick = {
                                                        onRollbackVersion(version.version)
                                                        versionsOpen = false
                                                    },
                                                    modifier = Modifier.testTag("artifact_rollback_${version.version}")
                                                ) { androidx.compose.material3.Text(stringResource(R.string.chat_artifact_rollback)) }
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = {},
                        dismissButton = {
                            androidx.compose.material3.TextButton(
                                onClick = { versionsOpen = false }
                            ) { androidx.compose.material3.Text(stringResource(R.string.chat_artifact_close)) }
                        }
                    )
                }
            }
        }
    }
}

/**
 * ARTIFACT CANVAS (§10): the ONE conversation artifact card — a single
 * renderer for assistant messages and capability results (two inline
 * copies is how the duplicated-parser drift started; one card, one
 * contract). The card OPENS the scope-aware preview; it never renders
 * content itself (no fabricated thumbnails — the UI-DESIGN closure's
 * honest-preview rule).
 */
@Composable
internal fun ArtifactCard(
    artifact: ChatArtifactRef,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val openArtifactDescription = stringResource(R.string.chat_artifact_open_cd, artifact.name)
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .heightIn(min = 48.dp)
            .semantics { contentDescription = openArtifactDescription }
            .testTag("artifact_card_${artifact.artifactId}")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (artifact.type.equals("FOLDER", ignoreCase = true)) Icons.Default.Folder
                else Icons.AutoMirrored.Filled.InsertDriveFile,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.size(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = artifact.name,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${artifact.mimeType} • ${displayFileSize(artifact.sizeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = stringResource(R.string.chat_artifact_open),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
