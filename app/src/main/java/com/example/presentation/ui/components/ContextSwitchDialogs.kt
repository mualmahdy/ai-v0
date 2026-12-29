package com.example.presentation.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.presentation.state.RenameWorkspaceDraft
import com.example.presentation.state.UnsavedWork
import com.example.presentation.viewmodel.ProjectsViewModel
import com.example.presentation.viewmodel.SettingsViewModel

/**
 * PHASE 5 (Contract V1.2 §4.4.B / §8 — P5-F4): the workspace-switch
 * confirmation. Composed by the shell whenever SettingsViewModel holds a
 * pending switch — ONE dialog serves the top-bar switcher and the Settings
 * manager. It states only what is proven: the live executions counted in
 * the CURRENT workspace, and that an invocation stays bound to its pinned
 * original context (never re-bound to the new workspace). No promise that
 * the execution is followed on screen; no per-workspace indicator.
 */
@Composable
fun WorkspaceSwitchConfirmDialog(
    pending: SettingsViewModel.PendingWorkspaceSwitch,
    currentWorkspaceName: String?,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.ws_switch_confirm_title)) },
        text = {
            Column {
                Text(stringResource(R.string.ws_switch_confirm_target, pending.targetWorkspaceName))
                if (pending.activeExecutionCount > 0) {
                    Text(
                        stringResource(R.string.ws_switch_confirm_execution, pending.activeExecutionCount, currentWorkspaceName ?: ""),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ws_switch_reason_execution")
                    )
                    Text(stringResource(R.string.ws_switch_confirm_execution_pinned))
                }
                if (pending.unsavedWork.isPresent) {
                    UnsavedWorkLines(pending.unsavedWork)
                    Text(stringResource(R.string.ws_switch_confirm_discard))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("btn_confirm_workspace_switch")
            ) { Text(stringResource(R.string.ws_switch_confirm)) }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("btn_cancel_workspace_switch")
            ) { Text(stringResource(R.string.ws_switch_stay)) }
        }
    )
}

/**
 * PHASE 5 (Contract V1.2 §8 — F1/F4): the project-switch confirmation held by
 * ProjectsViewModel (open another project, or archive/trash the CURRENT
 * project — both re-scope Studio).
 */
@Composable
fun ProjectSwitchConfirmDialog(
    pending: ProjectsViewModel.PendingProjectSwitch,
    projectName: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    val actionText = when (pending.action) {
        ProjectsViewModel.PendingProjectSwitch.PendingAction.OPEN ->
            stringResource(R.string.proj_switch_confirm_open, projectName)
        ProjectsViewModel.PendingProjectSwitch.PendingAction.CREATE ->
            stringResource(R.string.proj_switch_confirm_create, pending.targetName.orEmpty())
        ProjectsViewModel.PendingProjectSwitch.PendingAction.ARCHIVE ->
            stringResource(R.string.proj_switch_confirm_archive, projectName)
        ProjectsViewModel.PendingProjectSwitch.PendingAction.TRASH ->
            stringResource(R.string.proj_switch_confirm_trash, projectName)
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.proj_switch_confirm_title)) },
        text = {
            Column {
                Text(actionText)
                UnsavedWorkLines(pending.unsavedWork)
                Text(stringResource(R.string.ws_switch_confirm_discard))
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("btn_confirm_project_switch")
            ) { Text(stringResource(R.string.proj_switch_confirm)) }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("btn_cancel_project_switch")
            ) { Text(stringResource(R.string.ws_switch_stay)) }
        }
    )
}

/** The real unsaved items, each as text (never a count-less "you may lose work"). */
@Composable
private fun UnsavedWorkLines(work: UnsavedWork) {
    Column(modifier = Modifier.testTag("unsaved_work_lines")) {
        if (work.composerDraft) Text(stringResource(R.string.unsaved_composer_draft))
        if (work.attachmentDrafts > 0) Text(stringResource(R.string.unsaved_attachment_drafts, work.attachmentDrafts))
        if (work.importingAttachment) Text(stringResource(R.string.unsaved_import_in_flight))
        if (work.artifactCanvasEdits) Text(stringResource(R.string.unsaved_canvas_edits))
    }
}

/**
 * PHASE 5 (§4.4.C — P5-F4): the rename field with its inline reason. Kept
 * popup-free on purpose: Compose text fields inside Popup-based containers
 * (AlertDialog/Dialog) never settle under Robolectric (upstream
 * issuetracker.google.com/issues/503993979), so the rules are pinned on this
 * composable on the JVM and the assembled dialog on a device
 * (RenameWorkspaceDialogDeviceTest).
 */
@Composable
fun RenameWorkspaceField(
    draft: String,
    onDraftChange: (String) -> Unit,
    problem: RenameWorkspaceDraft.Problem?,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = draft,
        onValueChange = { if (it.length <= RenameWorkspaceDraft.INPUT_CAP) onDraftChange(it) },
        singleLine = true,
        label = { Text(stringResource(R.string.ws_rename_label)) },
        isError = problem != null,
        supportingText = {
            val reason = when (problem) {
                RenameWorkspaceDraft.Problem.BLANK -> stringResource(R.string.ws_rename_blank)
                RenameWorkspaceDraft.Problem.TOO_LONG -> stringResource(R.string.ws_rename_too_long)
                RenameWorkspaceDraft.Problem.REJECTED -> stringResource(R.string.ws_rename_failed)
                null -> null
            }
            if (reason != null) Text(reason, modifier = Modifier.testTag("ws_rename_reason"))
        },
        modifier = modifier
            .fillMaxWidth()
            .testTag("ws_rename_field")
    )
}

/**
 * PHASE 5 (Contract V1.2 §4.4.C / §8 — P5-F4): the Workspace rename dialog —
 * STATELESS. The draft is owned by SettingsViewModel (it survives an Activity
 * recreation and the dialog's own popup lifetime); a rejection is shown
 * inline with its reason; nothing is submitted before the user confirms.
 */
@Composable
fun RenameWorkspaceDialog(
    initialName: String,
    draft: String,
    rejectionKey: String?,
    onDraftChange: (String) -> Unit,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val problem = RenameWorkspaceDraft.problemOf(draft, rejected = rejectionKey != null)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ws_rename_title)) },
        text = {
            Column {
                RenameWorkspaceField(draft = draft, onDraftChange = onDraftChange, problem = problem)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(draft) },
                enabled = RenameWorkspaceDraft.canSave(draft, initialName, problem),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("btn_confirm_workspace_rename")
            ) { Text(stringResource(R.string.ws_rename_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp).testTag("btn_cancel_workspace_rename")) {
                Text(stringResource(R.string.art_cancel))
            }
        }
    )
}

/**
 * PHASE 5 (Contract V1.2 §4.4.A — P5-F4): one row of the top-bar Workspace
 * switcher. The ACTIVE workspace is identified by text + a check glyph (never
 * colour alone) and reports its selection to accessibility services. There is
 * deliberately NO execution indicator per workspace (OD-P5-03).
 */
@Composable
fun WorkspaceSwitcherOptionLabel(
    name: String,
    selected: Boolean,
    selectedLabel: String,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.semantics {
            this.selected = selected
            contentDescription = if (selected) "$name, $selectedLabel" else name
        }
    ) {
        Text(
            text = name,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
        )
        if (selected) {
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                Icons.Default.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = selectedLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary
            )
        }
    }
}
