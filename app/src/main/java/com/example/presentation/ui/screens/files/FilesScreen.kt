package com.example.presentation.ui.screens.files

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.UploadFile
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.example.presentation.ui.format.uiString
import com.example.R
import com.example.presentation.ui.format.uiString
import com.example.domain.core.storage.WorkspaceFileEntry
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.components.BusyIndicator
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.components.ConfirmDialog
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.components.EmptyState
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.components.SectionHeader
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.components.StatusBadge
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.format.displayDateTime
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.format.displayFileSize
import com.example.presentation.ui.format.uiString
import com.example.presentation.viewmodel.FilesViewModel

/**
 * ============================================================================
 * FilesScreen — the real sandbox workspace file explorer
 * ============================================================================
 *
 * ADR-6 slice 1 (Design Closure 2026 UI-redesign track) — REDESIGNED on top
 * of the extracted FilesViewModel (the state left MainViewModel/UiState):
 *
 *  - directories are grouped FIRST (navigation before leaf content);
 *  - a sort control (name / size / last-modified) with a persistent choice;
 *  - the header carries live counts (folders / files / total size);
 *  - the feature's own diagnostic banner + error snackbar render locally
 *    (previously they round-tripped through the global MainViewModel state);
 *  - search, governed CREATE, DELETE with confirm, and the monospace editor
 *    with save are unchanged in behavior (and keep their testTags).
 */
@Composable
fun FilesScreen(
    filesViewModel: FilesViewModel,
    modifier: Modifier = Modifier
) {
    val state by filesViewModel.state.collectAsState()
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var createFileOpen by rememberSaveable { mutableStateOf(false) }
    var deleteFileTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var sortOrder by rememberSaveable { mutableStateOf(FileSort.NAME) }
    val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }

    // FIW Stage 2 — the single-file export/share surface state.
    val filesContext = androidx.compose.ui.platform.LocalContext.current
    var pendingFileExport by remember { mutableStateOf<PendingFileExport?>(null) }
    var renameTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val fileExportMime = pendingFileExport?.mime ?: "application/octet-stream"
    val fileExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(fileExportMime)
    ) { uri ->
        val pending = pendingFileExport
        if (uri != null && pending != null) {
            val written = com.example.presentation.ui.components.SandboxFileExchange
                .writeToSafTarget(filesContext, uri, pending.bytes)
            if (!written) {
                android.util.Log.e("FilesScreen", "SAF write failed for ${pending.fileName}")
            }
        }
        pendingFileExport = null
    }
    LaunchedEffect(pendingFileExport) {
        pendingFileExport?.let { fileExportLauncher.launch(it.fileName) }
    }

    // FIW Stage 2 — share a sandbox file as a REAL stream (FileProvider,
    // containment-checked inside the helper).
    // (D-16) the share-sheet title resolves ONCE at composition time; the
    // local helper below is not composable, so it reads the resolved value.
    val shareChooserTitle = stringResource(R.string.files_share_chooser_title)
    fun shareCurrentFile(relativePath: String, mimeType: String) {
        val projectId = filesViewModel.currentProjectId()
        if (projectId == null) {
            android.util.Log.e("FilesScreen", "share: no active project")
            return
        }
        val intent = com.example.presentation.ui.components.SandboxFileExchange.buildShareIntent(
            context = filesContext,
            projectId = projectId,
            relativePath = relativePath,
            mimeType = mimeType,
            title = relativePath.substringAfterLast('/')
        )
        if (intent == null) {
            android.util.Log.e("FilesScreen", "share: file unresolved: $relativePath")
            return
        }
        filesContext.startActivity(android.content.Intent.createChooser(intent, shareChooserTitle))
    }

    // STAGE 7 — UPLOAD FROM PHONE STORAGE: the SAF picker (the platform
    // boundary). Resolved uris go through the governed transfer pipeline
    // (staging + atomic promotion + size limits + audit) into `uploads/`.
    // The launch itself is guarded the same way the chat pickers are — a
    // device without a DocumentsUI activity gets the honest message
    // instead of a crash (and never a dead-looking button).
    val deviceFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (!uris.isNullOrEmpty()) {
            filesViewModel.importFromDevice(uris.map { it.toString() })
        }
    }
    // STAGE 7 (user round 4 — the workspace-files FOLDER import): the SAF
    // tree picker — a picked directory rides the same governed serialize →
    // staging → atomic-promotion pipeline and lands as a REAL browsable
    // folder tree under uploads/ (NOT a zip blob, NOT a chat draft).
    val deviceFolderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) filesViewModel.importFolderFromDevice(uri.toString())
    }
    // STAGE 7 (user round 3 — the DocumentsUI-less device): the IN-APP
    // storage browser fallback. A device with no DocumentsUI activity gets
    // the REAL browser instead of the dead-end error; the selection rides
    // the SAME governed import (file:// uris through importFromDevice).
    var phoneBrowserOpen by rememberSaveable { mutableStateOf(false) }
    // USER ROUND 4: the browser now serves BOTH import kinds from this
    // screen — files (multi-select) and a whole folder (pick-current-
    // directory) — the mode the user chose in the import menu.
    var phoneBrowserMode by rememberSaveable {
        mutableStateOf(com.example.presentation.ui.components.PhoneStorageBrowserMode.FILES)
    }

    fun launchDeviceFilePickerSafely() {
        runCatching { deviceFilePicker.launch(arrayOf("*/*")) }
            .onFailure {
                android.util.Log.e("FilesScreen", "device file picker launch failed", it)
                phoneBrowserMode =
                    com.example.presentation.ui.components.PhoneStorageBrowserMode.FILES
                phoneBrowserOpen = true
            }
    }

    fun launchDeviceFolderPickerSafely() {
        runCatching { deviceFolderPicker.launch(null) }
            .onFailure {
                android.util.Log.e("FilesScreen", "device folder picker launch failed", it)
                phoneBrowserMode =
                    com.example.presentation.ui.components.PhoneStorageBrowserMode.FOLDER
                phoneBrowserOpen = true
            }
    }

    // The listing refreshes on every visit to this route and on every
    // active-project switch (FilesViewModel observes the workspace).
    LaunchedEffect(Unit) { filesViewModel.refreshFiles() }

    val filesErrorContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let { error ->
            // PHASE 3 (closure wave): the message is the bilingual UiText
            // value — resolved HERE, at the display boundary.
            snackbarHostState.showSnackbar(uiString(filesErrorContext, error))
            filesViewModel.dismissError()
        }
    }

    // ---- Editor mode ----
    if (state.selectedFilePath != null && state.selectedFileContent != null) {
        FileEditor(
            path = state.selectedFilePath ?: "",
            initialContent = state.selectedFileContent ?: "",
            isLoading = state.isFileLoading,
            onBack = filesViewModel::closeFileEditor,
            onSave = { filesViewModel.saveFile(state.selectedFilePath ?: "", it) },
            onDelete = { deleteFileTarget = state.selectedFilePath }
        )
        deleteFileTarget?.let { target ->
            ConfirmDialog(
                title = stringResource(R.string.files_delete_file_title),
                message = stringResource(R.string.files_delete_file_message, target),
                confirmLabel = stringResource(R.string.files_delete_confirm),
                onConfirm = {
                    filesViewModel.deleteWorkspaceFile(target)
                    deleteFileTarget = null
                },
                onDismiss = { deleteFileTarget = null }
            )
        }
        return
    }

    // ------------------------------------------------------------------
    // FIW Stage 2 — the TYPE-AWARE viewers. An image opens its REAL bytes
    // (never a text decode); a PDF/binary opens the HONEST unpreviewable
    // state. Both carry the real export/share actions — an unsupported
    // preview is never a dead end.
    // ------------------------------------------------------------------
    if (state.selectedFilePath != null && state.selectedFileKind != null) {
        val openPath = state.selectedFilePath ?: ""
        val resolution = com.example.domain.core.storage.FileKindResolver.resolve(openPath)
        androidx.compose.material3.Scaffold(
            modifier = modifier.testTag("file_viewer_${resolution.kind.name.lowercase()}"),
            snackbarHost = { androidx.compose.material3.SnackbarHost(snackbarHostState) }
        ) { innerPadding ->
            Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                SectionHeader(
                    icon = if (resolution.kind == com.example.domain.core.storage.FileKindResolver.Kind.IMAGE)
                        Icons.Default.Image else Icons.Default.Description,
                    title = openPath.substringAfterLast('/'),
                    subtitle = "${resolution.mimeType} • ${displayFileSize(state.selectedImageBytes?.size?.toLong() ?: state.files.firstOrNull { it.relativePath == openPath }?.sizeBytes ?: 0L)}",
                    trailing = {
                        IconButton(
                            onClick = {
                                filesViewModel.exportFile(
                                    openPath,
                                    onReady = { name, mime, bytes ->
                                        pendingFileExport = PendingFileExport(name, mime, bytes)
                                    },
                                    onUnavailable = { reason ->
                                        filesViewModel.reportDevicePickerUnavailable()
                                        android.util.Log.e("FilesScreen", "export failed: $reason")
                                    }
                                )
                            },
                            modifier = Modifier.testTag("btn_export_opened_file")
                        ) {
                            Icon(Icons.Default.SaveAlt, contentDescription = stringResource(R.string.files_export_to_device_cd))
                        }
                        IconButton(
                            onClick = { shareCurrentFile(openPath, resolution.mimeType) },
                            modifier = Modifier.testTag("btn_share_opened_file")
                        ) {
                            Icon(Icons.Default.Share, contentDescription = stringResource(R.string.files_share_title))
                        }
                        IconButton(
                            onClick = filesViewModel::closeFileEditor,
                            modifier = Modifier.testTag("btn_close_viewer")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.files_close_cd))
                        }
                    }
                )
                when (resolution.kind) {
                    com.example.domain.core.storage.FileKindResolver.Kind.IMAGE -> {
                        val bytes = state.selectedImageBytes
                        if (bytes == null) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                                horizontalArrangement = Arrangement.Center
                            ) { androidx.compose.material3.CircularProgressIndicator() }
                        } else {
                            val bitmap = remember(bytes) {
                                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            }
                            if (bitmap == null) {
                                // Honest decode failure (corrupt/unsupported image):
                                Text(
                                    text = stringResource(R.string.files_image_decode_failed),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp).testTag("image_decode_failed")
                                )
                            } else {
                                Image(
                                    bitmap = bitmap.asImageBitmap(),
                                    contentDescription = openPath.substringAfterLast('/'),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(8.dp)
                                        .testTag("image_preview"),
                                    contentScale = ContentScale.Fit
                                )
                            }
                        }
                    }
                    else -> {
                        // PDF / BINARY / UNKNOWN — the honest state.
                        Column(modifier = Modifier.padding(16.dp).testTag("binary_unpreviewable")) {
                            Text(
                                text = when (resolution.kind) {
                                    com.example.domain.core.storage.FileKindResolver.Kind.PDF ->
                                        stringResource(R.string.files_pdf_unsupported)
                                    else ->
                                        stringResource(R.string.files_binary_unsupported)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.files_unsupported_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
        return
    }

    // ---- Explorer mode ----
    val filteredFiles = if (searchQuery.isBlank()) state.files
    else state.files.filter { it.relativePath.contains(searchQuery, ignoreCase = true) }

    val directories = filteredFiles.filter { it.isDirectory }.sortedWith(sortOrder.comparator())
    val plainFiles = filteredFiles.filter { !it.isDirectory }.sortedWith(sortOrder.comparator())
    val totalSize = plainFiles.sumOf { it.sizeBytes }

    androidx.compose.material3.Scaffold(
        modifier = modifier.testTag("files_workspace_screen"),
        snackbarHost = { androidx.compose.material3.SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            SectionHeader(
                icon = Icons.Default.Folder,
                title = stringResource(R.string.files_title),
                subtitle = stringResource(
                    R.string.files_subtitle,
                    directories.size,
                    plainFiles.size,
                    displayFileSize(totalSize)
                ),
                trailing = {
                    SortMenu(sortOrder = sortOrder, onSelect = { sortOrder = it })
                    IconButton(
                        onClick = filesViewModel::refreshFiles,
                        modifier = Modifier.testTag("refresh_files_button")
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.files_refresh_cd),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    // STAGE 7 (user round 4): the import menu — FILES or a
                    // WHOLE FOLDER from the phone (both guarded; both fall
                    // back to the in-app browser on a DocumentsUI-less
                    // device). The folder import lands as a REAL browsable
                    // tree under uploads/.
                    ImportMenu(
                        enabled = !state.isImportingFromDevice,
                        busy = state.isImportingFromDevice,
                        onPickFiles = ::launchDeviceFilePickerSafely,
                        onPickFolder = ::launchDeviceFolderPickerSafely
                    )
                    IconButton(
                        onClick = { createFileOpen = true },
                        modifier = Modifier.testTag("btn_create_file")
                    ) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = stringResource(R.string.files_new_file_cd),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            )

            // STAGE 7 (user round 4 — the real file manager): the breadcrumb
            // bar — where the explorer IS and how to get one level out. The
            // up action is disabled at the sandbox root (an honest no-op
            // there, never a dead-looking button that pretends to work).
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .testTag("files_breadcrumb_bar")
            ) {
                IconButton(
                    onClick = filesViewModel::navigateUp,
                    enabled = state.currentDirectory != null,
                    modifier = Modifier.testTag("btn_navigate_up")
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.files_exit_directory_cd),
                        tint = if (state.currentDirectory != null) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = state.currentDirectory
                        ?: stringResource(R.string.files_root_label),
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("breadcrumb_current_path")
                )
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.files_search_hint)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("input_file_search")
            )

            state.diagnosticBanner?.let { banner ->
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                        .clickable { filesViewModel.dismissBanner() }
                        .testTag("files_diagnostic_banner")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            Icons.Default.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            // PHASE 3 (closure wave): the banner is the bilingual
                            // UiText value — resolved at display.
                            text = uiString(banner),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (state.isFileLoading && state.files.isEmpty()) {
                BusyIndicator(stringResource(R.string.files_loading))
            }

            if (filteredFiles.isEmpty()) {
                EmptyState(
                    icon = Icons.Default.Folder,
                    title = if (searchQuery.isBlank()) stringResource(R.string.files_empty_title)
                    else stringResource(R.string.files_empty_search_title),
                    hint = if (searchQuery.isBlank())
                        stringResource(R.string.files_empty_hint)
                    else stringResource(R.string.files_empty_search_hint),
                    action = if (searchQuery.isBlank()) {
                        {
                            Button(onClick = { createFileOpen = true }) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.files_create_file))
                            }
                        }
                    } else null
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 16.dp, vertical = 4.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (directories.isNotEmpty()) {
                        item(key = "dirs_header") {
                            Text(
                                text = stringResource(R.string.files_directories),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                            )
                        }
                        items(directories, key = { it.relativePath }) { file ->
                            // STAGE 7 (user round 4 — the real file manager):
                            // a directory row ENTERS the directory (the
                            // storage port's own subDirectory seam), never
                            // a file read that would honestly fail.
                            FileRow(
                                entry = file,
                                onOpen = { filesViewModel.openDirectory(file.relativePath) },
                                onDelete = { deleteFileTarget = file.relativePath }
                            )
                        }
                    }
                    if (plainFiles.isNotEmpty()) {
                        item(key = "files_header") {
                            Text(
                                text = stringResource(R.string.files_plain_files),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 4.dp, top = 8.dp)
                            )
                        }
                        items(plainFiles, key = { it.relativePath }) { file ->
                            // FIW Stage 2: file rows carry the REAL manager
                            // actions — rename (byte-exact move), copy,
                            // export-to-device, share — plus the honest
                            // size/type/date metadata.
                            FileRow(
                                entry = file,
                                onOpen = { filesViewModel.openFile(file.relativePath) },
                                onDelete = { deleteFileTarget = file.relativePath },
                                onRename = { renameTarget = file.relativePath },
                                onCopy = { filesViewModel.copyFile(file.relativePath) },
                                onExport = {
                                    filesViewModel.exportFile(
                                        file.relativePath,
                                        onReady = { name, mime, bytes ->
                                            pendingFileExport = PendingFileExport(name, mime, bytes)
                                        },
                                        onUnavailable = { reason ->
                                            android.util.Log.e("FilesScreen", "export failed: $reason")
                                        }
                                    )
                                },
                                onShare = {
                                    shareCurrentFile(
                                        file.relativePath,
                                        com.example.domain.core.storage.FileKindResolver
                                            .resolve(file.relativePath).mimeType
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (createFileOpen) {
        CreateFileDialog(
            onConfirm = { path ->
                filesViewModel.createFile(path, "")
                createFileOpen = false
            },
            onDismiss = { createFileOpen = false }
        )
    }

    // FIW Stage 2 — the RENAME dialog (prefilled with the current name;
    // the confirm rides the byte-exact move on the storage layer).
    renameTarget?.let { target ->
        var draftName by rememberSaveable(target) {
            mutableStateOf(target.substringAfterLast('/'))
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(stringResource(R.string.files_rename_title)) },
            text = {
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { if (it.length <= 120) draftName = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.files_rename_label)) },
                    supportingText = { Text(stringResource(R.string.files_rename_support)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_file_field")
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        filesViewModel.renameFile(target, draftName)
                        renameTarget = null
                    },
                    enabled = draftName.isNotBlank(),
                    modifier = Modifier.testTag("rename_file_confirm")
                ) { Text(stringResource(R.string.files_rename_confirm)) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { renameTarget = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    // STAGE 7 (user round 3): the IN-APP phone-storage browser — the
    // working fallback when the SAF import picker cannot launch on this
    // device. Selection rides the SAME governed import path (uploads/).
    // USER ROUND 4: the sheet's MODE follows the import kind the user
    // chose (files / a whole folder) and the folder branch is REAL now
    // (it used to be a silent no-op that ate the pick).
    if (phoneBrowserOpen) {
        com.example.presentation.ui.components.PhoneStorageBrowserSheet(
            mode = phoneBrowserMode,
            fallbackNote = stringResource(R.string.files_picker_fallback_note),
            onConfirmFiles = { uris ->
                phoneBrowserOpen = false
                filesViewModel.importFromDevice(uris)
            },
            onConfirmFolder = { directoryUri ->
                phoneBrowserOpen = false
                filesViewModel.importFolderFromDevice(directoryUri)
            },
            onDismiss = { phoneBrowserOpen = false }
        )
    }

    deleteFileTarget?.let { target ->
        // STAGE 7 (user round 4): an honest per-kind confirmation — a
        // FOLDER deletion is recursive (the governed delete removes the
        // whole tree) and the message says exactly that. The editor's
        // delete target is always a FILE (directories never open the
        // editor), so directory detection is the CURRENT listing only.
        val isDirectory = state.files.any { it.relativePath == target && it.isDirectory }
        ConfirmDialog(
            title = if (isDirectory) stringResource(R.string.files_delete_folder_title)
            else stringResource(R.string.files_delete_file_title),
            message = if (isDirectory) {
                stringResource(R.string.files_delete_folder_message, target)
            } else {
                stringResource(R.string.files_delete_item_message, target)
            },
            confirmLabel = stringResource(R.string.files_delete_confirm),
            onConfirm = {
                filesViewModel.deleteWorkspaceFile(target)
                deleteFileTarget = null
            },
            onDismiss = { deleteFileTarget = null }
        )
    }
}

/** Explorer sort orders (persisted via rememberSaveable by the caller). */
enum class FileSort {
    NAME,
    SIZE,
    MODIFIED;

    fun comparator(): java.util.Comparator<WorkspaceFileEntry> = when (this) {
        NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.relativePath.substringAfterLast('/') }
        SIZE -> compareByDescending<WorkspaceFileEntry> { it.sizeBytes }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.relativePath }
        MODIFIED -> compareByDescending<WorkspaceFileEntry> { it.lastModifiedMs }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.relativePath }
    }
}

/** The sort option's display label — resolved from resources at display time (D-16). */
@Composable
private fun fileSortLabel(sort: FileSort): String = when (sort) {
    FileSort.NAME -> stringResource(R.string.files_sort_name)
    FileSort.SIZE -> stringResource(R.string.files_sort_size)
    FileSort.MODIFIED -> stringResource(R.string.files_sort_modified)
}

@Composable
private fun SortMenu(sortOrder: FileSort, onSelect: (FileSort) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    IconButton(
        onClick = { expanded = true },
        modifier = Modifier.testTag("btn_file_sort")
    ) {
        Icon(
            Icons.AutoMirrored.Filled.Sort,
            contentDescription = stringResource(R.string.files_sort_cd, fileSortLabel(sortOrder)),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        FileSort.entries.forEach { option ->
            DropdownMenuItem(
                text = {
                    Text(
                        fileSortLabel(option),
                        fontWeight = if (option == sortOrder) FontWeight.Bold else FontWeight.Normal
                    )
                },
                onClick = {
                    onSelect(option)
                    expanded = false
                }
            )
        }
    }
}

/**
 * STAGE 7 (user round 4): the import menu — the phone-storage import kind
 * chooser (FILES multi-select or a whole FOLDER as a real browsable tree).
 * Both branches are guarded at launch (DocumentsUI-less devices fall back
 * to the in-app browser in the matching mode) and both ride the SAME
 * governed transfer pipeline.
 */
@Composable
private fun ImportMenu(
    enabled: Boolean,
    busy: Boolean,
    onPickFiles: () -> Unit,
    onPickFolder: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    IconButton(
        onClick = { expanded = true },
        enabled = enabled,
        modifier = Modifier.testTag("btn_import_from_device")
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp
            )
        } else {
            Icon(
                Icons.Default.UploadFile,
                contentDescription = stringResource(R.string.files_import_cd),
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = { expanded = false },
        modifier = Modifier.testTag("import_menu_dropdown")
    ) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.files_import_files), style = MaterialTheme.typography.bodyMedium) },
            leadingIcon = {
                Icon(
                    Icons.Default.UploadFile,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            onClick = {
                expanded = false
                onPickFiles()
            }
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.files_import_folder), style = MaterialTheme.typography.bodyMedium) },
            leadingIcon = {
                Icon(
                    Icons.Default.Folder,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.secondary
                )
            },
            onClick = {
                expanded = false
                onPickFolder()
            }
        )
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FileRow(
    entry: WorkspaceFileEntry,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit = {},
    onCopy: () -> Unit = {},
    onExport: () -> Unit = {},
    onShare: () -> Unit = {}
) {
    val kind = remember(entry.relativePath) {
        com.example.domain.core.storage.FileKindResolver.resolve(entry.relativePath)
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .testTag("file_item_${entry.relativePath}"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        )
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = if (entry.isDirectory) MaterialTheme.colorScheme.secondary.copy(alpha = 0.15f)
                    else MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                ) {
                    Icon(
                        imageVector = if (entry.isDirectory) Icons.Default.Folder else Icons.Default.Description,
                        contentDescription = null,
                        tint = if (entry.isDirectory) MaterialTheme.colorScheme.secondary
                        else MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(7.dp)
                            .size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.relativePath.substringAfterLast('/'),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = entry.relativePath,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    if (!entry.isDirectory) {
                        // FIW Stage 2: the honest size + TYPE + date metadata —
                        // (TL-05) size and date both render through the ONE
                        // centralized display-formatting seam now (locale
                        // digits, localized unit words, locale date-time
                        // with the device 12/24 setting — D-16/OD-06).
                        val extLabel = if (kind.extension.isBlank()) {
                            stringResource(R.string.files_unknown_ext)
                        } else kind.extension
                        Text(
                            text = "$extLabel • ${displayFileSize(entry.sizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (entry.lastModifiedMs > 0L) {
                            Text(
                                text = displayDateTime(entry.lastModifiedMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .testTag("btn_delete_file_${entry.relativePath}")
                    ) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = if (entry.isDirectory) {
                                stringResource(R.string.files_delete_folder_title)
                            } else stringResource(R.string.files_delete_short_cd),
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
            // FIW Stage 2: the REAL manager actions — rename (byte-exact
            // move), copy, export-to-device, share. Files only (a folder
            // rename/move is a governance question of its own — recorded).
            if (!entry.isDirectory) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    androidx.compose.material3.TextButton(
                        onClick = onRename,
                        modifier = Modifier.testTag("btn_rename_file_${entry.relativePath}")
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(stringResource(R.string.files_rename_action), style = MaterialTheme.typography.labelSmall)
                    }
                    androidx.compose.material3.TextButton(
                        onClick = onCopy,
                        modifier = Modifier.testTag("btn_copy_file_${entry.relativePath}")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(stringResource(R.string.files_copy), style = MaterialTheme.typography.labelSmall)
                    }
                    androidx.compose.material3.TextButton(
                        onClick = onExport,
                        modifier = Modifier.testTag("btn_export_file_${entry.relativePath}")
                    ) {
                        Icon(Icons.Default.SaveAlt, contentDescription = null, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(stringResource(R.string.files_export), style = MaterialTheme.typography.labelSmall)
                    }
                    androidx.compose.material3.TextButton(
                        onClick = onShare,
                        modifier = Modifier.testTag("btn_share_file_${entry.relativePath}")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(stringResource(R.string.files_share_action), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun FileEditor(
    path: String,
    initialContent: String,
    isLoading: Boolean,
    onBack: () -> Unit,
    onSave: (String) -> Unit,
    onDelete: () -> Unit
) {
    var content by rememberSaveable(path) { mutableStateOf(initialContent) }
    var dirty by rememberSaveable { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("btn_close_editor")) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.files_back_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = path.substringAfterLast('/'),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = path,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (dirty) {
                    StatusBadge(stringResource(R.string.files_unsaved_badge), MaterialTheme.colorScheme.secondary)
                }
            }
            IconButton(onClick = onDelete, modifier = Modifier.testTag("btn_delete_open_file")) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = stringResource(R.string.files_delete_file_title),
                    tint = MaterialTheme.colorScheme.error
                )
            }
            IconButton(
                onClick = {
                    onSave(content)
                    dirty = false
                },
                modifier = Modifier.testTag("btn_save_file")
            ) {
                Icon(
                    Icons.Default.Save,
                    contentDescription = stringResource(R.string.files_save_cd),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (isLoading) {
            BusyIndicator(stringResource(R.string.files_loading_file))
        }

        OutlinedTextField(
            value = content,
            onValueChange = {
                content = it
                dirty = true
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .testTag("file_content_editor"),
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
        )
    }
}

@Composable
private fun CreateFileDialog(
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.files_create_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.files_create_label)) },
                    placeholder = { Text(stringResource(R.string.files_create_placeholder)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("input_new_file_path")
                )
                Text(
                    text = stringResource(R.string.files_create_policy),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim()) },
                enabled = name.isNotBlank()
            ) {
                Text(stringResource(R.string.action_create), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

// (TL-05) the legacy local formatSize retired into the ONE centralized
// display-formatting seam: displayFileSize(bytes) renders locale digits with
// localized unit words (file_size_unit_*) per D-16/OD-06 — display only.

/**
 * FIW Stage 2: one pending save-to-device request from the Files screen
 * (single-file export) — the CreateDocument launcher's payload.
 */
private data class PendingFileExport(
    val fileName: String,
    val mime: String,
    val bytes: ByteArray
)
