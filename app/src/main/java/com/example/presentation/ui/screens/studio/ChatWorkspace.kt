package com.example.presentation.ui.screens.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.core.resource.ResourceLifecycleState
import com.example.domain.core.resource.ResourceType
import com.example.domain.core.session.ConversationSession
import com.example.presentation.state.ChatAdaptiveLayout
import com.example.presentation.state.ChatCapabilityKey
import com.example.presentation.state.ChatCapabilityStatus
import com.example.presentation.state.Phase6SpacePolicy
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.navigation.NavWidthClass
import com.example.presentation.ui.navigation.WorkspaceRoutes
import com.example.presentation.viewmodel.ChatCapabilitiesViewModel
import com.example.presentation.viewmodel.StudioViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * ============================================================================
 * ChatWorkspace — the conversation-first Studio surface (Chat Workspace Task
 * 1, extended by CHAT CAPABILITIES Task 2 §18/§19)
 * ============================================================================
 *
 * ADAPTIVE CHAT (§19 — no single fixed layout):
 *   COMPACT  → chat-first (sessions behind the header's browser button,
 *              opened as a full-height bottom sheet).
 *   MEDIUM   → sessions pane | chat.
 *   EXPANDED → sessions pane | chat | context/execution pane.
 *
 * The same controls are NEVER duplicated across panes: the sessions list is
 * EITHER a pane (medium+) OR a sheet (compact); the context/execution pane
 * exists only at expanded width. Chat stays a CHAT — the panes surface the
 * conversation's real data, never administration screens (§20).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatWorkspace(
    state: StudioViewModel.StudioUiState,
    shellAutonomyPolicy: com.example.domain.core.task.AutonomyPolicy,
    projectName: String?,
    activeSessionTitle: String?,
    sessions: List<ConversationSession>,
    llmResources: List<com.example.domain.core.resource.ResourceRecord>,
    /**
     * PHASE 6 (§5.3): the shell facts for the UNIFIED STUDIO HEADER — the
     * workspace identity + the ONE switcher + status + recalls + the
     * app-settings route, handed down as value+lambda. Null = the header's
     * degraded identity-only composition.
     */
    shell: com.example.presentation.ui.components.StudioShellContext? = null,
    /**
     * D-FIW-10 (continuation round 2) — the per-resource honest economics
     * cards (providers feature VM's projection); empty = the authority is
     * absent in this build and the rows say so honestly.
     */
    modelEconomicsCards: Map<String, com.example.application.budget.ModelEconomicsProjectionService.ModelEconomicsCard> = emptyMap(),
    agents: List<com.example.domain.core.agent.AgentDefinition>,
    activeAgent: com.example.domain.core.agent.AgentDefinition?,
    isSessionBrowserOpen: Boolean,
    /** FRONTIER: the session-list search query + its setter (browser sheet). */
    sessionSearchQuery: String = "",
    onSessionSearchQueryChange: (String) -> Unit = {},
    /** FRONTIER: rename/export reach the REAL services through the screen. */
    onRenameSession: (String, String) -> Unit = { _, _ -> },
    onExportSession: (String) -> Unit = {},
    /** FIW Stage 1: session-package import (SAF pick → the unified service). */
    onImportSessionPackage: () -> Unit = {},
    /** Task-2: the capability layer's state (menu facts + drafts + mirrors). */
    capabilityState: ChatCapabilitiesViewModel.ChatCapabilitiesUiState,
    /** Task-2 §19: the adaptive width class (COMPACT / MEDIUM / EXPANDED). */
    widthClass: NavWidthClass,
    onNavigate: (String) -> Unit,
    onPromptInput: (String) -> Unit,
    /** PHASE 3 (Wave 2): consumes the staged composer prefill after applying. */
    onConsumePromptPrefill: () -> Unit = {},
    onSend: () -> Unit,
    onCancelExecution: () -> Unit,
    onRegenerate: (String) -> Unit,
    onEditMessage: (String) -> Unit,
    onResetView: () -> Unit,
    onNewSession: () -> Unit,
    onOpenSession: (String) -> Unit,
    onDeleteSession: (String) -> Unit,
    onSessionBrowserOpen: (Boolean) -> Unit,
    onModeChange: (com.example.domain.core.session.ChatMode) -> Unit,
    onSelectModel: (String?, String?) -> Unit,
    onSelectAgent: (com.example.domain.core.agent.AgentDefinition) -> Unit,
    onNetworkPolicy: (com.example.domain.core.network.NetworkPolicy) -> Unit,
    onAutonomyPolicy: (com.example.domain.core.task.AutonomyPolicy) -> Unit,
    onCreateAgent: (String, com.example.domain.core.agent.AgentRole, String, String, Set<com.example.domain.core.capability.CapabilityType>) -> Unit,
    /**
     * D-FIW-9 (continuation round 2): the EDIT path — routes to
     * AgentsViewModel.updateAgent (version-raising full-fidelity save,
     * catalog refresh, active-agent swap when it matches). Null-default
     * keeps older compositions honest.
     */
    onUpdateAgent: (String, String, com.example.domain.core.agent.AgentRole, String, String, Set<com.example.domain.core.capability.CapabilityType>) -> Unit = { _, _, _, _, _, _ -> },
    onDeleteAgent: (String) -> Unit,
    /** ---- Task-2 capability wiring ---- */
    onOpenCapabilities: () -> Unit,
    onPickFiles: (List<String>, List<String?>) -> Unit,
    onPickFolder: (String) -> Unit,
    /**
     * ROUND-3 (the silent picker): a SAF picker that failed to LAUNCH
     * (no DocumentsUI activity on the ROM) surfaces here — the honest
     * error line instead of a log-only death.
     */
    onPickLaunchFailed: (String) -> Unit = {},
    onRemoveAttachment: (String) -> Unit,
    onInvokeSearch: (String) -> Unit,
    onInvokeKnowledge: (String) -> Unit,
    /**
     * FUNCTIONAL CLOSURE (§22): the invoked capability family rides the
     * callback so the conversation can open its PENDING block with the
     * honest kind before the result arrives.
     */
    onInvokeTool: (toolName: String, argumentsJson: String, kind: com.example.presentation.state.CapabilityKind) -> Unit,
    onPingMcp: (String) -> Unit,
    onApprove: (String) -> Unit,
    onReject: (String) -> Unit,
    onRetryAfterApproval: (String) -> Unit,
    /** §13: "allow always" — the standing EXECUTE grant path (§12: confirmed). */
    onGrantAlways: (String) -> Unit,
    /** ---- ARTIFACT CANVAS (§10) wiring ---- */
    /** Opens a conversation artifact in the scope-aware preview surface. */
    onOpenArtifact: (com.example.presentation.state.ChatArtifactRef) -> Unit = {},
    /**
     * CLOSURE §8 + FIW Stage 1: request the save-result flow for an entry
     * (null = the conversation's latest result — the capability hub entry).
     * Opens the naming dialog; the confirm lands in [onConfirmResultSave].
     */
    onRequestResultSave: (String?) -> Unit = {},
    /** FIW Stage 1: confirms the naming dialog (null name = the suggestion). */
    onConfirmResultSave: (String?) -> Unit = {},
    /** FIW Stage 1: dismisses the naming dialog without saving. */
    onDismissResultSave: () -> Unit = {},
    /** FIW Stage 1: opens a conversation ATTACHMENT in the shared canvas. */
    onOpenAttachment: (com.example.presentation.state.ChatEntryAttachment) -> Unit = {},
    /** FIW Stage 1: export the ACTIVE canvas artifact to the device (SAF). */
    /** PHASE 5 (§8.2): the canvas reports unsaved edits to the Studio owner. */
    onArtifactEditsDirtyChanged: (Boolean) -> Unit = {},
    onExportActiveArtifact: () -> Unit = {},
    /** FIW Stage 1: share the ACTIVE canvas artifact as a real file stream. */
    onShareActiveArtifact: () -> Unit = {},
    /** CLOSURE §8: the artifact canvas's version lifecycle surface. */
    onLoadArtifactVersions: () -> Unit = {},
    onSaveArtifactVersion: (String) -> Unit = {},
    onRollbackArtifactVersion: (Int) -> Unit = {},
    /** Closes the artifact preview without changing conversation history. */
    onCloseArtifact: () -> Unit = {},
    /** Stages a reviewable edit request for the active artifact in the composer. */
    onRequestArtifactEdit: () -> Unit = {},
    /**
     * ROUND-3 (the silent no-response): dismisses the conversation-level
     * error banner — every honest failure reason the ViewModel writes
     * (attachment-grounding aborts, session establishment failures, blocked
     * attachment-only sends…) was previously set in state and NEVER
     * rendered anywhere, so a failed send looked like a dead button.
     */
    onDismissError: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    // PHASE 3 (Wave 2): the creation-entry templates resolve ONCE per
    // composition — the click lambda reports the resolved editable text.
    val documentCreationTemplate = uiString(
        com.example.presentation.state.ChatCapabilityTemplates.DOCUMENT
    )
    val codeCreationTemplate = uiString(
        com.example.presentation.state.ChatCapabilityTemplates.CODE
    )
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val context = LocalContext.current

    var contextSheetOpen by rememberSaveable { mutableStateOf(false) }
    var settingsSheetOpen by rememberSaveable { mutableStateOf(false) }
    var agentBuilderOpen by rememberSaveable { mutableStateOf(false) }
    var deleteAgentTarget by rememberSaveable { mutableStateOf<String?>(null) }
    // D-FIW-9 (continuation round 2): the EDIT target — the agent definition
    // the builder dialog edits (null = the create mode).
    var editAgentTarget by remember { mutableStateOf<com.example.domain.core.agent.AgentDefinition?>(null) }
    var deleteSessionTarget by rememberSaveable { mutableStateOf<String?>(null) }
    // FRONTIER RENAME: the session being renamed + its draft title (survives
    // rotation mid-edit — rememberSaveable like the delete target).
    var renameSessionTarget by rememberSaveable { mutableStateOf<String?>(null) }

    // Task-2 capability surfaces (progressive disclosure — one at a time).
    var capabilityMenuOpen by rememberSaveable { mutableStateOf(false) }
    var searchSheetOpen by rememberSaveable { mutableStateOf(false) }
    var knowledgeSheetOpen by rememberSaveable { mutableStateOf(false) }
    var skillsSheetOpen by rememberSaveable { mutableStateOf(false) }
    var toolsSheetOpen by rememberSaveable { mutableStateOf(false) }
    var mcpSheetOpen by rememberSaveable { mutableStateOf(false) }

    // §9: the intentional post-send scroll signal (a plain counter).
    var sendSignal by remember { mutableIntStateOf(0) }

    // SAF pickers (§5): the platform boundary — resolved uris are handed to
    // the capability layer; the import itself runs on the real transfer path.
    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (!uris.isNullOrEmpty()) {
            onPickFiles(
                uris.map { it.toString() },
                uris.map { runCatching { context.contentResolver.getType(it) }.getOrNull() }
            )
        }
    }
    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) onPickFolder(uri.toString())
    }

    // STAGE 7 (user round 3 — the DocumentsUI-less device): the IN-APP
    // phone-storage browser, opened as the working fallback whenever a
    // SAF picker cannot launch. The selection rides the SAME callbacks
    // the SAF pickers fill (file:// uris through the same governed import
    // path; a directory through the same folder-attachment path).
    var phoneBrowserOpen by rememberSaveable { mutableStateOf(false) }
    var phoneBrowserMode by rememberSaveable {
        mutableStateOf(com.example.presentation.ui.components.PhoneStorageBrowserMode.FILES)
    }

    // HOTFIX (attach-crash hardening): the launch call itself is now guarded
    // too — a device/ROM without a DocumentsUI activity for
    // ACTION_OPEN_DOCUMENT / ACTION_OPEN_DOCUMENT_TREE throws
    // ActivityNotFoundException synchronously, which previously ESCAPED the
    // click handler and killed the process at the tap. The guard keeps the
    // app alive and logs the honest reason instead of crashing.
    // ROUND-3 (the silent picker): surviving is not enough — a picker that
    // cannot launch is REPORTED to the user through the capability layer's
    // visible attachment-error channel (a dead-looking row was
    // indistinguishable from a working one).
    fun launchFilePickerSafely() {
        runCatching { filePicker.launch(arrayOf("*/*")) }
            .onFailure {
                android.util.Log.e("ChatWorkspace", "file picker launch failed", it)
                // USER ROUND 3: a device without DocumentsUI gets the REAL
                // fallback — the in-app storage browser — instead of a dead
                // end. The note in the browser header tells the user exactly
                // why it opened (honest fallback, never a silent swap).
                phoneBrowserMode =
                    com.example.presentation.ui.components.PhoneStorageBrowserMode.FILES
                phoneBrowserOpen = true
            }
    }

    fun launchFolderPickerSafely() {
        runCatching { folderPicker.launch(null) }
            .onFailure {
                android.util.Log.e("ChatWorkspace", "folder picker launch failed", it)
                phoneBrowserMode =
                    com.example.presentation.ui.components.PhoneStorageBrowserMode.FOLDER
                phoneBrowserOpen = true
            }
    }

    // FUNCTIONAL CLOSURE (§5): the operational truth of "an LLM is usable":
    // lifecycle ENABLED **or** ACTIVE (the runtime promotes healthy resources
    // to ACTIVE — checking only ENABLED missed them) AND health not UNAVAILABLE
    // (an enabled-but-down resource is NOT operational).
    val hasActiveLlm = llmResources.any {
        it.resourceType == ResourceType.LLM &&
            (it.lifecycleState == ResourceLifecycleState.ENABLED ||
                it.lifecycleState == ResourceLifecycleState.ACTIVE) &&
            it.healthStatus != com.example.domain.core.provider.HealthStatus.UNAVAILABLE
    }

    // §19 + CHAT FINAL CLOSURE (§10 responsive topology): the adaptive shell
    // resolves its EFFECTIVE pane policy against the width the chat shell
    // ACTUALLY measured (net of the navigation rail and shell paddings) —
    // proportional pane widths with clamps, honest downgrades (context pane
    // drops first, then the sessions pane falls back to the sheet), and a
    // guaranteed usable chat column (never a squeezed strip).
    BoxWithConstraints(modifier = modifier.testTag("agent_studio_screen")) {
        val panePolicy = ChatAdaptiveLayout.panePolicyFor(
            widthClass = widthClass,
            availableWidthDp = maxWidth.value.toInt(),
            // ARTIFACT CANVAS (§10): an active artifact claims the lowest-
            // priority pane when the expanded topology can host it, and a
            // sheet everywhere else (the policy decides, this shell obeys).
            artifactActive = state.activeArtifact != null
        )
        // PHASE 6 (§8.3): the unified header's mode resolves from the REAL
        // geometry — the animated IME inset (a hardware keyboard contributes
        // NONE, so its panes never collapse) and the chat column's MEASURED
        // height (short windows enter focus on their own). adjustNothing
        // keeps the window full-size while the IME is open; the composer's
        // imePadding is the single bottom contributor (§8.2) — the header
        // policy only reads the inset, it never consumes it.
        val headerDensity = androidx.compose.ui.platform.LocalDensity.current
        val imeBottomPx = WindowInsets.ime.getBottom(headerDensity)
        val headerMode = ChatAdaptiveLayout.studioHeaderModeFor(
            imeBottomPx = imeBottomPx,
            chatColumnHeightDp = maxHeight.value.toInt()
        )
        Row(modifier = Modifier.fillMaxSize()) {

        if (panePolicy.panes.sessionsPane) {
            ChatSessionsPane(
                sessions = sessions,
                activeSessionId = state.activeSessionId,
                searchQuery = sessionSearchQuery,
                onSearchQueryChange = onSessionSearchQueryChange,
                onOpen = onOpenSession,
                onDeleteRequest = { deleteSessionTarget = it },
                onRenameRequest = { renameSessionTarget = it },
                onExportRequest = onExportSession,
                onNewSession = onNewSession,
                onImportRequest = onImportSessionPackage,
                modifier = Modifier
                    .width(panePolicy.sessionsPaneWidthDp.coerceAtLeast(1).dp)
                    .fillMaxHeight()
            )
        }

        Column(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            // Wide columns: timeline, banner and composer keep a readable measure.
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // ---- 1. The UNIFIED STUDIO HEADER (§5.3 — one header, not two
            // stacked bars; the shell's WorkspaceTopBar is not composed on
            // this route) ----
            ChatHeader(
                sessionTitle = activeSessionTitle,
                projectName = projectName,
                chatMode = state.chatMode,
                selectedModelDisplayName = state.selectedModelDisplayName,
                activeAgentName = activeAgent?.identity?.name,
                networkPolicy = state.networkPolicy,
                autonomyPolicy = shellAutonomyPolicy,
                // PHASE 6: the shell facts + the focus-mode resolver output.
                shell = shell,
                headerMode = headerMode,
                imeVisible = imeBottomPx > 0,
                // UI POLISH §6 ("important states", no internals): the live
                // execution state — a compact indicator while the assistant
                // works (real phases only — never engine internals).
                isExecuting = state.isExecuting,
                executionPhaseLabel = state.liveExecution?.let { lifecycleLabel(it) },
                onOpenContext = { contextSheetOpen = true },
                onOpenSettings = { settingsSheetOpen = true },
                onNewSession = onNewSession,
                // §19 + CHAT FINAL CLOSURE (§10): the browser button exists
                // only when the sessions surface is a SHEET (panes already
                // show the sessions list — no duplicates).
                onOpenSessions = if (panePolicy.panes.headerSessionsButton) {
                    { onSessionBrowserOpen(true) }
                } else {
                    null
                }
            )

            // ---- 2. The conversation timeline (the hero of the screen) ----
            // LAYOUT CONTRACT (the input-acceptance fix): the timeline is
            // the WEIGHTED middle child — it takes exactly the space that
            // REMAINS between the header above and the composer below.
            // (A non-weighted child measured with fillMaxSize would claim
            // the FULL column height and lay the composer OUT OF BOUNDS —
            // the reported defect: the chat screen accepted no input
            // because the field was pushed off-screen.)
            ConversationTimeline(
                timeline = state.timeline,
                liveExecution = state.liveExecution,
                streamText = state.streamText,
                sendSignal = sendSignal,
                conversationKey = state.activeSessionId ?: "draft:${state.chatMode.name}",
                reasoningText = state.reasoningText,
                emptyContent = {
                    if (!hasActiveLlm) {
                        ConnectLlmBanner(onNavigate = { onNavigate(WorkspaceRoutes.PROVIDERS) })
                    }
                    ChatEmptyState(
                        hasSessions = sessions.isNotEmpty(),
                        onStarterPrompt = { onPromptInput(it) },
                        onResumeSessions = {
                            if (panePolicy.panes.sessionsSheet) {
                                onSessionBrowserOpen(true)
                            }
                        }
                    )
                },
                onCopy = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(it)) },
                onEdit = onEditMessage,
                onRegenerate = onRegenerate,
                onRetry = onRegenerate,
                onApprove = onApprove,
                onReject = onReject,
                onRetryAfterApproval = onRetryAfterApproval,
                onGrantAlways = onGrantAlways,
                // ARTIFACT CANVAS (§10): the timeline's artifact cards open the
                // scope-aware preview through the ViewModel — never a local
                // read, never a fabricated render.
                onOpenArtifact = onOpenArtifact,
                // CLOSURE §8 + FIW Stage 1: Result → Artifact — the message
                // action opens the NAMING dialog (request), the confirm
                // persists a versioned project artifact linked to the turn.
                onSaveAsArtifact = { onRequestResultSave(it) },
                onOpenAttachment = onOpenAttachment,
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = Phase6SpacePolicy.READING_MAX_WIDTH_DP.dp)
                    .fillMaxWidth()
            )

            // PHASE 3 (D-16, Wave 2): the staged composer prefill (the
            // artifact-edit request) is resolved HERE — at display, during
            // composition — and reported through the same editable-input
            // callback the starters and templates use; the VM never resolves
            // text. The effect only reports the RESOLVED text.
            val resolvedPrefill = state.promptPrefill?.let { uiString(it) }
            androidx.compose.runtime.LaunchedEffect(resolvedPrefill) {
                resolvedPrefill?.let { text ->
                    onPromptInput(text)
                    onConsumePromptPrefill()
                }
            }

            // ---- ROUND-3: the CONVERSATION-LEVEL error banner ----
            // Previously every honest failure message (attachment grounding
            // aborts, "add text with the attachments", session-establishment
            // failures, provider errors) was written to state.errorMessage
            // and NEVER rendered — sends that failed looked like buttons
            // that do nothing ("attaching a file triggers no response").
            // The banner sits directly ABOVE the composer where the user's
            // attention already is, and is dismissible.
            state.errorMessage?.let { message ->
                // PHASE 3 (Wave 2): the conversation-level error banner
                // resolves the resource-keyed message at display.
                val resolvedMessage = uiString(message)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                    modifier = Modifier
                        .widthIn(max = Phase6SpacePolicy.READING_MAX_WIDTH_DP.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .testTag("conversation_error_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = resolvedMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismissError) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = stringResource(R.string.chat_ws_dismiss_error_cd),
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // ---- 3. The composer — the COMMAND SURFACE (§7) ----
            // UNIFICATION HOTFIX: the [+] beside the field is the SINGLE
            // capability-hub entry (the duplicated "القدرات" strip above the
            // input is gone). One door, frontier composer pattern — the hub's
            // rows carry their own honest availability + reasons.
            ChatComposer(
                value = state.promptInput,
                isExecuting = state.isExecuting,
                onValueChange = onPromptInput,
                onSend = {
                    sendSignal++
                    onSend()
                },
                onCancel = onCancelExecution,
                onClearDraft = { onPromptInput("") },
                onQuickAttach = {
                    // ONE entry: refresh the capability facts, then open the
                    // categorized hub (attachments live in its first group).
                    onOpenCapabilities()
                    capabilityMenuOpen = true
                },
                onOpenContext = { contextSheetOpen = true },
                chatMode = state.chatMode,
                selectedModelDisplayName = state.selectedModelDisplayName,
                activeAgentName = activeAgent?.identity?.name,
                attachmentDrafts = capabilityState.attachmentDrafts,
                onRemoveAttachment = onRemoveAttachment,
                isImportingAttachment = capabilityState.isImportingAttachment,
                // FUNCTIONAL CLOSURE (§14): the attachment layer's honest
                // error channel — VISIBLE in the composer, never swallowed.
                attachmentError = capabilityState.attachmentError,
                // FRONTIER CONTEXT WINDOW: the REAL session usage + the
                // governance layer's remaining budget (REMAINING_UNKNOWN
                // hides the gauge — never a fabricated bar).
                contextTokensUsed = state.sessionTotalTokens,
                contextTokensRemaining = state.remainingBudget,
                modifier = Modifier.widthIn(max = Phase6SpacePolicy.READING_MAX_WIDTH_DP.dp)
            )
        }

        if (panePolicy.panes.contextPane) {
            ChatContextPane(
                state = state,
                capabilityState = capabilityState,
                agentName = activeAgent?.identity?.name,
                // D-FIW-8 (continuation round 2): the live card's entry point
                // into the unified execution center.
                onOpenExecutionDetail = { taskId ->
                    onNavigate(
                        com.example.presentation.ui.navigation.WorkspaceRoutes.executionDetail(taskId)
                    )
                },
                modifier = Modifier
                    .width(panePolicy.contextPaneWidthDp.coerceAtLeast(1).dp)
                    .fillMaxHeight()
            )
        }

        // ---- 4. The artifact pane — the LOWEST-priority side surface ----
        // (CHAT FINAL CLOSURE §10): rendered only when the policy says the
        // expanded topology can host it beside a USABLE chat column; every
        // other topology opens the artifact as a sheet below instead.
        if (panePolicy.panes.artifactPane && state.activeArtifact != null) {
            SmartArtifactCanvas(
                artifact = state.activeArtifact,
                content = state.artifactContent,
                isLoading = state.isArtifactLoading,
                error = state.artifactError,
                isTruncated = state.isArtifactContentTruncated,
                onEdit = onRequestArtifactEdit,
                onClose = onCloseArtifact,
                // CLOSURE §8: the full version lifecycle surface.
                versions = state.artifactVersions,
                onLoadVersions = onLoadArtifactVersions,
                onSaveVersion = onSaveArtifactVersion,
                onRollbackVersion = onRollbackArtifactVersion,
                onExport = onExportActiveArtifact,
                onShare = onShareActiveArtifact,
                onUnsavedEditsChanged = onArtifactEditsDirtyChanged,
                modifier = Modifier
                    .width(panePolicy.artifactPaneWidthDp.coerceAtLeast(1).dp)
                    .fillMaxHeight()
            )
        }
        }

        // ---- Secondary surfaces (§6: nothing stacks above the transcript) ----
    // ARTIFACT CANVAS (§10): the artifact SHEET — the honest fallback for
    // every topology the policy will not give a dedicated pane (compact,
    // medium, or an expanded width that cannot host it beside a usable
    // chat column). Same canvas, same scope invariant, smaller frame.
    if (panePolicy.panes.artifactSheet && state.activeArtifact != null) {
        ModalBottomSheet(onDismissRequest = onCloseArtifact) {
            SmartArtifactCanvas(
                artifact = state.activeArtifact,
                content = state.artifactContent,
                isLoading = state.isArtifactLoading,
                error = state.artifactError,
                isTruncated = state.isArtifactContentTruncated,
                onEdit = onRequestArtifactEdit,
                onClose = onCloseArtifact,
                // CLOSURE §8: the full version lifecycle surface.
                versions = state.artifactVersions,
                onLoadVersions = onLoadArtifactVersions,
                onSaveVersion = onSaveArtifactVersion,
                onRollbackVersion = onRollbackArtifactVersion,
                onExport = onExportActiveArtifact,
                onShare = onShareActiveArtifact,
                onUnsavedEditsChanged = onArtifactEditsDirtyChanged,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 720.dp)
            )
        }
    }
    if (contextSheetOpen) {
        ChatContextSheet(
            chatMode = state.chatMode,
            onModeChange = onModeChange,
            llmResources = llmResources.filter {
                it.resourceType == ResourceType.LLM &&
                    (it.lifecycleState == ResourceLifecycleState.ENABLED ||
                        it.lifecycleState == ResourceLifecycleState.ACTIVE)
            },
            selectedModelResourceId = state.selectedModelResourceId,
            selectedModelDisplayName = state.selectedModelDisplayName,
            onSelectModel = onSelectModel,
            // D-FIW-10 (continuation round 2): the REAL economics card of
            // each row — the providers feature VM's projection.
            economicsCards = modelEconomicsCards,
            agents = agents,
            activeAgentId = activeAgent?.identity?.id?.value,
            onSelectAgent = onSelectAgent,
            onDeleteAgentRequest = { deleteAgentTarget = it },
            onBuildAgent = { agentBuilderOpen = true },
            // D-FIW-9 (continuation round 2): the EDIT path entry — opens the
            // builder dialog PREFILLED with the existing definition.
            onEditAgent = { editAgentTarget = it },
            // PHASE 6 (§7.2 — Studio→Budget): the model row's typed
            // cost-details action (never a model-pin change).
            onOpenCostDetails = { record ->
                onNavigate(
                    com.example.presentation.ui.navigation.WorkspaceRoutes.budget(
                        tab = com.example.presentation.ui.navigation.WorkspaceRoutes.BudgetTab.PROVIDERS,
                        providerId = record.providerId,
                        serviceId = record.serviceId.takeIf { it.isNotBlank() },
                        resourceId = record.resourceId.value,
                        modelId = record.metadata["offeringId"]?.takeIf { it.isNotBlank() }
                    )
                )
            },
            onDismiss = { contextSheetOpen = false }
        )
    }

    if (settingsSheetOpen) {
        ChatSettingsSheet(
            networkPolicy = state.networkPolicy,
            autonomyPolicy = shellAutonomyPolicy,
            consumedTokens = state.currentTokensConsumed,
            remainingBudget = state.remainingBudget,
            totalSession = state.sessionTotalTokens,
            onNetworkPolicy = onNetworkPolicy,
            onAutonomyPolicy = onAutonomyPolicy,
            onNewSession = onNewSession,
            onResetView = {
                // §8: honest semantics — view reset only, no durable claim.
                settingsSheetOpen = false
                onResetView()
            },
            onDismiss = { settingsSheetOpen = false }
        )
    }

    // ---- Task-2 §18: the scalable session browser surface ----
    // CHAT FINAL CLOSURE (§10): the sheet is the sessions surface whenever
    // the EFFECTIVE policy says so (compact, or a downgraded medium/expanded
    // whose width cannot host the pane beside a usable chat column).
    if (panePolicy.panes.sessionsSheet && isSessionBrowserOpen) {
        SessionBrowserSheet(
            sessions = sessions,
            activeSessionId = state.activeSessionId,
            searchQuery = sessionSearchQuery,
            onSearchQueryChange = onSessionSearchQueryChange,
            onOpen = { sessionId ->
                onOpenSession(sessionId)
                onSessionBrowserOpen(false)
            },
            onDeleteRequest = { deleteSessionTarget = it },
            onRenameRequest = { renameSessionTarget = it },
            onExportRequest = onExportSession,
            onNewSession = {
                onNewSession()
                onSessionBrowserOpen(false)
            },
            onImportRequest = {
                onSessionBrowserOpen(false)
                onImportSessionPackage()
            },
            onDismiss = { onSessionBrowserOpen(false) }
        )
    }

    // ---- Task-2 §3/§4: the capability entry point's surfaces ----
    if (capabilityMenuOpen) {
        ChatCapabilityMenu(
            capabilities = capabilityState.capabilities,
            isInvoking = capabilityState.isInvoking,
            onDismiss = { capabilityMenuOpen = false },
            onCapabilityClick = { key ->
                capabilityMenuOpen = false
                when (key) {
                    ChatCapabilityKey.ATTACH_FILE -> launchFilePickerSafely()
                    ChatCapabilityKey.ATTACH_FOLDER -> launchFolderPickerSafely()
                    ChatCapabilityKey.KNOWLEDGE_RETRIEVAL -> knowledgeSheetOpen = true
                    ChatCapabilityKey.SEARCH_INTELLIGENCE -> searchSheetOpen = true
                    // UI POLISH §4: the AGENT entry opens the EXISTING
                    // conversation-context sheet (agent catalog + model
                    // binding) — one surface, one selection concept.
                    ChatCapabilityKey.AGENT -> contextSheetOpen = true
                    // UI POLISH §4: the WORKFLOW entry navigates to the
                    // EXISTING tasks/plans board (TasksScreen hosts the
                    // workflows builder — presentation integration only).
                    ChatCapabilityKey.WORKFLOW -> onNavigate(WorkspaceRoutes.TASKS)
                    ChatCapabilityKey.SKILLS -> skillsSheetOpen = true
                    ChatCapabilityKey.TOOLS -> toolsSheetOpen = true
                    ChatCapabilityKey.MCP_SERVERS -> mcpSheetOpen = true
                    // UI POLISH §4 (Creation via the conversation's REAL
                    // generation path): the entry PREFILLS the draft (§18 —
                    // never auto-sends; the user stays in control of send).
                    ChatCapabilityKey.DOCUMENT_CREATION ->
                        onPromptInput(documentCreationTemplate)
                    ChatCapabilityKey.CODE_CREATION ->
                        onPromptInput(codeCreationTemplate)
                    // UNAVAILABLE ≠ HIDDEN (§3): the version-level disabled
                    // rows stay visible in the hub with their real reason —
                    // they are not clickable and reach no handler.
                    ChatCapabilityKey.VISION_ANALYSIS,
                    ChatCapabilityKey.IMAGE_GENERATION,
                    ChatCapabilityKey.SPEECH,
                    ChatCapabilityKey.CAMERA,
                    ChatCapabilityKey.SCREEN_SHARE -> Unit
                    // FIW Stage 1: the save-result entry is WIRED — it opens
                    // the naming dialog for the conversation's latest result.
                    ChatCapabilityKey.RESULT_TO_ARTIFACT -> onRequestResultSave(null)
                }
            }
        )
    }

    // STAGE 7 (user round 3): the IN-APP phone-storage browser — the
    // working fallback for devices without a DocumentsUI activity. It opens
    // from the guarded launcher failures above and hands its selection to
    // the SAME callbacks the SAF pickers feed (file:// uris / directory).
    if (phoneBrowserOpen) {
        com.example.presentation.ui.components.PhoneStorageBrowserSheet(
            mode = phoneBrowserMode,
            fallbackNote = stringResource(R.string.chat_ws_phone_browser_fallback_note),
            onConfirmFiles = { uris ->
                phoneBrowserOpen = false
                onPickFiles(
                    uris,
                    uris.map { uri ->
                        runCatching {
                            context.contentResolver.getType(android.net.Uri.parse(uri))
                        }.getOrNull()
                    }
                )
            },
            onConfirmFolder = { directoryUri ->
                phoneBrowserOpen = false
                onPickFolder(directoryUri)
            },
            onDismiss = { phoneBrowserOpen = false }
        )
    }

    if (searchSheetOpen) {
        ChatSearchSheet(
            isInvoking = capabilityState.isInvoking,
            onDismiss = { searchSheetOpen = false },
            onRun = { query ->
                searchSheetOpen = false
                onInvokeSearch(query)
            }
        )
    }

    if (knowledgeSheetOpen) {
        ChatKnowledgeSheet(
            isInvoking = capabilityState.isInvoking,
            documentCount = capabilityState.knowledgeDocumentCount,
            onDismiss = { knowledgeSheetOpen = false },
            onRun = { query ->
                knowledgeSheetOpen = false
                onInvokeKnowledge(query)
            }
        )
    }

    if (skillsSheetOpen) {
        ChatSkillBrowserSheet(
            skills = capabilityState.skills,
            isInvoking = capabilityState.isInvoking,
            onDismiss = { skillsSheetOpen = false },
            onRunSkill = { skill, argumentsJson ->
                skillsSheetOpen = false
                // §17: the card already built the VALIDATED payload (defaults
                // merged, optionals omitted) — it rides as-is.
                onInvokeTool(skill.id, argumentsJson, com.example.presentation.state.CapabilityKind.SKILL)
            }
        )
    }

    if (toolsSheetOpen) {
        ChatToolBrowserSheet(
            tools = capabilityState.tools,
            isInvoking = capabilityState.isInvoking,
            onDismiss = { toolsSheetOpen = false },
            onRunTool = { tool, argumentsJson ->
                toolsSheetOpen = false
                // §18: the card's typed+validated payload rides as-is.
                onInvokeTool(tool.name, argumentsJson, com.example.presentation.state.CapabilityKind.TOOL)
            }
        )
    }

    if (mcpSheetOpen) {
        ChatMcpBrowserSheet(
            servers = capabilityState.mcpServers,
            isDiscovering = capabilityState.isDiscoveringMcp,
            isInvoking = capabilityState.isInvoking,
            onDismiss = { mcpSheetOpen = false },
            onPing = onPingMcp,
            onRunTool = { server, toolName, argumentsJson ->
                mcpSheetOpen = false
                // The registered MCP tool name is "<server>__<tool>" (the
                // HEALTHY-only registration contract).
                onInvokeTool(
                    "${server.id}__$toolName",
                    argumentsJson,
                    com.example.presentation.state.CapabilityKind.MCP
                )
            }
        )
    }

    if (agentBuilderOpen || editAgentTarget != null) {
        AgentBuilderDialog(
            onConfirm = { name, role, description, systemPrompt, capabilities ->
                onCreateAgent(name, role, description, systemPrompt, capabilities)
                agentBuilderOpen = false
            },
            onDismiss = {
                agentBuilderOpen = false
                editAgentTarget = null
            },
            // D-FIW-9 (continuation round 2): the edit mode — the SAME dialog
            // prefilled with the EXISTING definition; the confirm routes to
            // the ViewModel's updateAgent (version raise + catalog refresh +
            // active-agent swap). A failed save keeps the dialog open with
            // the fields intact — the edit is never silently lost.
            editTarget = editAgentTarget,
            onUpdateAgent = { agentId, name, role, description, systemPrompt, capabilities ->
                onUpdateAgent(agentId, name, role, description, systemPrompt, capabilities)
                editAgentTarget = null
            }
        )
    }

    deleteAgentTarget?.let { targetId ->
        val agentName = agents.firstOrNull {
            it.identity.id.value == targetId
        }?.identity?.name ?: ""
        com.example.presentation.ui.components.ConfirmDialog(
            title = stringResource(R.string.chat_ws_delete_agent_title),
            message = stringResource(R.string.chat_ws_delete_agent_message, agentName),
            confirmLabel = stringResource(R.string.chat_ws_delete_confirm),
            onConfirm = {
                onDeleteAgent(targetId)
                deleteAgentTarget = null
            },
            onDismiss = { deleteAgentTarget = null }
        )
    }

    // §18: destructive session deletion confirms.
    deleteSessionTarget?.let { targetId ->
        val sessionTitle = sessions.firstOrNull {
            it.id.value == targetId
        }?.title ?: ""
        com.example.presentation.ui.components.ConfirmDialog(
            title = stringResource(R.string.chat_ws_delete_session_title),
            message = stringResource(R.string.chat_ws_delete_session_message, sessionTitle),
            confirmLabel = stringResource(R.string.chat_ws_delete_confirm),
            onConfirm = {
                onDeleteSession(targetId)
                deleteSessionTarget = null
            },
            onDismiss = { deleteSessionTarget = null }
        )
    }

    // FIW Stage 1 — the save-result naming dialog: the user NAMES the
    // output (prefilled with the honest timestamp suggestion); the confirm
    // rides the REAL versioned-artifact pipeline and the entry gains its
    // card. The dialog is driven by the ViewModel state (survives rotation).
    state.resultSaveTargetEntryId?.let {
        var draftName by rememberSaveable(it) {
            mutableStateOf(state.resultSaveSuggestedName ?: "")
        }
        AlertDialog(
            onDismissRequest = onDismissResultSave,
            title = { Text(stringResource(R.string.chat_ws_save_result_title)) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.chat_ws_save_result_message),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = draftName,
                        onValueChange = { if (it.length <= 120) draftName = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.chat_ws_save_result_name_label)) },
                        supportingText = {
                            Text(stringResource(R.string.chat_ws_save_result_name_hint))
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("result_save_name_field")
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { onConfirmResultSave(draftName) },
                    enabled = draftName.isNotBlank(),
                    modifier = Modifier.testTag("result_save_confirm")
                ) { Text(stringResource(R.string.chat_ws_action_save)) }
            },
            dismissButton = {
                TextButton(onClick = onDismissResultSave) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    // FRONTIER RENAME: the honest inline rename dialog — pre-filled with
    // the CURRENT title (the user edits what exists, never retypes it).
    renameSessionTarget?.let { targetId ->
        val current = sessions.firstOrNull { it.id.value == targetId }?.title ?: ""
        var draftTitle by rememberSaveable(targetId) { mutableStateOf(current) }
        AlertDialog(
            onDismissRequest = { renameSessionTarget = null },
            title = { Text(stringResource(R.string.chat_ws_rename_session_title)) },
            text = {
                OutlinedTextField(
                    value = draftTitle,
                    onValueChange = { if (it.length <= 80) draftTitle = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.chat_ws_rename_session_label)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_session_field")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameSession(targetId, draftTitle)
                        renameSessionTarget = null
                    },
                    enabled = draftTitle.isNotBlank(),
                    modifier = Modifier.testTag("rename_session_confirm")
                ) { Text(stringResource(R.string.chat_ws_action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { renameSessionTarget = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
    }
}

/**
 * First-run guidance (carried over from the old surface — task-oriented
 * help, not engine internals): connect an LLM provider to activate
 * conversations.
 */
@Composable
private fun ConnectLlmBanner(onNavigate: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("studio_connect_llm_banner"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Dns,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.chat_ws_connect_llm_banner_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = stringResource(R.string.chat_ws_connect_llm_banner_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(onClick = onNavigate) {
                Text(stringResource(R.string.chat_ws_connect_llm_banner_action))
            }
        }
    }
}

// ---------------------------------------------------------------------------
// §18 — the SCALABLE session browser surfaces
// ---------------------------------------------------------------------------

/**
 * The sessions PANE (medium/expanded): the real durable sessions, ordered
 * most-recently-active first (the repository's ordering), with search +
 * open + rename + export + delete-with-confirmation (FRONTIER session
 * management — the REAL services, never mock actions).
 */
@Composable
private fun ChatSessionsPane(
    sessions: List<ConversationSession>,
    activeSessionId: String?,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onOpen: (String) -> Unit,
    onDeleteRequest: (String) -> Unit,
    onRenameRequest: (String) -> Unit,
    onExportRequest: (String) -> Unit,
    onNewSession: () -> Unit,
    /** FIW Stage 1: session-package import entry (SAF OpenDocument). */
    onImportRequest: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
        modifier = modifier.testTag("sessions_pane")
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.chat_ws_sessions_pane_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                // FIW Stage 1: the session-package IMPORT entry — a real
                // SAF pick of a .aiv0session.json (never a hidden path).
                IconButton(onClick = onImportRequest, modifier = Modifier.testTag("pane_btn_import_session")) {
                    Icon(
                        Icons.Default.FileDownload,
                        contentDescription = stringResource(R.string.chat_ws_import_session_label),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onNewSession, modifier = Modifier.testTag("pane_btn_new_session")) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = stringResource(R.string.chat_ws_new_session_label),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            SessionSearchField(
                query = searchQuery,
                onQueryChange = onSearchQueryChange,
                testTagPrefix = "pane"
            )
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (sessions.isEmpty()) {
                    item(key = "pane_empty") {
                        Text(
                            if (searchQuery.isNotBlank()) {
                                stringResource(R.string.chat_ws_sessions_empty_search, searchQuery.trim())
                            } else {
                                stringResource(R.string.chat_ws_sessions_empty)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                items(sessions, key = { it.id.value }) { session ->
                    SessionRow(
                        session = session,
                        isActive = session.id.value == activeSessionId,
                        onOpen = { onOpen(session.id.value) },
                        onDelete = { onDeleteRequest(session.id.value) },
                        onRename = { onRenameRequest(session.id.value) },
                        onExport = { onExportRequest(session.id.value) }
                    )
                }
            }
        }
    }
}

/** The COMPACT session browser (§18: a full-height sheet, not a tiny dialog). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionBrowserSheet(
    sessions: List<ConversationSession>,
    activeSessionId: String?,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onOpen: (String) -> Unit,
    onDeleteRequest: (String) -> Unit,
    onRenameRequest: (String) -> Unit,
    onExportRequest: (String) -> Unit,
    onNewSession: () -> Unit,
    onDismiss: () -> Unit,
    /** FIW Stage 1: session-package import entry (SAF OpenDocument). */
    onImportRequest: () -> Unit = {}
) {
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.testTag("session_browser_sheet")) {
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp)
                .heightIn(max = 560.dp)
        ) {
            Text(stringResource(R.string.chat_ws_session_browser_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            // PHASE 5 (P5-F2): the browser's CURRENT scope, stated once (shared
            // + active project, or shared-only when no project is active).
            val browserScope = LocalSessionBrowserScope.current
            Text(
                text = if (browserScope.projectId == null) {
                    stringResource(R.string.sess_browser_scope_shared_only)
                } else if (browserScope.projectName != null) {
                    stringResource(R.string.sess_browser_scope_project, browserScope.projectName!!)
                } else {
                    stringResource(R.string.sess_browser_scope_project_unnamed)
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .testTag("session_browser_scope_line")
            )
            Spacer(modifier = Modifier.height(8.dp))
            // FIW Stage 1: the session-package IMPORT entry (SAF pick).
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                androidx.compose.material3.TextButton(
                    onClick = onImportRequest,
                    modifier = Modifier.testTag("sheet_btn_import_session")
                ) {
                    Icon(
                        Icons.Default.FileDownload,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.chat_ws_import_session_label))
                }
            }
            SessionSearchField(
                query = searchQuery,
                onQueryChange = onSearchQueryChange,
                testTagPrefix = "sheet"
            )
            if (sessions.isEmpty()) {
                Text(
                    if (searchQuery.isNotBlank()) {
                        stringResource(R.string.chat_ws_sessions_empty_search, searchQuery.trim())
                    } else {
                        stringResource(R.string.chat_ws_sessions_empty)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(sessions, key = { it.id.value }) { session ->
                        SessionRow(
                            session = session,
                            isActive = session.id.value == activeSessionId,
                            onOpen = { onOpen(session.id.value) },
                            onDelete = { onDeleteRequest(session.id.value) },
                            onRename = { onRenameRequest(session.id.value) },
                            onExport = { onExportRequest(session.id.value) }
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(onClick = onNewSession, modifier = Modifier.testTag("sheet_btn_new_session")) {
                Text(stringResource(R.string.chat_ws_new_session_label))
            }
        }
    }
}

/**
 * FRONTIER SEARCH: the shared session-list query field — case-insensitive
 * title/agent/model search (the pure filter runs upstream; this is only
 * the honest input surface).
 */
@Composable
private fun SessionSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    testTagPrefix: String
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = { Text(stringResource(R.string.chat_ws_session_search_hint)) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.testTag("${testTagPrefix}_search_clear")
                ) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.chat_ws_clear_search_cd), modifier = Modifier.size(18.dp))
                }
            }
        },
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .testTag("${testTagPrefix}_session_search")
    )
}

/** One session row shared by the pane and the sheet (§18: title/mode/time/model
 *  + FRONTIER rename/export/delete actions — the REAL services). */
@Composable
private fun SessionRow(
    session: ConversationSession,
    isActive: Boolean,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onExport: () -> Unit
) {
    val timeFormat = remember { SimpleDateFormat("HH:mm • dd/MM", Locale.getDefault()) }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        onClick = onOpen,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("session_item_${session.id.value}")
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (session.mode == com.example.domain.core.session.ChatMode.QUICK_CHAT) {
                        Icons.Default.PlayArrow
                    } else {
                        Icons.Default.Psychology
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = session.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    // PHASE 5 (P5-F2, Contract V1.2 §4.2 "بيانات الصف"): the scope
                    // badge and the mode from the REAL enum (ChatMode), spelled
                    // out as text — never inferred from agentId, never icon-only.
                    SessionAffiliationLabels(session = session)
                    Text(
                        text = stringResource(
                            R.string.chat_ws_session_stats,
                            session.turnCount,
                            session.totalTokensConsumed,
                            timeFormat.format(Date(session.lastActiveAtEpochMs))
                        ) + (session.modelDisplayName?.let { " • $it" } ?: ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            // F-02 (responsive): the three 48dp actions live on a second row so
            // the title/stats column is never starved by unweighted buttons.
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.padding(top = 4.dp)
            ) {
                IconButton(onClick = onRename, modifier = Modifier.testTag("btn_rename_session_${session.id.value}")) {
                    Icon(
                        Icons.Default.Edit,
                        contentDescription = stringResource(R.string.chat_ws_rename_session_cd, session.title),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onExport, modifier = Modifier.testTag("btn_export_session_${session.id.value}")) {
                    Icon(
                        Icons.Default.Share,
                        contentDescription = stringResource(R.string.chat_ws_export_session_cd, session.title),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                // F-20 (test coverage): the delete action now carries the
                // btn_delete_session_${id} tag like its siblings.
                IconButton(onClick = onDelete, modifier = Modifier.testTag("btn_delete_session_${session.id.value}")) {
                    Icon(
                        Icons.Default.DeleteSweep,
                        contentDescription = stringResource(R.string.chat_ws_delete_session_cd, session.title),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// §19 — the CONTEXT/EXECUTION pane (expanded only)
// ---------------------------------------------------------------------------

/**
 * The context pane shows the conversation's REAL runtime context: the
 * session binding (mode/model/agent), the live execution's honest phase +
 * counters, and the capability layer's availability summary. It READS state
 * only — every mutation stays in the chat itself (§20: no administration
 * clutter inside the conversation surface).
 */
@Composable
private fun ChatContextPane(
    state: StudioViewModel.StudioUiState,
    capabilityState: ChatCapabilitiesViewModel.ChatCapabilitiesUiState,
    agentName: String?,
    /** D-FIW-8 (continuation round 2): opens the unified execution center. */
    onOpenExecutionDetail: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
        modifier = modifier.testTag("context_pane")
    ) {
        Column(
            modifier = Modifier
                .padding(10.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.chat_ws_context_pane_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            // The session binding card (all real state).
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
                Column(modifier = Modifier.padding(10.dp)) {
                    ContextRow(stringResource(R.string.chat_ws_context_row_mode), if (state.chatMode == com.example.domain.core.session.ChatMode.QUICK_CHAT) stringResource(R.string.chat_ws_mode_quick_chat) else stringResource(R.string.chat_ws_mode_agent))
                    ContextRow(stringResource(R.string.chat_ws_context_row_model), state.selectedModelDisplayName ?: stringResource(R.string.chat_ws_model_auto))
                    ContextRow(stringResource(R.string.chat_ws_context_row_agent), agentName ?: "—")
                    ContextRow(stringResource(R.string.chat_ws_context_row_tokens), "${state.sessionTotalTokens}")
                    ContextRow(stringResource(R.string.chat_ws_context_row_budget), "${state.remainingBudget}")
                    // UI POLISH §6: the user-facing display name — never the
                    // raw enum identifier (internal/debug values stay out of
                    // the conversation surfaces).
                    ContextRow(stringResource(R.string.chat_ws_context_row_network), state.networkPolicy.displayName)
                }
            }

            // The live execution card (the REAL lifecycle projection).
            val live = state.liveExecution
            if (live != null) {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        ContextRow(stringResource(R.string.chat_ws_context_row_phase), lifecycleLabel(live))
                        live.phaseDetail?.let { ContextRow(stringResource(R.string.chat_ws_context_row_detail), uiString(it)) }
                        ContextRow(stringResource(R.string.chat_ws_context_row_actions), "${live.actionCount}")
                        ContextRow(stringResource(R.string.chat_ws_context_row_tools), "${live.toolCount}")
                        ContextRow(stringResource(R.string.chat_ws_context_row_duration), "%.1fs".format((System.currentTimeMillis() - live.startedAtMs) / 1000.0))
                        // D-FIW-8 (continuation round 2): the live card is an
                        // entry point into the unified execution center — the
                        // execution id here IS the ExecutionHost task id.
                        androidx.compose.material3.TextButton(
                            onClick = { onOpenExecutionDetail(live.executionId) },
                            modifier = Modifier.fillMaxWidth().testTag("btn_open_execution_center_chat")
                        ) {
                            androidx.compose.material3.Icon(
                                androidx.compose.material.icons.Icons.Default.Timeline,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            androidx.compose.material3.Text(
                                stringResource(R.string.chat_ws_open_execution_center),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }

            // The capability availability summary (§4 — real states only).
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
                Column(modifier = Modifier.padding(10.dp)) {
                    val available = capabilityState.capabilities.count {
                        it.status == ChatCapabilityStatus.AVAILABLE
                    }
                    val planned = capabilityState.capabilities.count {
                        it.status == ChatCapabilityStatus.PLANNED
                    }
                    ContextRow(stringResource(R.string.chat_ws_context_row_available_caps), "$available")
                    if (planned > 0) ContextRow(stringResource(R.string.chat_ws_context_row_planned_caps), "$planned")
                    ContextRow(stringResource(R.string.chat_ws_context_row_registered_tools), "${capabilityState.tools.size}")
                    ContextRow(stringResource(R.string.chat_ws_context_row_enabled_skills), "${capabilityState.skills.count { it.state == com.example.domain.core.extension.SkillState.ENABLED }}")
                }
            }
        }
    }
}

@Composable
private fun ContextRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        // F-01 (responsive): the label keeps its natural width; the VALUE is
        // the flexible one so a long value wraps/ellipsizes instead of
        // pushing the label out of the pane.
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f, fill = false),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
