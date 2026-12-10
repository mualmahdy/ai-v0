package com.example.presentation.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.domain.core.resource.ResourceLifecycleState
import com.example.domain.core.ui.NavigationMode
import com.example.domain.core.ui.NavigationSettings
import com.example.presentation.ui.components.DiagnosticBanner
import com.example.presentation.ui.navigation.WorkspaceNavigationCoordinator
import com.example.presentation.ui.navigation.WorkspaceRoutes
import com.example.presentation.ui.navigation.destinationLabelRes
import com.example.presentation.ui.navigation.navWidthClassForWidthDp
import com.example.presentation.ui.navigation.resolveShellLayout
import com.example.presentation.ui.navigation.ShellPresentation
import com.example.presentation.ui.navigation.topLevelDestinations
import com.example.presentation.ui.shell.AppBottomNavigationBar
import com.example.presentation.ui.shell.PrimarySideBar
import com.example.presentation.ui.shell.SecondaryPanel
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