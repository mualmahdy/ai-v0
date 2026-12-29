package com.example.presentation.ui.screens.projects

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MoveDown
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.example.domain.core.project.Project
import com.example.presentation.ui.components.ConfirmDialog
import com.example.presentation.ui.components.EmptyState
import com.example.presentation.ui.components.InfoRow
import com.example.presentation.ui.components.SectionHeader
import com.example.presentation.ui.components.StatusBadge
import com.example.presentation.ui.format.displayDate
import com.example.presentation.ui.format.displayDateTime
import com.example.presentation.ui.format.uiStringDecoded
import com.example.presentation.viewmodel.ProjectsViewModel
import com.example.ui.theme.LocalExtendedColors

/**
 * ============================================================================
 * ProjectsScreen — the REAL projects surface (UI Design Closure, phase B —
 * defect D-01)
 * ============================================================================
 *
 * The PROJECTS bottom-bar destination previously opened the Tasks board
 * while the ENTIRE project lifecycle sat unexposed in the backend. This
 * screen surfaces it honestly:
 *
 *  - CURRENT PROJECT: the activeProjectId binding resolved to the real
 *    project row (metadata + evidence-derived session count);
 *  - PROJECT LIST: the workspace's ACTIVE projects (the only legal picker
 *    list per §27) with open/switch, rename, archive and trash — every
 *    action routed through the feature VM to the AUTHORITATIVE services
 *    (scope saved durably on switch);
 *  - FULL STATE HONESTY: loading, loaded, empty (with a create action),
 *    in-flight switch spinner, and the feature's own error/success
 *    channels (dismissed here, never silent).
 *
 * All copy is resource-backed Arabic (the D-12 rule for new screens).
 */
@Composable
fun ProjectsScreen(
    viewModel: ProjectsViewModel,
    modifier: Modifier = Modifier,
    /**
     * PHASE 5 (P5-F3): opens the project-scoped Artifact Browser for ONE
     * project (the route carries the scope; the service re-verifies it).
     */
    onOpenArtifacts: (Project) -> Unit = {}
) {
    val state by viewModel.state.collectAsState()
    // PHASE 5 (§8): a project switch held because unsaved work would be lost.
    val pendingProjectSwitch by viewModel.pendingProjectSwitch.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var createOpen by rememberSaveable { mutableStateOf(false) }
    var renameTarget by rememberSaveable { mutableStateOf<Long?>(null) }
    var archiveTarget by rememberSaveable { mutableStateOf<Long?>(null) }
    var trashTarget by rememberSaveable { mutableStateOf<Long?>(null) }
    var moveTarget by rememberSaveable { mutableStateOf<Long?>(null) }
    var snapshotTarget by rememberSaveable { mutableStateOf<Long?>(null) }
    var exportTarget by rememberSaveable { mutableStateOf<Long?>(null) }

    // CLOSURE §4.4 — SAF bridges for the real export/import workflows.
    // The resolver seam is set per-composition (the activity context).
    val context = androidx.compose.ui.platform.LocalContext.current
    AppContextHolder.resolver = context.contentResolver
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val projectId = exportTarget
        val resolver = AppContextHolder.resolver
        if (uri != null && projectId != null && resolver != null) {
            val outputStream = runCatching { resolver.openOutputStream(uri) }.getOrNull()
            if (outputStream != null) {
                viewModel.exportProjectTo(projectId, outputStream) { exportTarget = null }
                return@rememberLauncherForActivityResult
            }
        }
        exportTarget = null
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val resolver = AppContextHolder.resolver
        if (uri != null && resolver != null) {
            val inputStream = runCatching { resolver.openInputStream(uri) }.getOrNull()
            if (inputStream != null) {
                viewModel.importProjectFrom(inputStream)
            }
        }
    }

    // Load the move-target workspaces + snapshots when the screen opens
    // (CLOSURE §4.4 surfaces).
    LaunchedEffect(state.currentProject?.id) {
        viewModel.loadAvailableWorkspaces()
        viewModel.loadSnapshots()
    }

    // PHASE 3 (R-L2 batch 2 — the transfer channel display boundary): the
    // transfer/import/clone/move/snapshot messages arrive as DURABLE
    // ENVELOPES (ServiceMessageCodec of stable transfer_* keys, composed
    // with their machine [CODE] prefixes) through ProjectsViewModel's
    // pass-through — they resolve HERE, at the snackbar, against the
    // effective display locale. Plain legacy values render verbatim (the
    // codec's collision guard decides, never the seam).
    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let {
            snackbarHostState.showSnackbar(uiStringDecoded(context, it))
            viewModel.dismissError()
        }
    }
    LaunchedEffect(state.successMessage) {
        state.successMessage?.let {
            snackbarHostState.showSnackbar(uiStringDecoded(context, it))
            viewModel.dismissSuccess()
        }
    }

    // P5-F1: the lifecycle sections' labels resolve HERE (a LazyListScope
    // body is not a composable context — only its item {} contents are).
    val archivedEmptyText = stringResource(com.example.R.string.projects_section_archived_empty)
    val archivedStateLabel = stringResource(com.example.R.string.projects_state_archived)
    val trashedEmptyText = stringResource(com.example.R.string.projects_section_trashed_empty)
    val trashedStateLabel = stringResource(com.example.R.string.projects_state_trashed)

    Scaffold(
        modifier = modifier.testTag("projects_screen"),
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                SectionHeader(
                    icon = Icons.Default.FolderOpen,
                    title = stringResource(com.example.R.string.projects_title),
                    subtitle = stringResource(com.example.R.string.projects_subtitle),
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }

            // ---- Current project (the honest binding mirror) ----
            item {
                CurrentProjectCard(
                    currentProject = state.currentProject,
                    sessionCount = state.currentProjectSessionCount,
                    isLoading = state.isLoading
                )
            }

            // ---- Scoped note + create action ----
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = stringResource(com.example.R.string.projects_scoped_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("*/*")) },
                            enabled = !state.isTransferring,
                            modifier = Modifier.testTag("btn_import_project")
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(com.example.R.string.projects_import))
                        }
                        Button(
                            onClick = { createOpen = true },
                            modifier = Modifier.testTag("btn_create_project")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(com.example.R.string.projects_create))
                        }
                    }
                }
            }

            // ---- CLOSURE §4.4: transfer progress (honest in-flight state) ----
            if (state.isTransferring) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .testTag("transfer_progress_card"),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.4f)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                // PHASE 3 (closure wave): the label arrives as a durable
                                // envelope (proj_vm_progress_*); it resolves HERE against
                                // the effective display locale. Plain values (legacy)
                                // render verbatim.
                                text = state.transferProgressLabel?.let { uiStringDecoded(it) }
                                    ?: stringResource(com.example.R.string.projects_transfer_progress),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }

            // ---- CLOSURE §4.4: the current project's snapshots (restore) ----
            if (state.projectSnapshots.isNotEmpty()) {
                item {
                    SectionHeader(
                        icon = Icons.Default.PhotoCamera,
                        title = stringResource(
                            com.example.R.string.proj_snapshots_title,
                            state.projectSnapshots.size
                        ),
                        subtitle = stringResource(com.example.R.string.proj_snapshots_subtitle),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
                items(
                    state.projectSnapshots,
                    key = { "snapshot_${it.id}" }
                ) { snapshot ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .testTag("snapshot_card"),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(snapshot.label, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    // TL-05 (Phase 3): the snapshot stamp goes through the ONE
                                    // central display-formatting layer (displayDateTime —
                                    // display-locale digits + the device 12/24 convention)
                                    // instead of a hand-rolled SimpleDateFormat with
                                    // Locale.getDefault(). Display formatting ONLY: the
                                    // snapshot row renders from the persisted epoch.
                                    text = snapshot.reason + " • " +
                                            displayDateTime(snapshot.createdAtEpochMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(
                                onClick = { viewModel.restoreSnapshot(snapshot.id) },
                                enabled = !state.isTransferring,
                                modifier = Modifier.testTag("btn_restore_snapshot")
                            ) { Text(stringResource(com.example.R.string.projects_restore_to_active)) }
                        }
                    }
                }
            }

            // ---- The ACTIVE-projects list (§27 picker list) ----
            if (state.projects.isEmpty() && !state.isLoading) {
                item {
                    EmptyState(
                        icon = Icons.Default.FolderOpen,
                        title = stringResource(com.example.R.string.projects_list_empty_title),
                        hint = stringResource(com.example.R.string.projects_list_empty_hint),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            } else {
                item {
                    Text(
                        text = stringResource(com.example.R.string.projects_list_header),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
                items(state.projects, key = { it.id }) { project ->
                    ProjectCard(
                        project = project,
                        isCurrent = project.id == state.currentProject?.id,
                        isSwitching = state.isSwitchingProjectId == project.id,
                        isTransferring = state.isTransferring,
                        onOpen = { viewModel.openProject(project.id) },
                        onRename = { renameTarget = project.id },
                        onArchive = { archiveTarget = project.id },
                        onTrash = { trashTarget = project.id },
                        onExport = {
                            exportTarget = project.id
                            exportLauncher.launch("${project.name}.aiv0project")
                        },
                        onMove = { moveTarget = project.id },
                        onClone = { viewModel.cloneProject(project.id) },
                        onSnapshot = { snapshotTarget = project.id },
                        onArtifacts = { onOpenArtifacts(project) }
                    )
                }
            }

            // ---- PHASE 5 (P5-F1, Contract V1.2 §4.1): the lifecycle sections ----
            // ARCHIVED and TRASHED are user-openable SNAPSHOTS
            // (listProjectsInState — loaded on open, reloaded after a restore
            // or an explicit retry; never a live Flow). Only these two states
            // offer a restore action; DELETED/PURGED rows are never listed.
            item {
                Text(
                    text = stringResource(com.example.R.string.projects_lifecycle_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
            item {
                LifecycleSectionHeader(
                    title = stringResource(com.example.R.string.projects_section_archived),
                    count = state.archivedProjects.size,
                    expanded = state.isArchivedSectionExpanded,
                    onToggle = { viewModel.toggleArchivedSection() },
                    testTag = "projects_section_archived"
                )
            }
            if (state.isArchivedSectionExpanded) {
                lifecycleSectionItems(
                    sectionKey = "archived",
                    isLoading = state.isArchivedLoading,
                    errorEnvelope = state.archivedError,
                    projects = state.archivedProjects,
                    emptyText = archivedEmptyText,
                    stateLabel = archivedStateLabel,
                    dateLabel = { project ->
                        project.archivedAtEpochMs?.let {
                            stringResource(com.example.R.string.projects_archived_on, displayDateTime(it))
                        }
                    },
                    restoringProjectId = state.isRestoringProjectId,
                    onRetry = { viewModel.reloadArchived() },
                    onRestore = { viewModel.restoreProject(it.id) },
                    context = context
                )
            }
            item {
                LifecycleSectionHeader(
                    title = stringResource(com.example.R.string.projects_section_trashed),
                    count = state.trashedProjects.size,
                    expanded = state.isTrashedSectionExpanded,
                    onToggle = { viewModel.toggleTrashedSection() },
                    testTag = "projects_section_trashed"
                )
            }
            if (state.isTrashedSectionExpanded) {
                lifecycleSectionItems(
                    sectionKey = "trashed",
                    isLoading = state.isTrashedLoading,
                    errorEnvelope = state.trashedError,
                    projects = state.trashedProjects,
                    emptyText = trashedEmptyText,
                    stateLabel = trashedStateLabel,
                    dateLabel = { project ->
                        project.trashedAtEpochMs?.let {
                            stringResource(com.example.R.string.projects_trashed_on, displayDateTime(it))
                        }
                    },
                    restoringProjectId = state.isRestoringProjectId,
                    onRetry = { viewModel.reloadTrashed() },
                    onRestore = { viewModel.restoreProject(it.id) },
                    context = context
                )
            }
        }
    }

    pendingProjectSwitch?.let { pending ->
        val pendingName = pending.targetName
            ?: (state.projects + state.archivedProjects + state.trashedProjects)
                .firstOrNull { it.id == pending.projectId }?.name
            ?: ""
        com.example.presentation.ui.components.ProjectSwitchConfirmDialog(
            pending = pending,
            projectName = pendingName,
            onConfirm = { viewModel.confirmPendingProjectSwitch() },
            onCancel = { viewModel.cancelPendingProjectSwitch() }
        )
    }
    if (createOpen) {
        CreateProjectDialog(
            onConfirm = { name, description ->
                viewModel.createProject(name, description)
                createOpen = false
            },
            onDismiss = { createOpen = false }
        )
    }

    renameTarget?.let { id ->
        val project = state.projects.firstOrNull { it.id == id }
        if (project != null) {
            RenameProjectDialog(
                initialName = project.name,
                initialDescription = project.description.orEmpty(),
                onConfirm = { name, description ->
                    viewModel.renameProject(id, name, description)
                    renameTarget = null
                },
                onDismiss = { renameTarget = null }
            )
        }
    }

    archiveTarget?.let { id ->
        val project = state.projects.firstOrNull { it.id == id }
        if (project != null) {
            ConfirmDialog(
                title = stringResource(com.example.R.string.projects_archive_title),
                message = stringResource(com.example.R.string.projects_archive_body, project.name),
                confirmLabel = stringResource(com.example.R.string.projects_archive_confirm),
                onConfirm = {
                    viewModel.archiveProject(id)
                    archiveTarget = null
                },
                onDismiss = { archiveTarget = null }
            )
        }
    }

    trashTarget?.let { id ->
        val project = state.projects.firstOrNull { it.id == id }
        if (project != null) {
            ConfirmDialog(
                title = stringResource(com.example.R.string.projects_trash_title),
                message = stringResource(com.example.R.string.projects_trash_body, project.name),
                confirmLabel = stringResource(com.example.R.string.projects_trash_confirm),
                onConfirm = {
                    viewModel.trashProject(id)
                    trashTarget = null
                },
                onDismiss = { trashTarget = null }
            )
        }
    }

    // CLOSURE §4.4 — MOVE: pick the target workspace (identity-preserving
    // verified rebind with count witnesses).
    moveTarget?.let { id ->
        AlertDialog(
            onDismissRequest = { moveTarget = null },
            title = { Text(stringResource(com.example.R.string.projects_move)) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        stringResource(com.example.R.string.proj_move_body),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (state.availableWorkspaces.isEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            stringResource(com.example.R.string.proj_move_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    state.availableWorkspaces.forEach { ws ->
                        TextButton(
                            onClick = {
                                viewModel.moveProjectToWorkspace(id, ws.id)
                                moveTarget = null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn_move_to_${ws.id}")
                        ) { Text(ws.name) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { moveTarget = null }) {
                    Text(stringResource(com.example.R.string.action_cancel))
                }
            }
        )
    }

    // CLOSURE §4.4 — SNAPSHOT: label prompt.
    snapshotTarget?.let { id ->
        var label by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { snapshotTarget = null },
            title = { Text(stringResource(com.example.R.string.projects_snapshot)) },
            text = {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(stringResource(com.example.R.string.proj_snapshot_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.snapshotProject(id, label)
                        snapshotTarget = null
                    },
                    modifier = Modifier.testTag("btn_confirm_snapshot")
                ) { Text(stringResource(com.example.R.string.action_create)) }
            },
            dismissButton = {
                TextButton(onClick = { snapshotTarget = null }) {
                    Text(stringResource(com.example.R.string.action_cancel))
                }
            }
        )
    }
}

/** CLOSURE §4.4: the SAF resolver holder (set by the composition — the
 *  activity-context seam the launchers write streams through). */
object AppContextHolder {
    @Volatile
    var resolver: android.content.ContentResolver? = null
}

// ---------------------------------------------------------------------------
// Sub-composables
// ---------------------------------------------------------------------------

@Composable
private fun CurrentProjectCard(
    currentProject: Project?,
    sessionCount: Int?,
    isLoading: Boolean
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("projects_current_card"),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        )
    ) {
        if (isLoading) {
            Row(
                modifier = Modifier.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(com.example.R.string.projects_opening),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        } else if (currentProject == null) {
            Text(
                text = stringResource(com.example.R.string.projects_none_current),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(18.dp)
            )
        } else {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(com.example.R.string.projects_current_header),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    StatusBadge(
                        text = stringResource(com.example.R.string.projects_active_badge),
                        tint = MaterialTheme.colorScheme.tertiary
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = currentProject.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                currentProject.description?.let {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                InfoRow(
                    label = stringResource(
                        com.example.R.string.projects_created_at,
                        displayDate(currentProject.createdAtEpochMs)
                    ),
                    value = sessionCount?.let { count ->
                        stringResource(com.example.R.string.projects_sessions_count, count)
                    } ?: stringResource(
                        com.example.R.string.projects_updated_at,
                        displayDate(currentProject.updatedAtEpochMs)
                    )
                )
            }
        }
    }
}

@Composable
private fun ProjectCard(
    project: Project,
    isCurrent: Boolean,
    isSwitching: Boolean,
    isTransferring: Boolean = false,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onArchive: () -> Unit,
    onTrash: () -> Unit,
    onExport: () -> Unit = {},
    onMove: () -> Unit = {},
    onClone: () -> Unit = {},
    onSnapshot: () -> Unit = {},
    onArtifacts: () -> Unit = {}
) {
    var menuOpen by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("project_card_${project.id}"),
        colors = CardDefaults.cardColors(
            containerColor = if (isCurrent) {
                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            }
        )
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = project.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isCurrent) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = stringResource(com.example.R.string.projects_active_badge),
                            tint = LocalExtendedColors.current.success,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                project.description?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = stringResource(
                        com.example.R.string.projects_created_at,
                        displayDate(project.createdAtEpochMs)
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (isSwitching) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                OutlinedButton(
                    onClick = onOpen,
                    enabled = !isCurrent,
                    modifier = Modifier.testTag("btn_open_project_${project.id}")
                ) {
                    Text(
                        text = if (isCurrent) {
                            stringResource(com.example.R.string.projects_active_badge)
                        } else {
                            stringResource(com.example.R.string.projects_open)
                        }
                    )
                }
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = stringResource(com.example.R.string.projects_open),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                ProjectActionsMenu(
                    menuOpen = menuOpen,
                    setMenuOpen = { menuOpen = it },
                    isTransferring = isTransferring,
                    onRename = onRename,
                    onArchive = onArchive,
                    onTrash = onTrash,
                    onExport = onExport,
                    onMove = onMove,
                    onClone = onClone,
                    onSnapshot = onSnapshot,
                    onArtifacts = onArtifacts
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// PHASE 5 (P5-F1, Contract V1.2 §4.1) — the lifecycle section composables
// ---------------------------------------------------------------------------

/**
 * One user-openable lifecycle section header (ARCHIVED / TRASHED). The
 * header row is a 48dp-minimum touch target and exposes its expanded state
 * to accessibility services.
 */
@Composable
private fun LifecycleSectionHeader(
    title: String,
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    testTag: String
) {
    val toggleDescription = stringResource(com.example.R.string.projects_section_toggle_cd, title)
    val expandedState = stringResource(com.example.R.string.projects_section_state_expanded)
    val collapsedState = stringResource(com.example.R.string.projects_section_state_collapsed)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = toggleDescription, onClick = onToggle)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag(testTag)
            .semantics { stateDescription = if (expanded) expandedState else collapsedState },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        if (count > 0) {
            Text(
                text = "(${stringResource(com.example.R.string.projects_section_count, count)})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Icon(
            imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = toggleDescription,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * The body of an open lifecycle section: Loading / Error + Retry / Empty /
 * Success — each a REAL state of the snapshot read (§9.7), never a
 * fabricated value.
 */
private fun LazyListScope.lifecycleSectionItems(
    sectionKey: String,
    isLoading: Boolean,
    errorEnvelope: String?,
    projects: List<Project>,
    emptyText: String,
    stateLabel: String,
    dateLabel: @Composable (Project) -> String?,
    restoringProjectId: Long?,
    onRetry: () -> Unit,
    onRestore: (Project) -> Unit,
    context: android.content.Context
) {
    if (isLoading) {
        item(key = "${sectionKey}_loading") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("${sectionKey}_section_loading"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(com.example.R.string.projects_section_loading),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        return
    }
    if (errorEnvelope != null) {
        item(key = "${sectionKey}_error") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("${sectionKey}_section_error")
            ) {
                Text(
                    text = uiStringDecoded(context, errorEnvelope),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedButton(
                    onClick = onRetry,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("${sectionKey}_section_retry")
                ) { Text(stringResource(com.example.R.string.projects_section_retry)) }
            }
        }
        return
    }
    if (projects.isEmpty()) {
        item(key = "${sectionKey}_empty") {
            Text(
                text = emptyText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("${sectionKey}_section_empty")
            )
        }
        return
    }
    items(projects, key = { "${sectionKey}_${it.id}" }) { project ->
        LifecycleProjectRow(
            project = project,
            sectionKey = sectionKey,
            stateLabel = stateLabel,
            dateLabel = dateLabel(project),
            isRestoring = restoringProjectId == project.id,
            onRestore = { onRestore(project) }
        )
    }
}

/**
 * One ARCHIVED/TRASHED row: name, the state as TEXT, the real archive/trash
 * stamp when one exists (never fabricated), and the section's ONLY action —
 * Restore (the §27 path back to ACTIVE; it never activates the project).
 */
@Composable
private fun LifecycleProjectRow(
    project: Project,
    sectionKey: String,
    stateLabel: String,
    dateLabel: String?,
    isRestoring: Boolean,
    onRestore: () -> Unit
) {
    val restoreDescription = stringResource(com.example.R.string.projects_restore_cd, project.name)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("${sectionKey}_project_${project.id}")
            .semantics { stateDescription = stateLabel },
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        )
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = project.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    StatusBadge(
                        text = stateLabel,
                        tint = MaterialTheme.colorScheme.tertiary
                    )
                }
                project.description?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                dateLabel?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            // The restore control's accessible name carries the project
            // (a second "Restore" button on screen must be distinguishable).
            // Always enabled: the service's mutex serializes lifecycle
            // mutations, so no row is ever disabled without a reason (§9.7);
            // the in-flight row shows the honest progress marker instead.
            OutlinedButton(
                onClick = onRestore,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("btn_restore_project_${project.id}")
                    .semantics { contentDescription = restoreDescription }
            ) {
                if (isRestoring) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(text = stringResource(com.example.R.string.projects_restore_to_active))
            }
        }
    }
}

@Composable
private fun ProjectActionsMenu(
    menuOpen: Boolean,
    setMenuOpen: (Boolean) -> Unit,
    isTransferring: Boolean = false,
    onRename: () -> Unit,
    onArchive: () -> Unit,
    onTrash: () -> Unit,
    onExport: () -> Unit = {},
    onMove: () -> Unit = {},
    onClone: () -> Unit = {},
    onSnapshot: () -> Unit = {},
    onArtifacts: () -> Unit = {}
) {
    DropdownMenu(expanded = menuOpen, onDismissRequest = { setMenuOpen(false) }) {
        // PHASE 5 (P5-F3): the project's artifacts — the browser is bound to
        // THIS project (the route carries the scope).
        DropdownMenuItem(
            text = { Text(stringResource(com.example.R.string.projects_artifacts)) },
            leadingIcon = { Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp)) },
            onClick = { setMenuOpen(false); onArtifacts() },
            modifier = Modifier.testTag("btn_open_artifacts")
        )
        DropdownMenuItem(
            text = { Text(stringResource(com.example.R.string.projects_export)) },
            leadingIcon = { Icon(Icons.Default.IosShare, contentDescription = null, modifier = Modifier.size(18.dp)) },
            enabled = !isTransferring,
            onClick = { setMenuOpen(false); onExport() }
        )
        DropdownMenuItem(
            text = { Text(stringResource(com.example.R.string.projects_move)) },
            leadingIcon = { Icon(Icons.Default.MoveDown, contentDescription = null, modifier = Modifier.size(18.dp)) },
            enabled = !isTransferring,
            onClick = { setMenuOpen(false); onMove() }
        )
        DropdownMenuItem(
            text = { Text(stringResource(com.example.R.string.projects_clone)) },
            leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
            enabled = !isTransferring,
            onClick = { setMenuOpen(false); onClone() }
        )
        DropdownMenuItem(
            text = { Text(stringResource(com.example.R.string.projects_snapshot)) },
            leadingIcon = { Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp)) },
            enabled = !isTransferring,
            onClick = { setMenuOpen(false); onSnapshot() }
        )
        DropdownMenuItem(
            text = { Text(stringResource(com.example.R.string.projects_rename)) },
            onClick = { setMenuOpen(false); onRename() }
        )
        DropdownMenuItem(
            text = { Text(stringResource(com.example.R.string.projects_archive)) },
            onClick = { setMenuOpen(false); onArchive() }
        )
        DropdownMenuItem(
            text = { Text(stringResource(com.example.R.string.projects_trash)) },
            onClick = { setMenuOpen(false); onTrash() }
        )
    }
}

@Composable
private fun CreateProjectDialog(
    onConfirm: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(com.example.R.string.projects_create_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(com.example.R.string.projects_create_name_label)) },
                    supportingText = { Text(stringResource(com.example.R.string.projects_create_name_support)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("input_project_name")
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(com.example.R.string.projects_create_desc_label)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResource(com.example.R.string.projects_create_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim(), description.trim()) },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("btn_confirm_create_project")
            ) {
                Text(stringResource(com.example.R.string.projects_create_confirm), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(com.example.R.string.projects_cancel))
            }
        }
    )
}

@Composable
private fun RenameProjectDialog(
    initialName: String,
    initialDescription: String,
    onConfirm: (String, String?) -> Unit,
    onDismiss: () -> Unit
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var description by rememberSaveable { mutableStateOf(initialDescription) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(com.example.R.string.projects_rename_title), fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(com.example.R.string.projects_create_name_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("input_project_rename")
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim(), description.trim().ifEmpty { null }) },
                enabled = name.isNotBlank()
            ) {
                Text(stringResource(com.example.R.string.projects_rename_confirm), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(com.example.R.string.projects_cancel))
            }
        }
    )
}
