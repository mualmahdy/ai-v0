package com.example.presentation.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.domain.core.resource.ResourceLifecycleState
import com.example.domain.core.ui.NavigationMode
import com.example.domain.core.ui.NavigationSettings
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.format.uiStringDecoded
import com.example.presentation.ui.components.DiagnosticBanner
import com.example.presentation.ui.navigation.PrimaryNavForm
import com.example.presentation.ui.navigation.ShellGeometry
import com.example.presentation.ui.navigation.ShellUserRequests
import com.example.presentation.ui.navigation.WorkspaceNavigationCoordinator
import com.example.presentation.ui.navigation.WorkspaceRoutes
import com.example.presentation.ui.navigation.destinationLabelRes
import com.example.presentation.ui.navigation.resolveShellLayout
import com.example.presentation.ui.navigation.ShellPresentation
import com.example.presentation.ui.navigation.topLevelDestinations
import com.example.presentation.ui.shell.AppBottomNavigationBar
import com.example.presentation.ui.shell.NavDrawerRecallButton
import com.example.presentation.ui.shell.PrimaryNavDrawerOverlay
import com.example.presentation.ui.shell.PrimarySideBar
import com.example.presentation.ui.shell.SecondaryPanel
import com.example.presentation.ui.shell.SecondaryPanelOverlay
import com.example.presentation.ui.shell.SecondaryPanelRecallButton
import com.example.presentation.ui.screens.activity.UnifiedActivityFeedScreen
import com.example.presentation.ui.screens.dashboard.DashboardScreen
import com.example.presentation.ui.screens.home.HomeScreen
import com.example.presentation.ui.screens.decision.DecisionScreen
import com.example.presentation.ui.screens.extensions.ExtensionsScreen
import com.example.presentation.ui.screens.files.FilesScreen
import com.example.presentation.ui.screens.governance.GovernanceScreen
import com.example.presentation.ui.screens.knowledge.KnowledgeScreen
import com.example.presentation.ui.screens.projects.ProjectsScreen
import com.example.presentation.ui.screens.radar.RadarScreen
import com.example.presentation.ui.screens.settings.SettingsScreen
import com.example.presentation.ui.screens.studio.StudioScreen
import com.example.presentation.ui.screens.tasks.TasksScreen
import com.example.presentation.viewmodel.MainViewModel

/**
 * ============================================================================
 * MainAppScreen — the REAL smart-workspace shell (UI revamp + Design
 * Closure phases B/C)
 * ============================================================================
 *
 * A real navigation architecture (androidx.navigation NavHost with a back
 * stack, state restoration and single-top destinations):
 *
 *   - TopAppBar: the HONEST context hierarchy — the active WORKSPACE name
 *     as the title, the active PROJECT as the subtitle (from the projects
 *     feature VM — never workspace data relabeled as a project), the
 *     workspace SWITCHER (WorkspaceRuntimeService) and the live
 *     intelligence status chip;
 *   - Adaptive navigation (M3 window size classes): compact widths get the
 *     bottom NavigationBar; medium/expanded widths get a side
 *     NavigationRail — both composed from the ONE topLevelDestinations
 *     taxonomy (unique icons per destination);
 *   - Bottom destinations: الرئيسية (real work center) / الدردشة /
 *     المشاريع (the real projects surface) / النشاط / المزيد;
 *   - "المزيد": the three-group capability center (Workspace /
 *     Intelligence / Governance & System) routing to every secondary
 *     surface;
 *   - Global diagnostic banner + snackbar error surfaces in ONE place,
 *     each fed from its owning feature's own channel.
 *
 * PHASE 3 (D-12/D-16, wave 1): every shell-owned literal reads from the
 * resources now (strings_phase3 — full AR/EN parity) so the shell renders
 * completely in the effective UI language; string-bearing state that
 * OTHER features own (error/banners messages) stays with its owner and
 * extracts in its own wave.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppScreen(
    viewModel: MainViewModel,
    tasksViewModel: com.example.presentation.viewmodel.TasksViewModel? = null,
    filesViewModel: com.example.presentation.viewmodel.FilesViewModel,
    settingsViewModel: com.example.presentation.viewmodel.SettingsViewModel,
    studioViewModel: com.example.presentation.viewmodel.StudioViewModel,
    // CHAT CAPABILITIES (Task 2): the chat feature's capability layer VM —
    // the availability catalog, attachment drafts, and the governed
    // tool/skill/MCP/search/knowledge invocation state.
    chatCapabilitiesViewModel: com.example.presentation.viewmodel.ChatCapabilitiesViewModel,
    sessionsViewModel: com.example.presentation.viewmodel.SessionsViewModel,
    // ADR-6 slice 3: the KNOWLEDGE feature ViewModel (RAG base + semantic
    // engine + memory browser) — owned here, passed to the screens that
    // render or read its state.
    knowledgeViewModel: com.example.presentation.viewmodel.KnowledgeViewModel,
    // ADR-6 slice 4: the GOVERNANCE feature ViewModel (observatory + human
    // approval surface) — owned here, passed to the governance screen.
    governanceViewModel: com.example.presentation.viewmodel.GovernanceViewModel,
    // ADR-6 slice 5: the PROVIDERS feature ViewModel (control room: the
    // provider/resource flows, the connect wizard, the credential dialog) —
    // owned here; the providers screen composes on it and the shell's
    // status chip reads its materialized resources.
    providersViewModel: com.example.presentation.viewmodel.ProvidersViewModel,
    // ADR-6 slice 6: the RADAR feature ViewModel (the evolution observatory)
    // — owned here; the radar screen composes on it and its honest error
    // channel surfaces in the global snackbar.
    radarViewModel: com.example.presentation.viewmodel.RadarViewModel,
    // ADR-6 slice 6: the DECISION feature ViewModel (the CBR-MDP cockpit) —
    // owned here; it collects the decision share of the studio signal bus
    // itself, and the decision screen composes on it.
    decisionViewModel: com.example.presentation.viewmodel.DecisionViewModel,
    // ADR-6 slice 6: the WORKFLOWS feature ViewModel (plan builder + durable
    // library + resume) — owned here; the tasks screen composes on it and
    // the explorer's plans row reads its state.
    workflowsViewModel: com.example.presentation.viewmodel.WorkflowsViewModel,
    // ADR-6 slice 7: the AGENTS feature ViewModel (the durable agent
    // catalog + the runtime registration seam) — owned here; the Studio
    // picker, the Tasks builder and the Explorer row compose on it, and
    // its honest error channel surfaces in the global snackbar.
    agentsViewModel: com.example.presentation.viewmodel.AgentsViewModel,
    // ADR-6 slice 7: the EXTENSIONS feature ViewModel (MCP + skills +
    // plugins + integrations) — owned here; the extensions screen composes
    // on it and its honest error channel surfaces in the global snackbar.
    extensionsViewModel: com.example.presentation.viewmodel.ExtensionsViewModel,
    // CLOSURE §11: the SYSTEM HEALTH feature ViewModel (repair/recovery
    // surface) — owned here; the health screen composes on it.
    systemHealthViewModel: com.example.presentation.viewmodel.SystemHealthViewModel? = null,
    // ADR-6 slice 7: the ACTIVITY feature ViewModel (the unified activity
    // feed) — owned here; the activity screen composes on it (it collects
    // the studio bus's Started stake itself).
    activityViewModel: com.example.presentation.viewmodel.ActivityViewModel,
    // UI Design Closure (phase B): the PROJECTS feature ViewModel — the real
    // project-management surface (list / current binding / create / switch /
    // lifecycle). The shell's TopBar subtitle and the Home work center read
    // its display state (owner-VM composition — the same pattern as every
    // other feature seam in this shell).
    projectsViewModel: com.example.presentation.viewmodel.ProjectsViewModel,
    // STAGE 7: the BUDGET observatory VM (period balances / ledger / holds /
    // per-provider cost over the REAL BudgetDashboardService). Nullable —
    // same optional-feature pattern as systemHealthViewModel (the route
    // renders its screen only when provided).
    budgetViewModel: com.example.presentation.viewmodel.BudgetViewModel? = null,
    // STAGE 7: the APP-LOCK settings VM (the lock's real control surface).
    // Nullable — the settings category falls back to its honest note when
    // not provided (same optional pattern).
    appLockSettingsViewModel: com.example.presentation.viewmodel.AppLockSettingsViewModel? = null,
    // STAGE 7: the persisted theme policy (value + lambda — the shell/Activity
    // owns the store; the settings surface reads and writes it).
    themeMode: com.example.domain.core.ui.ThemeMode = com.example.domain.core.ui.ThemeMode.SYSTEM,
    onThemeMode: (com.example.domain.core.ui.ThemeMode) -> Unit = {},
    // STAGE 7 (user round 3): the screenshot-protection policy (value +
    // lambda — the shell/Activity owns the store AND the window flag; the
    // settings privacy surface reads and writes the policy only).
    screenshotProtection: Boolean = true,
    onScreenshotProtection: (Boolean) -> Unit = {},
    /**
     * D-FIW-8 (continuation round 2) — the per-taskId factory provider of
     * the unified execution center's ViewModel (null = the route renders
     * its honest unavailable state, never a fabricated center). The shell
     * composes it inside the EXECUTION_DETAIL route with the taskId arg.
     */
    executionDetailViewModelFactory: ((String) -> androidx.lifecycle.ViewModelProvider.Factory)? = null,
    /** PHASE 5 (P5-F3): the project Artifact Browser's per-(workspaceId, projectId) VM factory provider. */
    artifactsViewModelFactory: ((String, Long) -> androidx.lifecycle.ViewModelProvider.Factory)? = null,
    /**
     * STEP 2 (navigation modes, D-14): the persisted navigation POLICY
     * (mode + the per-mode toggles) — value + lambda, the exact
     * value+lambda ownership split of themeMode: the Activity/shell owns
     * the store; the shell chrome and the Settings surface read and
     * write the policy only. Defaults keep every pre-existing caller
     * compiling (and the default policy ADAPTIVE renders exactly the
     * pre-Step-2 width-adaptive shell).
     */
    navigationSettings: NavigationSettings = NavigationSettings.DEFAULT,
    onNavigationSettingsChange: (NavigationSettings) -> Unit = {},
    /**
     * PHASE 3 (D-16 / OD-05): the app language POLICY (value + lambda —
     * the exact value+lambda ownership split of themeMode and the
     * navigation policy: the Activity owns the process-owned store AND
     * the per-API application controller; the Settings language category
     * reads and writes the policy only). Defaults keep every pre-existing
     * caller compiling (SYSTEM is the honest default policy).
     */
    appLanguagePreference: com.example.domain.core.ui.AppLanguagePreference =
        com.example.domain.core.ui.AppLanguagePreference.SYSTEM,
    onAppLanguagePreference: (com.example.domain.core.ui.AppLanguagePreference) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()
    val allWorkspaces by viewModel.allWorkspaces.collectAsState()
    val activeWorkspace by viewModel.activeWorkspace.collectAsState()
    // ADR-6 SLICE 2: the studio feature's own surfaces (transcript errors,
    // degradation banners) render in the SAME global honest surfaces as
    // the shared ones — each from its OWN source of truth.
    val studioState by studioViewModel.state.collectAsState()
    // ADR-6 SLICE 3: the knowledge feature's honest error channel (ingest
    // failures, deletion errors, memory-store errors) — same global
    // snackbar pattern, dismissed from its own state.
    val knowledgeState by knowledgeViewModel.state.collectAsState()
    // ADR-6 SLICE 4: the governance feature's honest error channel
    // (approval resolution failures, standing-grant failures) — same global
    // snackbar pattern, dismissed from its own state.
    val governanceState by governanceViewModel.state.collectAsState()
    // ADR-6 SLICE 5: the providers feature's honest error channel (service
    // test/discovery failures, resource lifecycle errors) — same global
    // snackbar pattern, dismissed from its own state.
    val providersState by providersViewModel.state.collectAsState()
    // ADR-6 SLICE 6: the radar/decision/workflows features' honest error
    // channels — the same global snackbar surface, each dismissed from its
    // own source of truth.
    val radarState by radarViewModel.state.collectAsState()
    val decisionState by decisionViewModel.state.collectAsState()
    val workflowsState by workflowsViewModel.state.collectAsState()
    // ADR-6 SLICE 7: the agents + extensions features' honest error
    // channels — the same global snackbar surface, each dismissed from its
    // own source of truth. (The activity feature is read-only flows — no
    // error channel to surface.)
    val agentsState by agentsViewModel.state.collectAsState()
    val extensionsState by extensionsViewModel.state.collectAsState()
    // UI Design Closure (phase B): the projects feature's display state —
    // the HONEST current-project mirror (the real project row behind the
    // activeProjectId binding) that the TopBar subtitle and the Home work
    // center compose on.
    val projectsState by projectsViewModel.state.collectAsState()
    // PHASE 5 (P5-F4): a workspace switch held for an explicit decision — ONE
    // dialog serves the top-bar switcher and the Settings manager.
    val settingsState by settingsViewModel.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    if (extensionsState.terminalOpen) {
        com.example.presentation.ui.screens.extensions.McpTerminalDialog(
            log = extensionsState.terminalLog,
            busy = extensionsState.terminalBusy,
            approvalPrompt = extensionsState.terminalApproval?.prompt,
            card = extensionsState.terminalCard,
            cancelling = extensionsState.terminalCancelling,
            onRun = extensionsViewModel::runTerminalCommand,
            onApprove = extensionsViewModel::approveTerminalCommand,
            onReject = extensionsViewModel::rejectTerminalCommand,
            onDismiss = extensionsViewModel::closeTerminal,
            onCancelRun = extensionsViewModel::cancelTerminalRun
        )
    }
    val navController = rememberNavController()
    // STEP 1 (navigation back-stack semantics): the shell's single
    // navigation authority — implements the approved Back Navigation
    // Contract (back to the entry source with state restored, tabs
    // protected). Keyed on navController only: the coordinator holds NO
    // state of its own (the parent tab is probed live from the back
    // stack), so it needs nothing restored across recreation.
    val navCoordinator = remember(navController) {
        WorkspaceNavigationCoordinator(navController)
    }
    var createWorkspaceOpen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let { error ->
            snackbarHostState.showSnackbar(error)
            viewModel.clearErrorMessage()
        }
    }

    // ADR-6 SLICE 2: the studio feature's honest error channel (agent-mode
    // gating, session create/open failures, execution errors) — surfaced
    // with the same global snackbar, dismissed from its own state.
    // PHASE 3 (D-16, Wave 2): the studio feature's messages are resource-
    // keyed [UiText] — resolved at DISPLAY against the effective locale
    // (the VM never resolves; the snackbar reads the app context).
    val appContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(studioState.errorMessage) {
        studioState.errorMessage?.let { error ->
            snackbarHostState.showSnackbar(uiString(appContext, error))
            studioViewModel.dismissError()
        }
    }

    // ADR-6 SLICE 3: the knowledge feature's honest error channel — the
    // same global snackbar surface, its own source of truth.
    LaunchedEffect(knowledgeState.errorMessage) {
        knowledgeState.errorMessage?.let { error ->
            snackbarHostState.showSnackbar(error)
            knowledgeViewModel.clearErrorMessage()
        }
    }

    // ADR-6 SLICE 4: the governance feature's honest error channel — the
    // same global snackbar surface, its own source of truth.
    LaunchedEffect(governanceState.errorMessage) {
        governanceState.errorMessage?.let { error ->
            // PHASE 3 (closure wave): the channel is now the bilingual
            // UiText value — resolved at the display boundary.
            snackbarHostState.showSnackbar(uiString(appContext, error))
            governanceViewModel.clearErrorMessage()
        }
    }

    // ADR-6 SLICE 5: the providers feature's honest error channel — the
    // same global snackbar surface, its own source of truth.
    // PHASE 3 (R-L2 batch 2 → FINAL COMPLETION WAVE): the channel is now the
    // bilingual UiText value — the VM's own literals are Res keys and the
    // service-layer messages (EncryptedSecretStorageAdapter's durable
    // envelopes, the validators' connection tests, the control plane's
    // probe errors) flow through as Raw. uiString resolves BOTH: a Res
    // against the display locale, and an envelope-carrying Raw through the
    // decode seam; a plain legacy Raw renders verbatim (the codec's
    // collision guard decides, never the seam).
    LaunchedEffect(providersState.errorMessage) {
        providersState.errorMessage?.let { error ->
            snackbarHostState.showSnackbar(uiString(appContext, error))
            providersViewModel.clearErrorMessage()
        }
    }

    // ADR-6 SLICE 6: the radar feature's honest error channel (promotion
    // gate failures, audit/approval errors) — same global snackbar.
    LaunchedEffect(radarState.errorMessage) {
        radarState.errorMessage?.let { error ->
            snackbarHostState.showSnackbar(error)
            radarViewModel.clearErrorMessage()
        }
    }

    // ADR-6 SLICE 6: the decision feature's honest error channel — same
    // global snackbar.
    LaunchedEffect(decisionState.errorMessage) {
        decisionState.errorMessage?.let { error ->
            snackbarHostState.showSnackbar(error)
            decisionViewModel.clearErrorMessage()
        }
    }

    // ADR-6 SLICE 6: the workflows feature's honest error channel (save /
    // load / execution failures) — same global snackbar.
    LaunchedEffect(workflowsState.errorMessage) {
        workflowsState.errorMessage?.let { error ->
            // PHASE 3 (closure wave): the bilingual UiText value.
            snackbarHostState.showSnackbar(uiString(appContext, error))
            workflowsViewModel.clearErrorMessage()
        }
    }

    // ADR-6 SLICE 7: the agents feature's honest error channel (registry
    // unavailable, create failures) — same global snackbar.
    LaunchedEffect(agentsState.errorMessage) {
        agentsState.errorMessage?.let { error ->
            // PHASE 3 (closure wave): the bilingual UiText value.
            snackbarHostState.showSnackbar(uiString(appContext, error))
            agentsViewModel.clearErrorMessage()
        }
    }

    // ADR-6 SLICE 7: the extensions feature's honest error channel (skill
    // execution failures) — same global snackbar.
    LaunchedEffect(extensionsState.errorMessage) {
        extensionsState.errorMessage?.let { error ->
            snackbarHostState.showSnackbar(error)
            extensionsViewModel.clearErrorMessage()
        }
    }

    // ------------------------------------------------------------------
    // bootstrapFailureMessage was previously collected by MainViewModel
    // but NEVER rendered: a failed bootstrap still showed the fully-
    // scaffolded app, and every project-dependent action popped an error
    // snackbar. The app now refuses to pretend it is ready: a FAILED
    // bootstrap replaces the whole shell with an explicit failure surface
    // (phase + message + retry). A successful retry dismisses the gate via
    // the same bootstrapState flow that opened it.
    // ------------------------------------------------------------------
    if (state.bootstrapFailureMessage != null) {
        BootstrapFailureGate(
            phaseLabel = state.bootstrapPhase,
            message = state.bootstrapFailureMessage ?: "",
            onRetry = viewModel::retryBootstrap
        )
        return
    }

    val activeLlmCount = providersState.materializedResources.count {
        it.resourceType == com.example.domain.core.resource.ResourceType.LLM &&
            it.lifecycleState == ResourceLifecycleState.ENABLED
    }
    val activeResourceCount = providersState.materializedResources.count {
        it.lifecycleState == ResourceLifecycleState.ENABLED
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    // ------------------------------------------------------------------
    // STEP 2 (navigation modes, D-14): the persisted policy + the LIVE
    // width resolve the shell layout through ONE pure function
    // (resolveShellLayout) — the shell composable applies the output and
    // owns no mode logic of its own:
    //
    //   - BOTTOM: the shared bottom bar in every width (no side bar).
    //   - SIDE: the collapsible primary side bar (icon-only on compact
    //     widths — D-14's small-screens adaptation) + the optional
    //     secondary panel from 600dp when enabled AND the PHASE 4 space
    //     rule holds (C = W − P − S ≥ M).
    //   - ADAPTIVE (the default — identical to the pre-Step-2 shell):
    //     bottom bar <600dp, side bar from 600dp, + the optional
    //     secondary panel from 840dp when enabled AND the space rule
    //     holds (the rail's 80dp keeps it satisfied at every expanded
    //     width).
    //
    // THE BACK-STACK GUARANTEE (Step 1's contract, untouched): the
    // layout output is CHROME PLACEMENT ONLY. The single NavController,
    // the single WorkspaceNavigationCoordinator and the NavHost live at
    // a STABLE position in the tree (inside the content Box below) —
    // switching modes, collapsing bars or resizing the window only adds
    // or removes SIBLINGS around that Box. The NavHost's composition is
    // never disposed by a mode switch, so the current destination, its
    // saved state, every activity-scoped ViewModel and the whole back
    // stack survive every switch (the Step 2 acceptance matrix pins
    // this in NavigationModesTest).
    // ------------------------------------------------------------------
    // PHASE 4 (workspace geometry, §4): the layout input is W — the
    // shell's ACTUAL available width measured from the REAL layout
    // constraints (BoxWithConstraints), never from
    // LocalConfiguration.screenWidthDp as the sole content-space proxy.
    // The width class AND the Phase 4 space rule (C = W - P - S >= M)
    // both resolve from THIS measurement, so split screens, freeform
    // windows and harnesses that give the shell narrower constraints
    // than the window's theoretical width decide with the space the
    // shell actually HAS. The width-relevant insets stay downstream of
    // this measurement: statusBars is consumed on the Scaffold below and
    // each bar owns its own insets — the chrome panels' Row then lays
    // out inside the width this scope reports. The dead widthClass/
    // isCompact mirrors went with the old measurement: this composable
    // reads NOTHING but the resolver's output below (one decision
    // source — Phase 4 §4's «مصدر قرار واحد واضح»).
    // ------------------------------------------------------------------
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // W as integer dp, floored — a fractional dp tail belongs to the
        // content, never to the chrome's decision.
        val shellAvailableWidthDp = maxWidth.value.toInt()

        // ------------------------------------------------------------------
        // PHASE 4 RESPONSIVE WORKSPACE — the TRANSIENT shell UI state
        // (the mission's §2: the momentary open/close/hidden states are UI
        // state, NEVER DataStore keys; the persisted policy stays exactly
        // the five-key NavigationSettings):
        //   - primarySidebarHidden: the user's full-HIDE request for the
        //     docked primary sidebar (zero reserved width; the TopBar menu
        //     button re-opens the navigation as the drawer overlay). The
        //     stored collapse preference is NEVER touched by it.
        //   - secondaryHiddenByUser: the same transient hide for the docked
        //     secondary panel (its stored enable/collapse preferences are
        //     independent of it — §2.2/§2.3).
        //   - drawerOpen / secondaryOverlayOpen: the OVERLAY layers' open
        //     flags (rememberSaveable — they survive rotation/recreation
        //     and reset on process death, the documented ephemeral class).
        // All four reset coherently below (LaunchedEffect) when the layout
        // stops supporting them — never a stale layer over a re-shelled
        // composition.
        // ------------------------------------------------------------------
        var primarySidebarHidden by rememberSaveable { mutableStateOf(false) }
        var secondaryHiddenByUser by rememberSaveable { mutableStateOf(false) }
        var drawerOpen by rememberSaveable { mutableStateOf(false) }
        var secondaryOverlayOpen by rememberSaveable { mutableStateOf(false) }

        val shellLayout = resolveShellLayout(
            navigationSettings,
            shellAvailableWidthDp,
            ShellUserRequests(
                primaryHidden = primarySidebarHidden,
                secondaryHidden = secondaryHiddenByUser
            )
        )

        // A docked primary form exists at THIS width (>=600dp) — the
        // drawer's dock affordance is honest exactly there; below it the
        // compact drawer IS the presentation and no dock promise is
        // offered (D-14 §0.2's "inapplicable options are never shown").
        val primaryDockableAtThisWidth = shellAvailableWidthDp >= 600

        // THE RESTORE HYPOTHETICAL (pure — one decision source): would the
        // secondary panel dock at THIS width if the user's transient hide
        // were released? Drives the TopBar recall button's honest behavior:
        // restore DOCKED where docking is possible, open the OVERLAY layer
        // where the space rule (or the width policy) says it is not.
        val secondaryWouldDockIfRestored = resolveShellLayout(
            navigationSettings,
            shellAvailableWidthDp,
            ShellUserRequests(primaryHidden = primarySidebarHidden, secondaryHidden = false)
        ).secondaryPanelDocked

        // PHASE 4 RESPONSIVE (§7.5): whether ANY overlay layer (the drawer
        // or the secondary overlay) is currently open — drives the
        // Scaffold-content back interceptor below (see its
        // registration-order note).
        val anyOverlayLayerOpen = secondaryOverlayOpen || drawerOpen

        // The Bottom Navigation "Lock Taskbar" runtime state (D-14 mode 1):
        // EPHEMERAL by design (rememberSaveable — survives rotation, resets
        // on app restart); only meaningful when the mode is BOTTOM and the
        // bar is UNLOCKED. A locked bar is pinned by definition.
        var bottomBarHidden by rememberSaveable { mutableStateOf(false) }

        // ------------------------------------------------------------------
        // IME / INSETS (Chat Workspace Task 1 §4A + user round 3):
        // ONE clear inset chain, no accumulation:
        //   - statusBars: consumed once at the Scaffold modifier (below);
        //   - navigationBars: owned by the bottom NavigationBar itself;
        //   - ime: owned ONLY by the chat composer (the single element that
        //     must hug the keyboard).
        // While the IME is visible the bottom NavigationBar yields its region
        // to the keyboard and the content insets are consumed for descendants
        // so the composer's imePadding lands EXACTLY at the keyboard's top
        // edge — no double padding, no keyboard-sized blank after send.
        //
        // USER ROUND 3 (the keyboard-sized blank on a DocumentsUI-less ROM):
        // the Scaffold's contentWindowInsets is now PINNED TO ZERO. It
        // previously defaulted to systemBars, which meant the moment the
        // bottom bar slot went empty (the keyboard-open state) the Scaffold
        // silently injected a ROM-controlled systemBars.bottom into the
        // content's innerPadding — and on ROMs that inflate systemBars while
        // the IME is visible (or resize the window adjustResize-style AND
        // report inflated bars), that injected value double-booked the
        // keyboard region: the composer padded by ime while the content ALSO
        // lost the same strip — the persistent blank the user reported. With
        // the pin, the bottom chain contains EXACTLY two contributors: the
        // bar's own height (bar visible) or zero (bar yielded) — both ours,
        // both consumed downstream before the composer's single imePadding.
        // Portrait and landscape share the math (insets are edge-based, not
        // orientation-based).
        //
        // GAP CLOSURE (§4A-refine — the persistent strip above the keyboard):
        // the bar's disappearance is gated on the ANIMATED inset values, not on
        // a binary "ime arrived" flip. The bar stays until the keyboard has
        // actually COVERED the bar's own navigation-bar region (the IME window
        // draws over it, so the swap is invisible) and returns as soon as the
        // region is uncovered again. A binary flip double-books the region for
        // a visible window — bar height + ime padding on the same strip —
        // which is exactly the blank gap that kept coming back above the
        // keyboard on every open.
        // ------------------------------------------------------------------
        val density = LocalDensity.current
        val imeBottomPx = WindowInsets.ime.getBottom(density)
        val navigationBarBottomPx = WindowInsets.navigationBars.getBottom(density)
        // STEP 2: the IME gate's first argument generalizes from "is compact"
        // to "the resolved layout wants the bottom presentation" — for the
        // default ADAPTIVE policy that is exactly the old compact check, so
        // the §4A-refine inset behavior is byte-for-byte the same for every
        // pre-existing user; BOTTOM mode reuses the SAME shared gate (no
        // second copy of the mechanism).
        val imeGateAllowsBar = shouldShowBottomNavigationBar(
            isCompact = shellLayout.presentation == ShellPresentation.BOTTOM_BAR,
            imeBottomPx = imeBottomPx,
            navigationBarBottomPx = navigationBarBottomPx
        )
        // ------------------------------------------------------------------
        // FINAL STABILIZATION (A1) — Lock Taskbar is a BOTTOM-mode setting:
        // the shell boundary applies it as an EXPLICIT EFFECTIVE SETTING so
        // the shared bar's hide/recall mechanism can never leak across
        // modes. Only BOTTOM mode can ever run UNLOCKED. The compact bottom
        // presentation of ADAPTIVE is a responsive presentation of the
        // Adaptive policy — pinned by definition: it must not inherit
        // Bottom's hide affordance or Bottom's hidden state (the user's
        // ephemeral hidden flag stays gated to Bottom below). In SIDE mode
        // the setting is inapplicable (no bottom bar is composed at all).
        // The STORED preference is NEVER rewritten by this rule — it simply
        // re-applies the moment the user returns to Bottom Navigation
        // (NavigationModesTest pins the round trip). One shared component,
        // no duplicated bottom-bar implementation (D-14's rule).
        // ------------------------------------------------------------------
        val bottomBarUnlockedEffective = navigationSettings.mode == NavigationMode.BOTTOM &&
            !navigationSettings.lockTaskbar
        val bottomBarHiddenByUser = bottomBarUnlockedEffective && bottomBarHidden

        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars),
            // STAGE 7 (user round 3): PINNED TO ZERO — see the inset-chain note
            // above. The bar slot's presence/absence is now the ONLY source of
            // the content's bottom padding; no ROM-controlled fallback sneaks
            // into the chain when the bar yields to the keyboard.
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                // PHASE 6 (§5.3 — P6-R03): the Studio route renders its OWN
                // unified header inside the conversation surface (shell
                // facts handed DOWN as StudioShellContext), so the shell's
                // WorkspaceTopBar is NOT composed there — the two-full-bars
                // stacking above the conversation ends. Every other route
                // keeps the standard top bar untouched.
                if (currentRoute != WorkspaceRoutes.STUDIO) {
                WorkspaceTopBar(
                    // UI Design Closure (D-02): the HONEST hierarchy — the
                    // workspace name as the title, the REAL active project (the
                    // projects feature's binding mirror) as the subtitle. Never
                    // workspace data relabeled as a project.
                    workspaceName = activeWorkspace?.name
                        ?: stringResource(com.example.R.string.topbar_workspace_fallback),
                    projectSubtitle = projectsState.currentProject?.name
                        ?.let { stringResource(com.example.R.string.topbar_project_subtitle, it) }
                        ?: stringResource(com.example.R.string.topbar_no_project),
                    activeLlmCount = activeLlmCount,
                    activeResourceCount = activeResourceCount,
                    allWorkspaces = allWorkspaces.map { it.name to it.id },
                    activeWorkspaceId = activeWorkspace?.id,
                    onSwitchWorkspace = settingsViewModel::switchWorkspace,
                    onCreateWorkspace = { createWorkspaceOpen = true },
                    // STEP 1: settings is a SECONDARY destination — pushed on
                    // top of whatever screen opened it, so back returns to
                    // THAT screen (its previous behavior popped to home from
                    // every context — journeys J11).
                    onOpenSettings = { navCoordinator.navigateToSecondary(WorkspaceRoutes.SETTINGS) },
                    // PHASE 4 RESPONSIVE (§2.1): the persistent drawer recall
                    // — composed exactly when the primary navigation renders
                    // in the drawer family (compact SIDE widths or the
                    // transient hidden state): «يجب أن يستطيع المستخدم
                    // استدعاء الشريط المخفي من زر واضح ومتاح دائماً».
                    showNavDrawerRecall =
                        shellLayout.presentation == ShellPresentation.SIDE_BAR &&
                            shellLayout.primaryForm == PrimaryNavForm.DRAWER_OVERLAY,
                    onOpenNavDrawer = { drawerOpen = true },
                    // PHASE 4 RESPONSIVE (§2.2): the secondary panel's recall
                    // — composed exactly when the panel is enabled but not
                    // docked (space failure, width policy, or the transient
                    // hide): «يجب أن تستطيع المستخدم إخفاء اللوحة دون أن
                    // تبقى مساحة محجوزة لها» cuts both ways — a persistent
                    // recall when it is not visible.
                    showSecondaryPanelRecall = shellLayout.secondaryPanelOverlayAvailable,
                    onOpenSecondaryPanel = {
                        if (secondaryWouldDockIfRestored) {
                            // Restoring docks the panel back beside the
                            // workspace (the same stored preferences, the same
                            // stored form — the transient hide is simply
                            // released).
                            secondaryHiddenByUser = false
                        } else {
                            // The space rule (or the width policy) says the
                            // panel cannot dock at this width — open it as
                            // the END-side overlay layer instead (zero
                            // workspace width consumed; user-invoked only).
                            secondaryOverlayOpen = true
                        }
                    }
                )
                }
            },
            bottomBar = {
                // §4A-refine + STEP 2 + A1: the shared bottom bar renders
                // exactly when the resolved layout wants the bottom
                // presentation AND the IME gate says the bar's region is the
                // bar's (never while the keyboard covers it) AND the
                // unlocked user-hidden state is not active. The lock passed
                // here is the EFFECTIVE setting computed at this boundary:
                // BOTTOM's stored Lock Taskbar preference — pinned (locked)
                // in every other presentation, so Adaptive-compact never
                // inherits Bottom's hide affordance or hidden state. One
                // component for Bottom Navigation and Adaptive-compact —
                // D-14's no-duplication rule.
                if (imeGateAllowsBar) {
                    AppBottomNavigationBar(
                        destinations = topLevelDestinations,
                        currentRoute = currentRoute,
                        onNavigateToTopLevel = { navCoordinator.navigateToTopLevel(it) },
                        lockTaskbar = !bottomBarUnlockedEffective,
                        hiddenByUser = bottomBarHiddenByUser,
                        onHide = { bottomBarHidden = true },
                        onRecall = { bottomBarHidden = false },
                        labelFor = { labelRes -> stringResource(labelRes) }
                    )
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    // §4A: the consumed-insets recipe — descendants that pad by
                    // insets (the Studio composer's imePadding) deduct what this
                    // padding already applied, so the composer lands exactly at
                    // the keyboard's top edge instead of above
                    // (keyboard + navigation bar).
                    .consumeWindowInsets(innerPadding)
            ) {
                // STEP 2 (D-14 §0.3 RTL/LTR): the primary side bar is placed
                // FIRST in the Row — the START edge in BOTH reading directions
                // (right in RTL, left in LTR) through Compose Start/End
                // semantics; no physical Left/Right coordinate exists here. It
                // renders for the SIDE mode and the side presentation of
                // ADAPTIVE — never in BOTTOM (the resolver decides, this
                // composable only applies). Collapsing/expanding writes the
                // STORED preference through the settings lambda and never
                // touches the NavHost (the content Box below keeps its
                // composition and state).
                //
                // PHASE 4 RESPONSIVE (§2.1 — the three independent states): the
                // DOCKED forms (rail/expanded) render here; the third state
                // (HIDDEN — the transient [primarySidebarHidden] request, or
                // compact widths where the DRAWER replaces the old forced
                // 80dp rail) renders NOTHING here — the sidebar's width
                // goes to ZERO and the workspace reclaims it, with the
                // TopBar menu button as the persistent recall.
                if (
                    shellLayout.presentation == ShellPresentation.SIDE_BAR &&
                    (shellLayout.primaryForm == PrimaryNavForm.DOCKED_RAIL ||
                        shellLayout.primaryForm == PrimaryNavForm.DOCKED_EXPANDED)
                ) {
                    PrimarySideBar(
                        destinations = topLevelDestinations,
                        currentRoute = currentRoute,
                        collapsed = shellLayout.primarySidebarCollapsed,
                        // A2: the resolver says whether the collapse control is
                        // actionable in THIS layout (SIDE <600dp forces the
                        // icon-only form; Adaptive's side presentation is
                        // always the rail). When it is not, the control renders
                        // DISABLED with honest compact-presentation semantics
                        // and never writes the stored preference — an expand
                        // action that cannot expand is a lie, not a feature.
                        collapseControlEnabled = shellLayout.primarySidebarCollapseControlEnabled,
                        onToggleCollapsed = {
                            // Toggle against the STORED preference (not the
                            // width-forced effective state) so a compact-width
                            // toggle still records the user's intent.
                            onNavigationSettingsChange(
                                navigationSettings.copy(
                                    primarySidebarCollapsed = !navigationSettings.primarySidebarCollapsed
                                )
                            )
                        },
                        // PHASE 4 RESPONSIVE: the full-HIDE affordance — the
                        // transient request, never a preference write. The
                        // bar stops reserving ANY width; the TopBar menu
                        // button re-opens the navigation as the drawer.
                        onHide = { primarySidebarHidden = true },
                        onNavigateToTopLevel = { navCoordinator.navigateToTopLevel(it) },
                        labelFor = { labelRes -> stringResource(labelRes) }
                    )
                }
                Box(modifier = Modifier.weight(1f)) {
                    Column(modifier = Modifier.fillMaxSize()) {
                    // ADR-6 SLICE 8 (D-13): the shell's own diagnostic-banner
                    // block was REMOVED — its UiState channel had no writer
                    // since the slice-2 extraction (a rendering surface that
                    // could never render anything). The FEATURE banners below
                    // are the real surfaces (each with its own writer + own
                    // dismiss); the shell keeps only the global error snackbar.

                    // ADR-6 SLICE 2: the STUDIO feature's own diagnostic banner
                    // (execution degradation, durable-turn persistence failures,
                    // cancel notices) — same global surface, own state + own
                    // dismiss (no shared mutable UiState between the VMs).
                    studioState.diagnosticBanner?.let { banner ->
                        DismissibleInfoBanner(
                            message = uiString(banner),
                            isDegraded = studioState.isDegraded,
                            onDismiss = { studioViewModel.dismissBanner() }
                        )
                    }

                    // ADR-6 SLICE 5: the PROVIDERS feature's own diagnostic
                    // banner (connection-test results, validation outcomes) —
                    // same global surface, own state + own dismiss.
                    // PHASE 3 (FINAL COMPLETION WAVE): the banner is the
                    // bilingual UiText value (VM Res keys + Raw service
                    // envelopes) — resolved at display.
                    providersState.diagnosticBanner?.let { banner ->
                        DismissibleInfoBanner(
                            message = uiString(banner),
                            isDegraded = false,
                            onDismiss = { providersViewModel.dismissDiagnosticBanner() }
                        )
                    }

                    WorkspaceNavHost(
                        navController = navController,
                        navCoordinator = navCoordinator,
                        viewModel = viewModel,
                        tasksViewModel = tasksViewModel,
                        filesViewModel = filesViewModel,
                        settingsViewModel = settingsViewModel,
                        studioViewModel = studioViewModel,
                        chatCapabilitiesViewModel = chatCapabilitiesViewModel,
                        sessionsViewModel = sessionsViewModel,
                        knowledgeViewModel = knowledgeViewModel,
                        governanceViewModel = governanceViewModel,
                        providersViewModel = providersViewModel,
                        radarViewModel = radarViewModel,
                        decisionViewModel = decisionViewModel,
                        workflowsViewModel = workflowsViewModel,
                        agentsViewModel = agentsViewModel,
                        extensionsViewModel = extensionsViewModel,
                        activityViewModel = activityViewModel,
                        // UI Design Closure (phase B): the projects feature VM —
                        // the HOME work center + PROJECTS screen compose on it.
                        projectsViewModel = projectsViewModel,
                        systemHealthViewModel = systemHealthViewModel,
                        // STAGE 7: the budget observatory + app-lock settings +
                        // the theme policy.
                        budgetViewModel = budgetViewModel,
                        appLockSettingsViewModel = appLockSettingsViewModel,
                        themeMode = themeMode,
                        onThemeMode = onThemeMode,
                        screenshotProtection = screenshotProtection,
                        onScreenshotProtection = onScreenshotProtection,
                        // D-FIW-8: the execution center's per-taskId VM factory.
                        executionDetailViewModelFactory = executionDetailViewModelFactory,
                        artifactsViewModelFactory = artifactsViewModelFactory,
                        // STEP 2: the navigation policy — threaded to the
                        // Settings surface (value + lambda, the theme pattern).
                        navigationSettings = navigationSettings,
                        onNavigationSettingsChange = onNavigationSettingsChange,
                        // PHASE 3 (D-16/OD-05): the language policy — threaded to
                        // the Settings surface (value + lambda, the theme pattern).
                        appLanguagePreference = appLanguagePreference,
                        onAppLanguagePreference = onAppLanguagePreference,
                        // PHASE 6 (§5.3): the shell facts for the unified
                        // studio header — the same switcher/recalls/status
                        // the top bar carries on every other route, handed
                        // down as value+lambda (one implementation, two
                        // hosts). Built HERE where the shell facts live.
                        studioShell = com.example.presentation.ui.components.StudioShellContext(
                            workspaceName = activeWorkspace?.name
                                ?: stringResource(com.example.R.string.topbar_workspace_fallback),
                            activeWorkspaceId = activeWorkspace?.id,
                            projectName = projectsState.currentProject?.name,
                            allWorkspaces = allWorkspaces.map { it.name to it.id },
                            activeLlmCount = activeLlmCount,
                            activeResourceCount = activeResourceCount,
                            showNavDrawerRecall =
                                shellLayout.presentation == ShellPresentation.SIDE_BAR &&
                                    shellLayout.primaryForm == PrimaryNavForm.DRAWER_OVERLAY,
                            showSecondaryPanelRecall = shellLayout.secondaryPanelOverlayAvailable,
                            onSwitchWorkspace = settingsViewModel::switchWorkspace,
                            onCreateWorkspace = { createWorkspaceOpen = true },
                            onOpenSettings = {
                                navCoordinator.navigateToSecondary(WorkspaceRoutes.SETTINGS)
                            },
                            onOpenNavDrawer = { drawerOpen = true },
                            onOpenTerminal = { extensionsViewModel.openTerminal() },
                            onOpenSecondaryPanel = {
                                if (secondaryWouldDockIfRestored) {
                                    secondaryHiddenByUser = false
                                } else {
                                    secondaryOverlayOpen = true
                                }
                            }
                        ),
                        // PHASE 6 (§6.3): the Budget scope strip's workspace fact.
                        activeWorkspaceName = activeWorkspace?.name
                            ?: stringResource(com.example.R.string.topbar_workspace_fallback),
                        modifier = Modifier.weight(1f)
                    )
                    }
                }

                // ------------------------------------------------------------------
                // STEP 2 (D-14): the OPTIONAL secondary panel — placed LAST in
                // the Row: the END edge in BOTH reading directions (left in
                // RTL, right in LTR) through Start/End semantics, mirroring
                // the primary bar at Start. Renders only when the resolver
                // says the layout supports it (SIDE mode ≥600dp, ADAPTIVE
                // ≥840dp) AND the stored enable preference is on AND the
                // PHASE 4 space rule holds AND the user's transient hide is
                // not standing. The panel is a CONTEXTUAL surface (current
                // destination / workspace / project + pinned tools) — never a
                // navigation system: it has no navigation affordances, and
                // its independent collapse never touches the NavHost's
                // composition (layout sibling).
                //
                // PHASE 4 RESPONSIVE (§2.2): when it cannot dock (space rule,
                // width policy, or the transient hide) the panel is NOT
                // composed here at all — its width returns to the workspace
                // and the TopBar recall button re-offers it (docked where
                // docking is possible, else as the END-side OVERLAY layer —
                // user-invoked only, composed below).
                // ------------------------------------------------------------------
                if (shellLayout.secondaryPanelDocked) {
                    SecondaryPanel(
                        collapsed = navigationSettings.secondaryPanelCollapsed,
                        onToggleCollapsed = {
                            onNavigationSettingsChange(
                                navigationSettings.copy(
                                    secondaryPanelCollapsed = !navigationSettings.secondaryPanelCollapsed
                                )
                            )
                        },
                        // PHASE 4 RESPONSIVE: the full-HIDE affordance — the
                        // transient request, never a preference write (the
                        // stored enable/collapse preferences are untouched;
                        // §2.2/§2.3 independence).
                        onHide = { secondaryHiddenByUser = true },
                        currentDestinationLabel = stringResource(destinationLabelRes(currentRoute)),
                        workspaceName = activeWorkspace?.name
                            ?: stringResource(com.example.R.string.topbar_workspace_fallback),
                        projectName = projectsState.currentProject?.name
                    )
                }

                // PHASE 4 RESPONSIVE (§7.5): the overlay layers' BACK
                // INTERCEPTOR — composed AFTER the Row that hosts the
                // NavHost, inside the Scaffold's SAME content
                // subcomposition, so its back callback registers AFTER the
                // NavHost's PredictiveBackHandler and outranks it while a
                // layer is open (the full-shell layers themselves stay
                // siblings of the Scaffold below — zero content width is
                // consumed by this interceptor; it renders nothing).
                OverlayLayersBackInterceptor(
                    enabled = anyOverlayLayerOpen,
                    onCloseTopmostLayer = {
                        when {
                            secondaryOverlayOpen -> secondaryOverlayOpen = false
                            drawerOpen -> drawerOpen = false
                        }
                    }
                )
            }
        }

        // ------------------------------------------------------------------
        // PHASE 4 RESPONSIVE — the coherent-state resets: a layer the
        // re-shelled layout no longer supports never lingers as a stale
        // overlay (e.g. a drawer left open across a mode switch to Bottom,
        // or a secondary overlay left open after the panel re-docked on a
        // width change). Pure state hygiene — no navigation, no screen
        // state, no preference is touched.
        // ------------------------------------------------------------------
        LaunchedEffect(shellLayout.presentation) {
            if (shellLayout.presentation != ShellPresentation.SIDE_BAR) {
                drawerOpen = false
                secondaryOverlayOpen = false
            }
        }
        LaunchedEffect(shellLayout.secondaryPanelDocked, shellLayout.primaryForm) {
            if (shellLayout.secondaryPanelDocked) {
                // The panel re-docked (width returned) — the overlay form is
                // redundant: close it (the docked panel IS the panel).
                secondaryOverlayOpen = false
            }
            if (shellLayout.primaryForm != PrimaryNavForm.DRAWER_OVERLAY) {
                drawerOpen = false
            }
        }

        // ------------------------------------------------------------------
        // PHASE 4 RESPONSIVE — the OVERLAY LAYERS themselves (§2.1/§2.2):
        // composed only in the layouts that support them; both layers sit
        // ABOVE the Scaffold as its siblings inside this BoxWithConstraints
        // — never inside the content Row, so opening them can NEVER
        // re-measure, re-compose or dispose the NavHost's content (the
        // Step 1 back-stack guarantee, extended to the overlay layers).
        // ------------------------------------------------------------------
        if (shellLayout.presentation == ShellPresentation.SIDE_BAR) {
            // The START-side navigation drawer: the primary navigation's
            // overlay form (compact SIDE widths + the hidden state's
            // recall). Selecting a destination routes through the SAME
            // single coordinator AND closes the drawer (§2.1: «يؤدي اختيار
            // وجهة إلى إغلاق القائمة الجانبية تلقائياً في وضع Drawer»);
            // docking re-anchors the docked sidebar (clearing the transient
            // hidden request — never a preference write).
            if (shellLayout.primaryForm == PrimaryNavForm.DRAWER_OVERLAY) {
                PrimaryNavDrawerOverlay(
                    visible = drawerOpen,
                    drawerWidthDp = ShellGeometry.primaryDrawerWidthDp(shellAvailableWidthDp),
                    destinations = topLevelDestinations,
                    currentRoute = currentRoute,
                    onNavigateToTopLevel = { route ->
                        navCoordinator.navigateToTopLevel(route)
                        drawerOpen = false
                    },
                    onDock = {
                        primarySidebarHidden = false
                        drawerOpen = false
                    },
                    onDismiss = { drawerOpen = false },
                    labelFor = { labelRes -> stringResource(labelRes) },
                    canDock = primaryDockableAtThisWidth
                )
            }

            // The END-side secondary panel overlay: the user-invoked layer
            // for the panel that cannot dock at this width. It wraps the
            // SAME SecondaryPanel component (one panel, never a second
            // implementation) with the proportional overlay width; its
            // collapse toggle keeps writing the SAME stored preference;
            // closing the layer never touches any state but its own open
            // flag.
            if (shellLayout.secondaryPanelOverlayAvailable) {
                SecondaryPanelOverlay(
                    visible = secondaryOverlayOpen,
                    overlayWidthDp = ShellGeometry.secondaryOverlayWidthDp(shellAvailableWidthDp),
                    onDismiss = { secondaryOverlayOpen = false }
                ) {
                    SecondaryPanel(
                        collapsed = navigationSettings.secondaryPanelCollapsed,
                        onToggleCollapsed = {
                            onNavigationSettingsChange(
                                navigationSettings.copy(
                                    secondaryPanelCollapsed = !navigationSettings.secondaryPanelCollapsed
                                )
                            )
                        },
                        // The overlay form has its own close affordance — a
                        // second hide button would be a duplicate control.
                        hideControlEnabled = false,
                        currentDestinationLabel = stringResource(destinationLabelRes(currentRoute)),
                        workspaceName = activeWorkspace?.name
                            ?: stringResource(com.example.R.string.topbar_workspace_fallback),
                        projectName = projectsState.currentProject?.name,
                        width = ShellGeometry.secondaryOverlayWidthDp(shellAvailableWidthDp).dp,
                        panelTag = "secondary_panel_in_overlay"
                    )
                }
            }
        }

        settingsState.pendingWorkspaceSwitch?.let { pending ->
            com.example.presentation.ui.components.WorkspaceSwitchConfirmDialog(
                pending = pending,
                currentWorkspaceName = activeWorkspace?.name,
                onConfirm = { settingsViewModel.confirmPendingSwitch() },
                onCancel = { settingsViewModel.cancelPendingSwitch() }
            )
        }
        if (createWorkspaceOpen) {
            CreateWorkspaceDialog(
                onConfirm = { name, description ->
                    settingsViewModel.createWorkspace(name, description)
                    createWorkspaceOpen = false
                },
                onDismiss = { createWorkspaceOpen = false }
            )
        }
    }
}

/**
 * GAP-23 (Design Closure 2026) — full-screen honest bootstrap-failure gate.
 * Rendered INSTEAD OF the app shell when the startup state machine ended in
 * `Failed`: the phase label, the machine-readable failure message (with its
 * actionable guidance), and an idempotent retry. No navigation, no
 * workspace switcher — the app does not offer functionality its substrate
 * could not guarantee. (Phase 3 / D-16: the gate's own chrome reads from
 * strings_phase3 — the failure MESSAGE itself stays with its owning
 * bootstrap state machine until its wave.)
 */
@Composable
private fun BootstrapFailureGate(
    phaseLabel: String,
    message: String,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("bootstrap_failure_gate")
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Default.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(56.dp)
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = stringResource(com.example.R.string.shell_bootstrap_failed),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.error
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(com.example.R.string.shell_bootstrap_phase, phaseLabel),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(28.dp))
        Button(
            onClick = onRetry,
            modifier = Modifier.testTag("btn_retry_bootstrap")
        ) {
            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(com.example.R.string.shell_bootstrap_retry))
        }
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedButton(onClick = onRetry) {
            Text(stringResource(com.example.R.string.shell_bootstrap_restart_hint))
        }
    }
}

@Composable
private fun WorkspaceNavHost(
    navController: NavHostController,
    // STEP 1: the single navigation authority — every screen-driven
    // navigation intent below routes through it (no direct
    // navController.navigate calls remain in this file).
    navCoordinator: WorkspaceNavigationCoordinator,
    viewModel: MainViewModel,
    tasksViewModel: com.example.presentation.viewmodel.TasksViewModel? = null,
    filesViewModel: com.example.presentation.viewmodel.FilesViewModel,
    settingsViewModel: com.example.presentation.viewmodel.SettingsViewModel,
    studioViewModel: com.example.presentation.viewmodel.StudioViewModel,
    // CHAT CAPABILITIES (Task 2): the chat feature's capability layer VM.
    chatCapabilitiesViewModel: com.example.presentation.viewmodel.ChatCapabilitiesViewModel,
    sessionsViewModel: com.example.presentation.viewmodel.SessionsViewModel,
    radarViewModel: com.example.presentation.viewmodel.RadarViewModel,
    decisionViewModel: com.example.presentation.viewmodel.DecisionViewModel,
    workflowsViewModel: com.example.presentation.viewmodel.WorkflowsViewModel,
    // ADR-6 slice 3: the knowledge feature VM — composed into the Knowledge /
    // Settings / Explorer destinations.
    knowledgeViewModel: com.example.presentation.viewmodel.KnowledgeViewModel,
    // ADR-6 slice 4: the governance feature VM — composed into the
    // Governance destination.
    governanceViewModel: com.example.presentation.viewmodel.GovernanceViewModel,
    // ADR-6 slice 5: the providers feature VM — composed into the Providers /
    // Dashboard / Studio / Explorer destinations (owner-VM reads).
    providersViewModel: com.example.presentation.viewmodel.ProvidersViewModel,
    // ADR-6 slice 7: the agents + extensions + activity feature VMs —
    // composed into the Studio / Tasks / Explorer (agents), Extensions
    // (extensions) and Activity (activity) destinations.
    agentsViewModel: com.example.presentation.viewmodel.AgentsViewModel,
    extensionsViewModel: com.example.presentation.viewmodel.ExtensionsViewModel,
    activityViewModel: com.example.presentation.viewmodel.ActivityViewModel,
    // UI Design Closure (phase B): the projects feature VM — the HOME
    // work center and the PROJECTS surface compose on it.
    projectsViewModel: com.example.presentation.viewmodel.ProjectsViewModel,
    // CLOSURE §11: the system-health feature VM — the HEALTH surface.
    systemHealthViewModel: com.example.presentation.viewmodel.SystemHealthViewModel? = null,
    // STAGE 7: the budget observatory VM (BUDGET surface) + the app-lock
    // settings VM (the SETTINGS privacy category's real controls) + the
    // theme policy — all optional-nullable, the systemHealth pattern.
    budgetViewModel: com.example.presentation.viewmodel.BudgetViewModel? = null,
    appLockSettingsViewModel: com.example.presentation.viewmodel.AppLockSettingsViewModel? = null,
    themeMode: com.example.domain.core.ui.ThemeMode = com.example.domain.core.ui.ThemeMode.SYSTEM,
    onThemeMode: (com.example.domain.core.ui.ThemeMode) -> Unit = {},
    // STAGE 7 (user round 3): the screenshot-protection policy pair.
    screenshotProtection: Boolean = true,
    onScreenshotProtection: (Boolean) -> Unit = {},
    /** D-FIW-8: the per-taskId execution-center VM factory provider. */
    executionDetailViewModelFactory: ((String) -> androidx.lifecycle.ViewModelProvider.Factory)? = null,
    /** PHASE 5 (P5-F3): the project Artifact Browser's VM factory provider. */
    artifactsViewModelFactory: ((String, Long) -> androidx.lifecycle.ViewModelProvider.Factory)? = null,
    /** STEP 2: the navigation policy (value + lambda — the theme pattern). */
    navigationSettings: com.example.domain.core.ui.NavigationSettings = com.example.domain.core.ui.NavigationSettings.DEFAULT,
    onNavigationSettingsChange: (com.example.domain.core.ui.NavigationSettings) -> Unit = {},
    /** PHASE 3 (D-16/OD-05): the language policy pair (the theme pattern). */
    appLanguagePreference: com.example.domain.core.ui.AppLanguagePreference =
        com.example.domain.core.ui.AppLanguagePreference.SYSTEM,
    onAppLanguagePreference: (com.example.domain.core.ui.AppLanguagePreference) -> Unit = {},
    /**
     * PHASE 6 (§5.3): the shell facts for the UNIFIED STUDIO HEADER — built
     * by the shell (the switcher's owner) and handed down as value+lambda;
     * the Studio route composes its own header (the shell top bar is not
     * composed there — P6-R03).
     */
    studioShell: com.example.presentation.ui.components.StudioShellContext? = null,
    /** PHASE 6 (§6.3): the active workspace's display name (the Budget scope strip). */
    activeWorkspaceName: String? = null,
    modifier: Modifier = Modifier
) {
    val navigate: (String) -> Unit = { route ->
        // STEP 1 (navigation back-stack semantics): screens pass routes
        // dynamically — some are TOP-LEVEL (Home's quick links to
        // «المزيد»/«المشاريع», the Explorer's studio rows), the rest are
        // secondary. The coordinator branches on the destination's own
        // taxonomy:
        //  - secondary  → PUSHED on top of the entry source, so back
        //                 returns to THAT screen with its state intact
        //                 (journeys J3–J8/J11 — previously every back
        //                 from a secondary dropped to home);
        //  - top-level  → tab-switch semantics, with the secondary chain
        //                 above the parent tab discarded UNSAVED first so
        //                 the saved tab segment can never resurrect a
        //                 secondary (the restoreState poisoning this
        //                 lambda's old popUpTo(start) worked around by
        //                 destroying the entry source — both contracts
        //                 now hold simultaneously).
        navCoordinator.navigate(route)
    }
    // PHASE 5 (P5-F3): the artifact-browser → Studio open handoff (transient).
    val pendingArtifactOpen = androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf<com.example.presentation.state.ChatArtifactRef?>(null)
    }
    NavHost(
        navController = navController,
        startDestination = WorkspaceRoutes.HOME,
        modifier = modifier
    ) {
        composable(WorkspaceRoutes.HOME) {
            // UI Design Closure (phase B — D-05): the real WORK CENTER. Every
            // displayed value is evidence-derived: the workspace + the REAL
            // active project (projects feature), the project-scoped session
            // registry (sessions feature), and the studio callbacks for
            // new/resumed sessions (owner-VM composition throughout).
            HomeScreen(
                workspaceName = viewModel.activeWorkspace.collectAsState().value?.name
                    ?: stringResource(com.example.R.string.topbar_workspace_fallback),
                currentProjectName = projectsViewModel.state.collectAsState().value.currentProject?.name,
                recentSessions = sessionsViewModel.state.collectAsState().value.sessions,
                onNewSession = {
                    // StateFlow.value is a plain read — usable in the
                    // non-composable click context.
                    studioViewModel.startNewSession(
                        agent = agentsViewModel.state.value.activeAgent
                    )
                    // STEP 1: the session was just mutated — switch to the
                    // STUDIO tab WITHOUT restoring its saved state (TN-02:
                    // the chat opens with the NEW session, never a restored
                    // old conversation). The tab switch itself still saves
                    // the current tab's state cleanly.
                    navCoordinator.navigateToTopLevelFresh(WorkspaceRoutes.STUDIO)
                },
                onOpenSession = { sessionId ->
                    studioViewModel.openSession(sessionId)
                    // STEP 1: same fresh-switch semantics — the opened
                    // session is the new studio state; no stale restore.
                    navCoordinator.navigateToTopLevelFresh(WorkspaceRoutes.STUDIO)
                },
                onNavigate = navigate,
                modifier = Modifier.fillMaxSize()
            )
        }
        composable(WorkspaceRoutes.STUDIO) {
            StudioScreen(
                viewModel = viewModel,
                studioViewModel = studioViewModel,
                // CHAT CAPABILITIES (Task 2): the capability layer VM — the
                // availability catalog, attachment drafts, and the governed
                // tool/skill/MCP/search/knowledge invocation state.
                chatCapabilitiesViewModel = chatCapabilitiesViewModel,
                sessionsViewModel = sessionsViewModel,
                // ADR-6 slice 5: the model picker + the connect-LLM gate read
                // the providers feature VM — the resource owner.
                providersViewModel = providersViewModel,
                // ADR-6 slice 7: the agent catalog (picker + builder +
                // delete) composes on the agents feature VM — its owner.
                agentsViewModel = agentsViewModel,
                // Chat Workspace Task 1: the honest current-project mirror
                // (D-02) — the compact chat header shows the project the
                // conversation is bound to.
                projectsViewModel = projectsViewModel,
                onNavigate = navigate,
                // ADR-6 slice 1: the autonomy mutation routes to the SETTINGS
                // feature ViewModel (authoritative service routing).
                onAutonomyPolicy = settingsViewModel::setAutonomyPolicy,
                // PHASE 5 (P5-F3): the browser's open request, consumed under
                // Studio's live context (see StudioScreen).
                pendingArtifactOpen = pendingArtifactOpen.value,
                onPendingArtifactConsumed = { pendingArtifactOpen.value = null },
                // PHASE 6 (§5.3): the shell facts for the unified studio
                // header — the SAME switcher mechanism/recalls/status the
                // top bar carries on every other route, handed down as
                // value+lambda (never a second switcher implementation).
                shell = studioShell,
                // §4A: NO route-level imePadding — the composer owns the
                // single IME inset source of this screen.
                modifier = Modifier.fillMaxSize()
            )
        }
        composable(WorkspaceRoutes.ACTIVITY) {
            UnifiedActivityFeedScreen(
                // ADR-6 slice 7: the unified feed composes on the activity
                // feature VM — its owner (per-execution trace binding + the
                // workspace-scoped audit window).
                viewModel = activityViewModel,
                onNavigate = navigate,
                modifier = Modifier.fillMaxSize()
            )
        }
        // UI Design Closure (phase B — D-01): the PROJECTS destination now
        // opens the REAL projects surface (the feature VM owns the project
        // lifecycle) — the regression this route opening the Tasks board is
        // pinned by NavigationShellTest (a silent revert fails the suite).
        composable(WorkspaceRoutes.PROJECTS) {
            ProjectsScreen(
                viewModel = projectsViewModel,
                // PHASE 5 (P5-F3): the Artifact Browser is entered from a
                // SPECIFIC project — the route carries that scope and the
                // service re-verifies it; back returns to this screen.
                onOpenArtifacts = { project ->
                    navCoordinator.navigateToSecondary(WorkspaceRoutes.artifacts(project.workspaceId, project.id))
                },
                modifier = Modifier.fillMaxSize()
            )
        }
        composable(WorkspaceRoutes.KNOWLEDGE) {
            KnowledgeScreen(
                knowledgeViewModel = knowledgeViewModel,
                modifier = Modifier.fillMaxSize()
            )
        }
        composable(WorkspaceRoutes.FILES) {
            FilesScreen(
                filesViewModel = filesViewModel,
                modifier = Modifier.fillMaxSize()
            )
        }
        composable(WorkspaceRoutes.MORE) {
            DashboardScreen(
                viewModel = viewModel,
                providersViewModel = providersViewModel,
                onNavigate = navigate,
                modifier = Modifier.fillMaxSize()
            )
        }
        composable(
            WorkspaceRoutes.PROVIDERS_PATTERN,
            arguments = listOf(
                navArgument("focusResourceId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { entry ->
            val focusResourceId = entry.arguments?.getString("focusResourceId")
            com.example.presentation.ui.screens.ProviderServiceManagerScreen(
                viewModel = providersViewModel,
                // PHASE 6 (§7.2 — P6-LINK): the Budget→Providers direction.
                focusResourceId = focusResourceId,
                // Providers→Budget: the resource card's «الاقتصاد والأسعار».
                onNavigate = navigate
            )
        }
        composable(WorkspaceRoutes.TASKS) {
            TasksScreen(
                // ADR-6 slice 7: the AGENT CATALOG (the step-agent assignment)
                // composes on the agents feature VM — its owner. The screen's
                // MainViewModel seam is GONE: every read now has an owner.
                agentsViewModel = agentsViewModel,
                tasksViewModel = tasksViewModel,
                // ADR-6 slice 6: the builder/library/resume surface composes
                // on the workflows feature VM — its owner.
                workflowsViewModel = workflowsViewModel,
                // D-FIW-8 (continuation round 2): the task board's rows open
                // the unified execution center with the row's REAL task id.
                onOpenExecutionDetail = { taskId ->
                    navigate(WorkspaceRoutes.executionDetail(taskId))
                },
                modifier = Modifier.fillMaxSize()
            )
        }
        composable(WorkspaceRoutes.DECISION) {
            DecisionScreen(
                // ADR-6 slice 6: the cockpit composes on the decision
                // feature VM — its owner.
                viewModel = decisionViewModel,
                modifier = Modifier.fillMaxSize()
            )
        }
        composable(WorkspaceRoutes.RADAR) {
            RadarScreen(
                // ADR-6 slice 6: the observatory composes on the radar
                // feature VM — its owner.
                viewModel = radarViewModel,
                modifier = Modifier.fillMaxSize()
            )
        }
        composable(WorkspaceRoutes.GOVERNANCE) {
            GovernanceScreen(
                viewModel = governanceViewModel,
                modifier = Modifier.fillMaxSize()
            )
        }
        composable(WorkspaceRoutes.HEALTH) {
            systemHealthViewModel?.let { healthVm ->
                com.example.presentation.ui.screens.health.SystemHealthScreen(
                    viewModel = healthVm,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        composable(WorkspaceRoutes.EXTENSIONS) {
            ExtensionsScreen(
                // ADR-6 slice 7: the extensions screen composes on the
                // extensions feature VM — its owner.
                viewModel = extensionsViewModel,
                modifier = Modifier.fillMaxSize()
            )
        }
        composable(WorkspaceRoutes.SETTINGS) {
            SettingsScreen(
                viewModel = viewModel,
                settingsViewModel = settingsViewModel,
                onNavigate = navigate,
                // ADR-6 slice 2: the SESSION policy (studio-owned) is passed
                // as value + mutation — the settings surface displays and
                // changes it without owning it (same pattern as the slice-1
                // autonomy delegation, direction reversed).
                sessionNetworkPolicy = studioViewModel.state.collectAsState().value.networkPolicy,
                onSessionNetworkPolicy = studioViewModel::setNetworkPolicy,
                // ADR-6 slice 3: the SEMANTIC ENGINE card — the readiness
                // flags and the provisioning mutation come from the
                // knowledge feature VM as value + lambda (same delegation).
                semanticModelReady = knowledgeViewModel.state.collectAsState().value.semanticModelReady,
                isProvisioningSemanticModel = knowledgeViewModel.state.collectAsState().value.isProvisioningSemanticModel,
                onProvisionSemanticModel = knowledgeViewModel::provisionLocalSemanticModel,
                // STAGE 7: the app-lock settings surface + the theme policy.
                appLockViewModel = appLockSettingsViewModel,
                themeMode = themeMode,
                onThemeMode = onThemeMode,
                // STAGE 7 (user round 3): the screenshot-protection policy.
                screenshotProtection = screenshotProtection,
                onScreenshotProtection = onScreenshotProtection,
                // STEP 2: the navigation settings (the modes category).
                navigationSettings = navigationSettings,
                onNavigationSettingsChange = onNavigationSettingsChange,
                // PHASE 3 (D-16/OD-05): the language policy — the REAL
                // three-option picker (the Activity owns the store AND the
                // controller; this surface reads and writes the policy only).
                appLanguagePreference = appLanguagePreference,
                onAppLanguagePreference = onAppLanguagePreference,
                modifier = Modifier.fillMaxSize()
            )
        }
        composable(
            WorkspaceRoutes.BUDGET_PATTERN,
            arguments = listOf(
                navArgument("tab") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("providerId") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("serviceId") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("resourceId") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("modelId") { type = NavType.StringType; nullable = true; defaultValue = null }
            )
        ) { entry ->
            budgetViewModel?.let { budgetVm ->
                // PHASE 6 (§7.2): the TYPED deep-link handoff — the parsed
                // arguments select the section/focus; every read re-verifies
                // its live scope (the route is never an authorization).
                com.example.presentation.ui.screens.budget.BudgetDeepLinkEffect(
                    viewModel = budgetVm,
                    tab = entry.arguments?.getString("tab")
                        ?.let { name ->
                            WorkspaceRoutes.BudgetTab.entries.firstOrNull {
                                it.name.equals(name, ignoreCase = true)
                            }
                        },
                    providerId = entry.arguments?.getString("providerId"),
                    serviceId = entry.arguments?.getString("serviceId"),
                    resourceId = entry.arguments?.getString("resourceId"),
                    modelId = entry.arguments?.getString("modelId")
                )
                com.example.presentation.ui.screens.budget.BudgetScreen(
                    viewModel = budgetVm,
                    // §6.3: the scope strip shows the workspace's real name.
                    workspaceName = activeWorkspaceName,
                    onNavigate = navigate,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        composable(WorkspaceRoutes.EXPLORER) {
            com.example.presentation.ui.screens.explorer.WorkspaceExplorerScreen(
                viewModel = viewModel,
                filesViewModel = filesViewModel,
                sessionsViewModel = sessionsViewModel,
                // ADR-6 slice 3: the knowledge row (doc count + semantic
                // readiness subtitle) reads the knowledge feature VM — its
                // owner (same pattern as the files/sessions rows).
                knowledgeViewModel = knowledgeViewModel,
                // ADR-6 slice 5: the models/resources rows read the providers
                // feature VM — their owner (same pattern).
                providersViewModel = providersViewModel,
                // ADR-6 slice 6: the plans row reads the workflows feature
                // VM — its owner (same pattern).
                workflowsViewModel = workflowsViewModel,
                // ADR-6 slice 7: the agents row + the tools row read the
                // agents + extensions feature VMs — their owners (same
                // pattern).
                agentsViewModel = agentsViewModel,
                extensionsViewModel = extensionsViewModel,
                onNavigate = navigate,
                modifier = Modifier.fillMaxSize()
            )
        }

        // ------------------------------------------------------------------
        // D-FIW-8 (continuation round 2) — THE UNIFIED EXECUTION CENTER
        // ROUTE: the graph's first (and only) path-argument destination.
        // Entry points that reach it with the execution's REAL task id:
        // the Tasks board rows, the chat surface's live-execution card and
        // the activity feed's trace section. The detail VM is created per
        // taskId (keyed in the ViewModelStore) through the container
        // factory — workspace-scoped, so another workspace's execution is
        // an honest not-found, never a leak.
        // ------------------------------------------------------------------
        // PHASE 5 (P5-F3, Contract V1.2 §10.6): the ONE secondary destination
        // Phase 5 adds — the project-scoped Artifact Browser. The route's
        // scope arguments are re-verified by the service on every request.
        composable(
            route = WorkspaceRoutes.ARTIFACTS_PATTERN,
            arguments = listOf(
                androidx.navigation.navArgument("workspaceId") { type = androidx.navigation.NavType.StringType },
                androidx.navigation.navArgument("projectId") { type = androidx.navigation.NavType.LongType }
            )
        ) { entry ->
            val workspaceId = entry.arguments?.getString("workspaceId")
            val projectId = entry.arguments?.getLong("projectId")
            if (workspaceId.isNullOrBlank() || projectId == null || projectId <= 0L || artifactsViewModelFactory == null) {
                com.example.presentation.ui.screens.artifacts.ArtifactsUnavailable(onBack = { navCoordinator.goBack() })
            } else {
                val artifactsViewModel: com.example.presentation.viewmodel.ArtifactsViewModel =
                    androidx.lifecycle.viewmodel.compose.viewModel(
                        key = "artifacts_${workspaceId}_$projectId",
                        factory = artifactsViewModelFactory(workspaceId, projectId)
                    )
                LaunchedEffect(workspaceId, projectId) {
                    artifactsViewModel.open(
                        com.example.domain.core.artifact.ProjectArtifactAccess(workspaceId, projectId)
                    )
                }
                val shellProjectsState = projectsViewModel.state.collectAsState().value
                val shellWorkspaceId = viewModel.activeWorkspace.collectAsState().value?.id
                com.example.presentation.ui.screens.artifacts.ArtifactsScreen(
                    viewModel = artifactsViewModel,
                    activeWorkspaceId = shellWorkspaceId,
                    activeProjectId = shellProjectsState.currentProject?.id?.takeIf { it > 0L },
                    owningProjectIsActive = shellWorkspaceId == workspaceId && shellProjectsState.currentProject?.id == projectId,
                    onSwitchToOwningProject = { projectsViewModel.openProject(projectId) },
                    onOpenInStudio = { ref ->
                        pendingArtifactOpen.value = ref
                        // Pushed ON TOP of the browser entry: back from Studio
                        // returns here (the Back Navigation Contract — the
                        // execution-detail precedent).
                        navCoordinator.openSessionFromSecondary(WorkspaceRoutes.STUDIO)
                    },
                    onBack = { navCoordinator.goBack() },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        composable(
            route = WorkspaceRoutes.EXECUTION_DETAIL_PATTERN,
            arguments = listOf(
                androidx.navigation.navArgument("taskId") {
                    type = androidx.navigation.NavType.StringType
                }
            )
        ) { entry ->
            val taskId = entry.arguments?.getString("taskId")
            if (taskId.isNullOrBlank() || executionDetailViewModelFactory == null) {
                // The defensive no-argument state (never a fabricated
                // execution) — the screen's own honest fallback.
                com.example.presentation.ui.screens.tasks.ExecutionDetailNotFound()
            } else {
                val detailViewModel: com.example.presentation.viewmodel.ExecutionDetailViewModel =
                    androidx.lifecycle.viewmodel.compose.viewModel(
                        key = "execution_detail_$taskId",
                        factory = executionDetailViewModelFactory(taskId)
                    )
                com.example.presentation.ui.screens.tasks.ExecutionDetailScreen(
                    viewModel = detailViewModel,
                    onOpenSession = { sessionId ->
                        studioViewModel.openSession(sessionId)
                        // STEP 1 + CORRECTION ROUND (Workstream B — J8/TN-06):
                        // opening a session from the execution center must
                        // NOT destroy the detail that opened it. The old
                        // `navigateToTopLevelFresh(STUDIO)` discard-first
                        // switch popped the whole secondary chain (this
                        // detail included), so back from the chat landed on
                        // home — an unapproved exception to the Back
                        // Navigation Contract. The coordinator now pushes
                        // the studio ON TOP of this detail entry: the
                        // session composes fresh around the opened id (the
                        // activity-scoped studio VM was just mutated), and
                        // back pops to THIS detail with its per-taskId
                        // state intact. The first tab switch afterwards
                        // discards the chain unsaved — no tab's saved state
                        // can resurrect the detail (rule b).
                        navCoordinator.openSessionFromSecondary(WorkspaceRoutes.STUDIO)
                    },
                    onBack = { navCoordinator.goBack() },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkspaceTopBar(
    /** The active WORKSPACE name (the hierarchy's root — the switcher target). */
    workspaceName: String,
    /** The REAL active project subtitle (from the projects feature — D-02). */
    projectSubtitle: String,
    activeLlmCount: Int,
    activeResourceCount: Int,
    allWorkspaces: List<Pair<String, String>>,
    activeWorkspaceId: String?,
    onSwitchWorkspace: (String) -> Unit,
    onCreateWorkspace: () -> Unit,
    onOpenSettings: () -> Unit,
    /** PHASE 4 RESPONSIVE: show the persistent drawer recall (menu button). */
    showNavDrawerRecall: Boolean = false,
    /** PHASE 4 RESPONSIVE: opens the navigation drawer overlay. */
    onOpenNavDrawer: () -> Unit = {},
    /** PHASE 4 RESPONSIVE: show the secondary panel's persistent recall. */
    showSecondaryPanelRecall: Boolean = false,
    /** PHASE 4 RESPONSIVE: re-offers the secondary panel (docked or overlay). */
    onOpenSecondaryPanel: () -> Unit = {}
) {
    TopAppBar(
        // PHASE 4 RESPONSIVE (§2.1): the persistent drawer recall — the
        // START-edge menu button, present exactly when the primary
        // navigation renders in the drawer family (compact SIDE widths or
        // the transient hidden state). A 48dp IconButton with an honest
        // content description; tapping opens the drawer overlay; it NEVER
        // hides itself while the navigation is undocked («يجب أن تبقى وسيلة
        // الاستدعاء متاحة في جميع الحالات التي يكون فيها الشريط مخفياً»).
        navigationIcon = {
            if (showNavDrawerRecall) {
                NavDrawerRecallButton(onOpen = onOpenNavDrawer)
            }
        },
        title = {
            // PHASE 6 (§5.3): the ONE switcher implementation moved to the
            // shared component (same tags, same items, same semantics) —
            // the Studio's unified header hosts the SAME mechanism, so no
            // second switcher implementation exists anywhere.
            com.example.presentation.ui.components.WorkspaceSwitcherMenu(
                allWorkspaces = allWorkspaces,
                activeWorkspaceId = activeWorkspaceId,
                onSwitchWorkspace = onSwitchWorkspace,
                onCreateWorkspace = onCreateWorkspace,
                anchor = {
                    com.example.presentation.ui.components.WorkspaceSwitcherTopBarAnchor(
                        workspaceName = workspaceName,
                        projectSubtitle = projectSubtitle
                    )
                }
            )
        },
        actions = {
            // PHASE 4 RESPONSIVE (§2.2): the secondary panel's persistent
            // recall — the END-edge button, present exactly when the panel
            // is enabled but not docked. Dock-restoring where the space
            // rule allows, overlay-opening where it does not — the honest
            // affordance either way, before the status chip.
            if (showSecondaryPanelRecall) {
                SecondaryPanelRecallButton(onOpen = onOpenSecondaryPanel)
            }
            StatusChip(
                label = if (activeLlmCount > 0) {
                    stringResource(com.example.R.string.topbar_active_intelligence, activeLlmCount)
                } else {
                    stringResource(com.example.R.string.topbar_no_active_intelligence)
                },
                isActive = activeLlmCount > 0,
                detail = stringResource(com.example.R.string.topbar_enabled_resources, activeResourceCount)
            )
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.testTag("btn_open_settings")
            ) {
                Icon(
                    Icons.Default.Settings,
                    contentDescription = stringResource(com.example.R.string.shell_settings_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        modifier = Modifier.testTag("main_top_bar")
    )
}

@Composable
private fun DismissibleInfoBanner(
    message: String,
    isDegraded: Boolean,
    onDismiss: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
            modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 0.dp, bottom = 0.dp)
        ) {
            Box(modifier = Modifier.weight(1f)) {
                DiagnosticBanner(
                    title = stringResource(com.example.R.string.shell_banner_title),
                    message = message,
                    isDegraded = isDegraded
                )
            }
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("btn_dismiss_banner")) {
                Text(stringResource(com.example.R.string.shell_banner_dismiss))
            }
        }
    }
}

/**
 * One bottom destination item — REMOVED in Step 2: the component moved
 * VERBATIM (same NavigationBarItem structure, same test tags) into the
 * shared shell component `AppBottomNavigationBar`, per D-14's
 * no-duplication rule (one bottom bar for Bottom Navigation and
 * Adaptive-compact, not a copy per mode).
 */

@Composable
private fun StatusChip(label: String, isActive: Boolean, detail: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isActive) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.15f)
        else MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(
                        color = if (isActive) MaterialTheme.colorScheme.tertiary
                        else MaterialTheme.colorScheme.outline,
                        shape = CircleShape
                    )
            )
            Spacer(modifier = Modifier.width(6.dp))
            Column(horizontalAlignment = Alignment.Start) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isActive) MaterialTheme.colorScheme.tertiary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CreateWorkspaceDialog(
    onConfirm: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(com.example.R.string.shell_create_workspace),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(com.example.R.string.shell_dialog_workspace_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("new_workspace_name")
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(com.example.R.string.shell_dialog_workspace_desc_label)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResource(com.example.R.string.shell_dialog_create_workspace_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim(), description.trim()) },
                enabled = name.isNotBlank()
            ) {
                Text(
                    text = stringResource(com.example.R.string.action_create),
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(com.example.R.string.action_cancel))
            }
        }
    )
}

/**
 * IME / INSETS (§4A-refine — the frame-perfect bottom-bar gate): decides
 * whether the compact bottom NavigationBar occupies its region, from the
 * LIVE (animated) inset values:
 *
 * STEP 2 semantics note: the first argument generalized from "is compact"
 * to "the resolved shell layout wants the bottom presentation" (Bottom
 * Navigation mode in every width, or Adaptive on compact widths). For the
 * default ADAPTIVE policy the two are identical — the §4A inset behavior
 * is byte-for-byte unchanged for every pre-existing user. The signature
 * (and the pure gate's unit tests) are untouched.
 *
 *  - keyboard fully closed ([imeBottomPx] == 0): the bar shows — regardless
 *    of the navigation-bar inset value (a zero inset on some devices must
 *    not hide a bar that still has its own layout height);
 *  - keyboard open and already covering the bar's navigation-bar region
 *    (ime >= navigationBars): the bar yields — the IME window draws over
 *    that exact region, so the swap is visually invisible and the
 *    composer's imePadding takes over precisely at the keyboard's edge;
 *  - keyboard animating IN (0 < ime < navigationBars): the bar STAYS until
 *    the keyboard visually covers it — a binary "ime arrived" gate would
 *    remove the bar while the keyboard is still sliding, double-booking
 *    the strip (bar height + ime padding) and painting the blank gap that
 *    kept returning above the keyboard on every open;
 *  - keyboard animating OUT (ime falling below navigationBars): the bar
 *    returns while the keyboard's shrinking tail still covers the region —
 *    no blank frame in either direction.
 *
 * Pure on purpose: unit-tested without composition (the invariant that
 * kills the gap lives here, not in the composable).
 */
internal fun shouldShowBottomNavigationBar(
    isCompact: Boolean,
    imeBottomPx: Int,
    navigationBarBottomPx: Int
): Boolean {
    if (!isCompact) return false
    if (imeBottomPx <= 0) return true
    return imeBottomPx < navigationBarBottomPx
}

/**
 * PHASE 4 RESPONSIVE (§7.5): the overlay layers' back interceptor — see
 * MainAppScreen's registration-order note. A dedicated composable (vs an
 * inline BackHandler at the shell's top level) because the callback must
 * register AFTER the NavHost's PredictiveBackHandler inside the Scaffold's
 * content subcomposition to outrank it on the back dispatcher's stack while
 * a layer is open. Renders nothing; holds no state.
 */
@Composable
private fun OverlayLayersBackInterceptor(
    enabled: Boolean,
    onCloseTopmostLayer: () -> Unit
) {
    BackHandler(enabled = enabled, onBack = onCloseTopmostLayer)
}
