package com.example.presentation

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.example.domain.core.ui.NavigationMode
import com.example.domain.core.ui.NavigationSettings
import com.example.presentation.di.ActivityViewModelFactory
import com.example.presentation.di.AgentsViewModelFactory
import com.example.presentation.di.AppContainer
import com.example.presentation.di.ChatCapabilitiesViewModelFactory
import com.example.presentation.di.DecisionViewModelFactory
import com.example.presentation.di.ExtensionsViewModelFactory
import com.example.presentation.di.FilesViewModelFactory
import com.example.presentation.di.GovernanceViewModelFactory
import com.example.presentation.di.KnowledgeViewModelFactory
import com.example.presentation.di.ExecutionDetailViewModelFactory
import com.example.presentation.di.MainViewModelFactory
import com.example.presentation.di.ProjectsViewModelFactory
import com.example.presentation.di.ProvidersViewModelFactory
import com.example.presentation.di.RadarViewModelFactory
import com.example.presentation.di.SessionsViewModelFactory
import com.example.presentation.di.SettingsViewModelFactory
import com.example.presentation.di.StudioViewModelFactory
import com.example.presentation.di.TasksViewModelFactory
import com.example.presentation.di.WorkflowsViewModelFactory
import com.example.presentation.ui.MainAppScreen
import com.example.presentation.viewmodel.ActivityViewModel
import com.example.presentation.viewmodel.AgentsViewModel
import com.example.presentation.viewmodel.ChatCapabilitiesViewModel
import com.example.presentation.viewmodel.DecisionViewModel
import com.example.presentation.viewmodel.ExtensionsViewModel
import com.example.presentation.viewmodel.FilesViewModel
import com.example.presentation.viewmodel.GovernanceViewModel
import com.example.presentation.viewmodel.KnowledgeViewModel
import com.example.presentation.viewmodel.MainViewModel
import com.example.presentation.viewmodel.ProjectsViewModel
import com.example.presentation.viewmodel.ProvidersViewModel
import com.example.presentation.viewmodel.RadarViewModel
import com.example.presentation.viewmodel.SessionsViewModel
import com.example.presentation.viewmodel.SettingsViewModel
import com.example.presentation.viewmodel.StudioSignal
import com.example.presentation.viewmodel.StudioViewModel
import com.example.presentation.viewmodel.TasksViewModel
import com.example.presentation.viewmodel.WorkflowsViewModel
import com.example.ui.theme.MyApplicationTheme
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * ============================================================================
 * NavigationShellRoborazziMatrixTest — the shell matrix (PHASE 4 §10.E +
 * PHASE 4 RESPONSIVE's new cells)
 * ============================================================================
 *
 * The screenshot matrix for the navigation SHELL, over the REAL production
 * wiring (one REAL AppContainer, every feature VM through its production
 * factory — the repo's standing test contract), captured with Roborazzi:
 *
 *  - Compact (the bottom-bar presentation of the default ADAPTIVE policy);
 *  - Medium (the mode's own rail + the secondary panel's TopBar recall —
 *    the overlay offer of the mission's MEDIUM rule);
 *  - EXPANDED ADAPTIVE in BOTH docked forms the mission's rule renders per
 *    the stored preference («إظهار Rail أو Sidebar وفق التفضيلات»): the
 *    220dp sidebar AND the 80dp rail, each with the optional panel;
 *  - Secondary HIDDEN by the Phase 4 space rule (SIDE @840dp with both
 *    bars expanded: 840 − 220 − 264 = 356 < 360 = M — the exact §6
 *    matrix's boundary lesson);
 *  - Secondary visible (SIDE @900dp: 900 − 220 − 264 = 416 ≥ 360);
 *  - Primary expanded AND collapsed (220dp / 80dp — the §10.B dimensions);
 *  - PHASE 4 RESPONSIVE cells: the compact DRAWER (closed and OPEN), the
 *    fully-HIDDEN primary (zero docked width, the persistent recall), and
 *    the secondary panel's END-side OVERLAY open;
 *  - RTL and LTR faces of every cell (Start/End semantics — no physical
 *    Left/Right anywhere).
 *
 * Honest-capture rule (the repo's standing rule): no fabricated content —
 * the captures render the REAL shell over the REAL bootstrap state, and
 * the Pinned Items section keeps its honest empty state (the pinning
 * capability is deferred — no sample/pinned items are invented). The
 * responsive cells reach their states through the REAL affordances
 * (the recall/hide/overlay buttons clicked before the capture).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class NavigationShellRoborazziMatrixTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var appContainer: AppContainer
    private val studioSignalBus = MutableSharedFlow<StudioSignal>(extraBufferCapacity = 256)
    private val createdViewModels = mutableListOf<ViewModel>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        appContainer = AppContainer(context)
    }

    @After
    fun tearDown() {
        // The NavigationModesTest/ChatInputAcceptanceTest teardown contract:
        // JOIN every VM scope before the container teardown, cancel the
        // container's OWNED scope and JOIN it before the DB close (the
        // deterministic close), then reset the process DB singleton.
        runCatching {
            val vmJobs = createdViewModels.map { it.viewModelScope.coroutineContext[Job] }
            createdViewModels.forEach { it.viewModelScope.cancel() }
            runBlocking { withTimeout(30_000) { vmJobs.filterNotNull().forEach { it.join() } } }
        }
        runCatching {
            val scopeJob = appContainer.applicationScope.coroutineContext[Job]
            appContainer.applicationScope.cancel()
            if (scopeJob != null) {
                runBlocking { withTimeout(30_000) { scopeJob.join() } }
            }
        }
        runCatching { appContainer.database.close() }
        runCatching {
            com.example.infrastructure.persistence.AppDatabase.resetInstanceForProcessDeath()
        }
        Dispatchers.resetMain()
    }

    private inline fun <reified T : ViewModel> vm(factory: androidx.lifecycle.ViewModelProvider.Factory): T {
        val created = factory.create(T::class.java)
        createdViewModels.add(created)
        return created
    }

    /**
     * Composes the REAL shell with the given policy and captures it at
     * the CURRENT Robolectric qualifier's width (the @Config qualifiers
     * below define each cell's width class). [interact] — when provided —
     * runs the REAL affordance clicks (drawer open, hide, overlay open)
     * before the capture, so the responsive cells render through the same
     * controls a user drives.
     */
    private fun captureShell(
        dir: String,
        fileName: String,
        policy: NavigationSettings,
        direction: LayoutDirection,
        interact: (() -> Unit)? = null
    ) {
        val main = vm<MainViewModel>(MainViewModelFactory(appContainer))
        val tasks = vm<TasksViewModel>(TasksViewModelFactory(appContainer))
        val files = vm<FilesViewModel>(FilesViewModelFactory(appContainer))
        val settings = vm<SettingsViewModel>(SettingsViewModelFactory(appContainer))
        val studio = vm<StudioViewModel>(StudioViewModelFactory(appContainer, studioSignalBus))
        val chatCaps = vm<ChatCapabilitiesViewModel>(ChatCapabilitiesViewModelFactory(appContainer))
        val sessions = vm<SessionsViewModel>(SessionsViewModelFactory(appContainer))
        val knowledge = vm<KnowledgeViewModel>(KnowledgeViewModelFactory(appContainer))
        val governance = vm<GovernanceViewModel>(GovernanceViewModelFactory(appContainer, studioSignalBus))
        val providers = vm<ProvidersViewModel>(ProvidersViewModelFactory(appContainer))
        val radar = vm<RadarViewModel>(RadarViewModelFactory(appContainer))
        val decision = vm<DecisionViewModel>(DecisionViewModelFactory(appContainer, studioSignalBus))
        val workflows = vm<WorkflowsViewModel>(WorkflowsViewModelFactory(appContainer))
        val agents = vm<AgentsViewModel>(AgentsViewModelFactory(appContainer))
        val extensions = vm<ExtensionsViewModel>(ExtensionsViewModelFactory(appContainer))
        val activity = vm<ActivityViewModel>(ActivityViewModelFactory(appContainer, studioSignalBus))
        val projects = vm<ProjectsViewModel>(ProjectsViewModelFactory(appContainer))

        composeTestRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                MyApplicationTheme {
                    MainAppScreen(
                        viewModel = main,
                        tasksViewModel = tasks,
                        filesViewModel = files,
                        settingsViewModel = settings,
                        studioViewModel = studio,
                        chatCapabilitiesViewModel = chatCaps,
                        sessionsViewModel = sessions,
                        knowledgeViewModel = knowledge,
                        governanceViewModel = governance,
                        providersViewModel = providers,
                        radarViewModel = radar,
                        decisionViewModel = decision,
                        workflowsViewModel = workflows,
                        agentsViewModel = agents,
                        extensionsViewModel = extensions,
                        activityViewModel = activity,
                        projectsViewModel = projects,
                        executionDetailViewModelFactory = { taskId ->
                            ExecutionDetailViewModelFactory(appContainer, taskId)
                        },
                        navigationSettings = policy,
                        onNavigationSettingsChange = { },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        // The REAL bootstrap must complete (the failure gate must NOT be
        // the captured face).
        composeTestRule.waitUntil(timeoutMillis = 60_000) {
            composeTestRule.onAllNodesWithTag("bootstrap_failure_gate")
                .fetchSemanticsNodes().isEmpty()
        }
        composeTestRule.waitUntil(timeoutMillis = 30_000) {
            composeTestRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty()
        }
        interact?.invoke()
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage(filePath = "$dir/$fileName.png")
    }

    // ------------------------------------------------------------------
    // Compact — the bottom-bar presentation of the default ADAPTIVE policy
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "ar-w411dp-h891dp")
    fun shell_compact_adaptive_bottom_ar_rtl() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_compact_adaptive_bottom_ar_rtl",
            policy = NavigationSettings.DEFAULT,
            direction = LayoutDirection.Rtl
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "en-w411dp-h891dp")
    fun shell_compact_adaptive_bottom_en_ltr() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_compact_adaptive_bottom_en_ltr",
            policy = NavigationSettings.DEFAULT,
            direction = LayoutDirection.Ltr
        )
    }

    // ------------------------------------------------------------------
    // Medium — the mode's own rail + the secondary panel's TopBar recall
    // (the overlay offer of the mission's MEDIUM rule: the enabled panel
    // cannot dock at 700dp: 700 − 80 − 264 = 356... at MEDIUM the panel is
    // breakpoint-gated entirely, so the recall is what the surface offers)
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "ar-w700dp-h900dp")
    fun shell_medium_adaptive_rail_ar_rtl() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_medium_adaptive_rail_ar_rtl",
            policy = NavigationSettings.DEFAULT.copy(secondaryPanelEnabled = true),
            direction = LayoutDirection.Rtl
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "en-w700dp-h900dp")
    fun shell_medium_adaptive_rail_en_ltr() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_medium_adaptive_rail_en_ltr",
            policy = NavigationSettings.DEFAULT.copy(secondaryPanelEnabled = true),
            direction = LayoutDirection.Ltr
        )
    }

    // ------------------------------------------------------------------
    // EXPANDED ADAPTIVE — the mission's rule renders the STORED preference:
    // the default EXPANDED preference shows the 220dp SIDEBAR + the panel
    // (900 − 220 − 264 = 416 ≥ 360)…
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "ar-w900dp-h900dp")
    fun shell_expanded_adaptive_sidebar_panel_ar_rtl() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_expanded_adaptive_sidebar_panel_ar_rtl",
            policy = NavigationSettings.DEFAULT.copy(secondaryPanelEnabled = true),
            direction = LayoutDirection.Rtl
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "en-w900dp-h900dp")
    fun shell_expanded_adaptive_sidebar_panel_en_ltr() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_expanded_adaptive_sidebar_panel_en_ltr",
            policy = NavigationSettings.DEFAULT.copy(secondaryPanelEnabled = true),
            direction = LayoutDirection.Ltr
        )
    }

    // …and the stored RAIL preference shows the 80dp rail + the panel
    // (900 − 80 − 264 = 556 ≥ 360).

    @Test
    @Config(sdk = [36], qualifiers = "ar-w900dp-h900dp")
    fun shell_expanded_adaptive_rail_panel_ar_rtl() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_expanded_adaptive_rail_panel_ar_rtl",
            policy = NavigationSettings.DEFAULT.copy(
                secondaryPanelEnabled = true,
                primarySidebarCollapsed = true
            ),
            direction = LayoutDirection.Rtl
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "en-w900dp-h900dp")
    fun shell_expanded_adaptive_rail_panel_en_ltr() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_expanded_adaptive_rail_panel_en_ltr",
            policy = NavigationSettings.DEFAULT.copy(
                secondaryPanelEnabled = true,
                primarySidebarCollapsed = true
            ),
            direction = LayoutDirection.Ltr
        )
    }

    // ------------------------------------------------------------------
    // Secondary HIDDEN by the Phase 4 space rule — SIDE @840dp with both
    // bars expanded: 840 − 220 − 264 = 356 < 360 = M (the §6 matrix's
    // boundary lesson, captured on the REAL shell — with the persistent
    // TopBar recall the mission's §2.2 requires while it is hidden)
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "ar-w840dp-h700dp")
    fun shell_side_secondary_hidden_by_space_ar_rtl() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_side_secondary_hidden_by_space_ar_rtl",
            policy = NavigationSettings(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = true,
                secondaryPanelCollapsed = false
            ),
            direction = LayoutDirection.Rtl
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "en-w840dp-h700dp")
    fun shell_side_secondary_hidden_by_space_en_ltr() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_side_secondary_hidden_by_space_en_ltr",
            policy = NavigationSettings(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = true,
                secondaryPanelCollapsed = false
            ),
            direction = LayoutDirection.Ltr
        )
    }

    // ------------------------------------------------------------------
    // Secondary VISIBLE — SIDE @900dp with both bars expanded:
    // 900 − 220 − 264 = 416 ≥ 360 (the §10.E "secondary visible" cell)
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "ar-w900dp-h900dp")
    fun shell_side_secondary_visible_ar_rtl() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_side_secondary_visible_ar_rtl",
            policy = NavigationSettings(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = true,
                secondaryPanelCollapsed = false
            ),
            direction = LayoutDirection.Rtl
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "en-w900dp-h900dp")
    fun shell_side_secondary_visible_en_ltr() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_side_secondary_visible_en_ltr",
            policy = NavigationSettings(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = true,
                secondaryPanelCollapsed = false
            ),
            direction = LayoutDirection.Ltr
        )
    }

    // ------------------------------------------------------------------
    // Primary expanded AND collapsed — the 220dp / 80dp §10.B dimensions
    // (SIDE @900dp: collapsed leaves 900 − 80 − 0 = 820dp of workspace —
    // the panel stays hidden by its own OFF preference here, isolating
    // the PRIMARY's two forms)
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "ar-w900dp-h900dp")
    fun shell_side_primary_expanded_ar_rtl() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_side_primary_expanded_ar_rtl",
            policy = NavigationSettings(
                mode = NavigationMode.SIDE,
                primarySidebarCollapsed = false,
                secondaryPanelEnabled = false
            ),
            direction = LayoutDirection.Rtl
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "ar-w900dp-h900dp")
    fun shell_side_primary_collapsed_ar_rtl() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_side_primary_collapsed_ar_rtl",
            policy = NavigationSettings(
                mode = NavigationMode.SIDE,
                primarySidebarCollapsed = true,
                secondaryPanelEnabled = false
            ),
            direction = LayoutDirection.Rtl
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "en-w900dp-h900dp")
    fun shell_side_primary_collapsed_en_ltr() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_side_primary_collapsed_en_ltr",
            policy = NavigationSettings(
                mode = NavigationMode.SIDE,
                primarySidebarCollapsed = true,
                secondaryPanelEnabled = false
            ),
            direction = LayoutDirection.Ltr
        )
    }

    // ------------------------------------------------------------------
    // PHASE 4 RESPONSIVE — the compact SIDE DRAWER family:
    // CLOSED (zero permanent width — the persistent TopBar recall is the
    // only primary chrome) and OPEN (the Start-side panel + scrim over the
    // workspace), both faces of the §2.1 contract on the REAL shell.
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "ar-w411dp-h891dp")
    fun shell_side_compact_drawer_closed_ar_rtl() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_side_compact_drawer_closed_ar_rtl",
            policy = NavigationSettings(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = true
            ),
            direction = LayoutDirection.Rtl
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "en-w411dp-h891dp")
    fun shell_side_compact_drawer_closed_en_ltr() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_side_compact_drawer_closed_en_ltr",
            policy = NavigationSettings(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = true
            ),
            direction = LayoutDirection.Ltr
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "ar-w411dp-h891dp")
    fun shell_side_compact_drawer_open_ar_rtl() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_side_compact_drawer_open_ar_rtl",
            policy = NavigationSettings(mode = NavigationMode.SIDE),
            direction = LayoutDirection.Rtl,
            interact = {
                composeTestRule.onNodeWithTag("btn_open_nav_drawer").performClick()
                composeTestRule.waitUntil(timeoutMillis = 30_000) {
                    composeTestRule.onAllNodesWithTag("nav_drawer_panel")
                        .fetchSemanticsNodes().isNotEmpty()
                }
            }
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "en-w411dp-h891dp")
    fun shell_side_compact_drawer_open_en_ltr() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_side_compact_drawer_open_en_ltr",
            policy = NavigationSettings(mode = NavigationMode.SIDE),
            direction = LayoutDirection.Ltr,
            interact = {
                composeTestRule.onNodeWithTag("btn_open_nav_drawer").performClick()
                composeTestRule.waitUntil(timeoutMillis = 30_000) {
                    composeTestRule.onAllNodesWithTag("nav_drawer_panel")
                        .fetchSemanticsNodes().isNotEmpty()
                }
            }
        )
    }

    // ------------------------------------------------------------------
    // PHASE 4 RESPONSIVE — the fully-HIDDEN primary (§2.1 at ≥600dp):
    // the sidebar's width returns ENTIRELY to the workspace; the persistent
    // TopBar recall stands in for the bar. Reached through the REAL hide
    // affordance click.
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "ar-w900dp-h900dp")
    fun shell_side_primary_hidden_ar_rtl() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_side_primary_hidden_ar_rtl",
            policy = NavigationSettings(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = false
            ),
            direction = LayoutDirection.Rtl,
            interact = {
                composeTestRule.onNodeWithTag("btn_sidebar_hide").performClick()
                composeTestRule.waitUntil(timeoutMillis = 30_000) {
                    composeTestRule.onAllNodesWithTag("main_nav_rail")
                        .fetchSemanticsNodes().isEmpty()
                }
            }
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "en-w900dp-h900dp")
    fun shell_side_primary_hidden_en_ltr() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_side_primary_hidden_en_ltr",
            policy = NavigationSettings(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = false
            ),
            direction = LayoutDirection.Ltr,
            interact = {
                composeTestRule.onNodeWithTag("btn_sidebar_hide").performClick()
                composeTestRule.waitUntil(timeoutMillis = 30_000) {
                    composeTestRule.onAllNodesWithTag("main_nav_rail")
                        .fetchSemanticsNodes().isEmpty()
                }
            }
        )
    }

    // ------------------------------------------------------------------
    // PHASE 4 RESPONSIVE — the secondary panel's END-side OVERLAY (§2.2):
    // at 700dp the enabled panel cannot dock (the breakpoint rule) — the
    // TopBar recall opens it as the overlay layer over the full-width
    // workspace. Reached through the REAL recall click.
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "ar-w700dp-h900dp")
    fun shell_side_secondary_overlay_open_ar_rtl() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_side_secondary_overlay_open_ar_rtl",
            policy = NavigationSettings(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = true
            ),
            direction = LayoutDirection.Rtl,
            interact = {
                composeTestRule.onNodeWithTag("btn_open_secondary_panel").performClick()
                composeTestRule.waitUntil(timeoutMillis = 30_000) {
                    composeTestRule.onAllNodesWithTag("secondary_overlay_panel")
                        .fetchSemanticsNodes().isNotEmpty()
                }
            }
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "en-w700dp-h900dp")
    fun shell_side_secondary_overlay_open_en_ltr() {
        captureShell(
            dir = "src/test/screenshots/shell",
            fileName = "shell_side_secondary_overlay_open_en_ltr",
            policy = NavigationSettings(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = true
            ),
            direction = LayoutDirection.Ltr,
            interact = {
                composeTestRule.onNodeWithTag("btn_open_secondary_panel").performClick()
                composeTestRule.waitUntil(timeoutMillis = 30_000) {
                    composeTestRule.onAllNodesWithTag("secondary_overlay_panel")
                        .fetchSemanticsNodes().isNotEmpty()
                }
            }
        )
    }
}
