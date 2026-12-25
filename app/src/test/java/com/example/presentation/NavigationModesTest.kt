package com.example.presentation

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.example.domain.core.ui.NavigationMode
import com.example.domain.core.ui.NavigationSettings
import com.example.infrastructure.preferences.NavigationSettingsDataStore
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * ============================================================================
 * NavigationModesTest — the Step 2 navigation-modes acceptance matrix
 * ============================================================================
 *
 * Compose coverage of the D-14 frozen three-mode navigation shell, over
 * the SAME production wiring as NavigationShellTest (one REAL
 * AppContainer, every VM through its production factory) — plus the
 * navigation policy wired EXACTLY like MainActivity wires it: a REAL
 * NavigationSettingsDataStore over its own file, its flow collected as
 * state, and the shell's change lambda writing back to the store. A
 * mode flip in these tests therefore travels the SAME path as in
 * production (Settings radio → onNavigationSettingsChange → store →
 * flow → re-shell of the SAME composition).
 *
 * The Step 2 order's mandated matrix (§6):
 *
 *  1. Bottom Navigation appears in its mode (bottom bar, no side bar —
 *     at EVERY width).
 *  2. Side Navigation appears and collapses/expands.
 *  3. The optional secondary panel appears and disappears.
 *  4. Adaptive picks the layout by width.
 *  5. The 600dp and 840dp boundaries (and the values around them).
 *  6. The two bars' positions swap between RTL and LTR.
 *  7. The chosen mode survives an app restart (a fresh store + a fresh
 *     composition over the same file re-shells accordingly).
 *  8. Switching the mode while a secondary screen is open keeps the
 *     screen and the back stack.
 *  9. From an open session to another screen and back — the SAME
 *     session, the SAME conversation.
 *  10. No stale secondary resurrects after tab switches across a mode
 *      switch.
 *  11. No workspace / project / session context is lost while
 *      switching.
 *
 * The pure layout decision (every mode × width combination) is
 * additionally pinned JVM-side in NavigationLayoutResolverTest, and the
 * store's persistence contract in NavigationSettingsDataStoreTest.
 *
 * PHASE 4 (workspace geometry) additions: MODES-11/11b pin the REAL rendered
 * chrome widths (220→80dp primary, 264→56dp secondary — the dimensions the
 * space rule computes with) through real clicks; MODES-12/12b run the §10.C
 * WIDTH-CHANGE sequence over ONE living composition (the harness Box's
 * width state drives the shell's ACTUAL constraints — the same Activity,
 * the same composition, the same NavHost — proving the shell decides from
 * the measured width, never from the window's theoretical configuration
 * width).
 *
 * FINAL STABILIZATION additions (this round): the A1 matrix — Lock
 * Taskbar applied as an EXPLICIT EFFECTIVE SETTING at the shell
 * boundary so the Bottom-only hide/recall mechanism can never leak into
 * Adaptive's compact bottom presentation (MODES-01d..01g) — and the A2
 * matrix — the forced compact side form exposes NO enabled expand
 * action and never rewrites the stored preference (MODES-02c update,
 * 02d..02f, and the Adaptive rail pin 02e).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class NavigationModesTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var appContainer: AppContainer
    private val studioSignalBus = MutableSharedFlow<StudioSignal>(extraBufferCapacity = 256)
    private val createdViewModels = mutableListOf<ViewModel>()

    // The navigation-policy store under test: its OWN file (never the
    // container's production file) and its OWN scope (cancelled in
    // teardown before the container's — the Workstream A hand-over).
    private lateinit var navDataFile: File
    private var navStoreScope: CoroutineScope? = null
    private lateinit var navStore: NavigationSettingsDataStore

    // Production references for the context-preservation assertions.
    private lateinit var mainVm: MainViewModel
    private lateinit var studioVm: StudioViewModel
    private lateinit var projectsVm: ProjectsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        appContainer = AppContainer(context)
        navDataFile = File(
            context.filesDir,
            "test_nav_modes_${System.nanoTime()}.preferences_pb"
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        navStoreScope = scope
        navStore = NavigationSettingsDataStore(dataStoreFile = navDataFile, scope = scope)
    }

    @After
    fun tearDown() {
        // VM-scope JOIN hardening (the NAV-01 UncaughtExceptionsBeforeTest
        // closure): cancelling a VM scope is ASYNCHRONOUS — an in-flight
        // ActivityViewModel Room observer on the query executor can complete
        // AFTER the DB close with a NON-cancellation exception (the closed
        // connection pool), surfacing uncaught and getting re-attributed by
        // kotlinx-coroutines-test to whichever test runs next (CI's
        // NavigationShellTest > NAV-01 case). Joining every VM scope's Job
        // BEFORE the container/DB teardown makes that window deterministic —
        // the same join-the-scope-before-close discipline the container
        // teardown below already applies to applicationScope.
        runCatching {
            val vmJobs = createdViewModels.map { it.viewModelScope.coroutineContext[Job] }
            createdViewModels.forEach { it.viewModelScope.cancel() }
            runBlocking { withTimeout(30_000) { vmJobs.filterNotNull().forEach { it.join() } } }
        }
        // The nav store's scope FIRST (its DataStore file is ours), with
        // the deterministic join — then the container teardown exactly
        // as NavigationShellTest does it.
        navStoreScope?.let { scope ->
            runCatching {
                val scopeJob = scope.coroutineContext[Job]
                scope.cancel()
                if (scopeJob != null) {
                    runBlocking { withTimeout(30_000) { scopeJob.join() } }
                }
            }
        }
        navStoreScope = null
        runCatching { navDataFile.delete() }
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

    // ------------------------------------------------------------------
    // The harness: production VMs + the REAL store wiring (MainActivity's)
    // ------------------------------------------------------------------

    private inline fun <reified T : ViewModel> vm(factory: androidx.lifecycle.ViewModelProvider.Factory): T {
        val created = factory.create(T::class.java)
        createdViewModels.add(created)
        return created
    }

    /**
     * Composes the shell with the navigation policy wired EXACTLY like
     * MainActivity: the store's flow collected as state, changes written
     * back to the store. [preset] optionally persists a policy BEFORE the
     * composition (the "app restarted with this stored policy" state).
     *
     * PHASE 4 (§10.C harness): [shellWidthDpState] — when provided — drives
     * the width of the OUTER Box that hosts the shell. The shell's REAL
     * measurement (its BoxWithConstraints) follows that Box's constraints,
     * so changing the state from the test thread re-measures and re-resolves
     * the layout over the SAME Activity and the SAME composition (the
     * NavHost is never re-composed away) — the in-run window-resize proof
     * `ActivityScenario.recreate()` can never give.
     */
    private fun composeShell(
        preset: NavigationSettings? = null,
        layoutDirection: LayoutDirection = LayoutDirection.Rtl,
        shellWidthDpState: MutableState<Int>? = null
    ) {
        preset?.let { runBlocking { navStore.savePolicy(it) } }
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
        mainVm = main
        studioVm = studio
        projectsVm = projects

        composeRule.setContent {
            val navSettings by navStore.settings.collectAsState(initial = NavigationSettings.DEFAULT)
            val shellContent: @Composable () -> Unit = {
                CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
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
                            navigationSettings = navSettings,
                            onNavigationSettingsChange = { updated ->
                                navStoreScope?.launch { navStore.savePolicy(updated) }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
            if (shellWidthDpState != null) {
                // §10.C: the harness Box's width is the test-controlled W —
                // the shell composes into EXACTLY this width and re-measures
                // when it changes (the same composition throughout).
                Box(
                    modifier = Modifier
                        .width(shellWidthDpState.value.dp)
                        .fillMaxSize()
                ) {
                    shellContent()
                }
            } else {
                shellContent()
            }
        }
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("bootstrap_failure_gate").fetchSemanticsNodes().isEmpty()
        }
    }

    private fun pressSystemBack() {
        composeRule.runOnIdle {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
    }

    private fun awaitTag(tag: String, timeout: Long = 30_000) {
        composeRule.waitUntil(timeoutMillis = timeout) {
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(tag).assertIsDisplayed()
    }

    private fun assertTagAbsent(tag: String) {
        assertTrue(
            "node $tag must NOT be composed",
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty()
        )
    }

    /** Collects every Text string in a semantics subtree (tag nodes and
     *  text nodes are separate unless merged — walk the children). */
    private fun androidx.compose.ui.semantics.SemanticsNode.collectTexts(): List<String> {
        val own = config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text }
        return own + children.flatMap { it.collectTexts() }
    }

    /** Flips the mode through the REAL Settings surface (radio click).
     *  Idempotent: safe to call repeatedly without leaving Settings. */
    private fun switchModeViaSettings(newMode: NavigationMode) {
        // Open Settings only when it is not already the current screen
        // (a repeated call after a flip stays on Settings — the shell
        // re-shell keeps the destination).
        if (composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isEmpty()) {
            composeRule.onNodeWithTag("btn_open_settings").performClick()
            awaitTag("screen_settings")
        }
        val radioTag = when (newMode) {
            NavigationMode.BOTTOM -> "radio_nav_mode_bottom"
            NavigationMode.SIDE -> "radio_nav_mode_side"
            NavigationMode.ADAPTIVE -> "radio_nav_mode_adaptive"
        }
        // Expand the navigation category only when the radios are not
        // composed yet (a second flip would otherwise COLLAPSE it).
        if (composeRule.onAllNodesWithTag(radioTag).fetchSemanticsNodes().isEmpty()) {
            composeRule.onNodeWithTag("settings_cat_navigation").performScrollTo().performClick()
        }
        composeRule.onNodeWithTag(radioTag).performScrollTo().performClick()
    }

    // ------------------------------------------------------------------
    // §6.1 — Bottom Navigation appears in its mode
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h891dp")
    fun `MODES-01 Bottom Navigation shows the bottom bar at compact width - no side bar`() {
        composeShell(preset = NavigationSettings.DEFAULT.copy(mode = NavigationMode.BOTTOM))
        awaitTag("main_bottom_nav")
        assertTagAbsent("main_nav_rail")
        assertTagAbsent("secondary_panel")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w840dp-h600dp")
    fun `MODES-01b Bottom Navigation keeps the bottom bar at expanded width - the mode wins over the width`() {
        composeShell(preset = NavigationSettings.DEFAULT.copy(mode = NavigationMode.BOTTOM))
        awaitTag("main_bottom_nav")
        assertTagAbsent("main_nav_rail")
        // The bottom mode never renders the secondary panel — even at
        // expanded width with the preference stored on.
        assertTagAbsent("secondary_panel")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h891dp")
    fun `MODES-01c Bottom Navigation navigates from its bar and the locked bar has no hide affordance`() {
        composeShell(preset = NavigationSettings.DEFAULT.copy(mode = NavigationMode.BOTTOM))
        awaitTag("main_bottom_nav")
        // Locked by default: pinned and visible, no hide affordance.
        assertTagAbsent("bottom_nav_hide_affordance")
        // The bar navigates (the single coordinator under it).
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitTag("projects_screen")
    }

    // ------------------------------------------------------------------
    // §6.1b — FINAL STABILIZATION (A1): Lock Taskbar is a BOTTOM-mode
    // setting — applied as an EFFECTIVE SETTING at the shell boundary,
    // so the Bottom-only hide/recall mechanism never leaks into
    // Adaptive's compact bottom presentation (a responsive presentation
    // of the ADAPTIVE policy, pinned by definition) nor into SIDE (no
    // bottom bar at all).
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h891dp")
    fun `MODES-01d Bottom unlocked shows the hide affordance`() {
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(
                mode = NavigationMode.BOTTOM,
                lockTaskbar = false
            )
        )
        awaitTag("main_bottom_nav")
        // Unlocked: the hide affordance exists — the bar itself stays
        // visible until the user acts on it.
        awaitTag("bottom_nav_hide_affordance")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h891dp")
    fun `MODES-01e Bottom unlocked hide swaps the bar for the recall handle and recall restores it`() {
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(
                mode = NavigationMode.BOTTOM,
                lockTaskbar = false
            )
        )
        awaitTag("main_bottom_nav")
        awaitTag("bottom_nav_hide_affordance")
        // Hide: the bar is REPLACED by the compact recall handle (the
        // clear recall affordance D-14 mode 1 requires).
        composeRule.onNodeWithTag("btn_bottom_nav_hide").performClick()
        awaitTag("bottom_nav_recall")
        assertTagAbsent("main_bottom_nav")
        assertTagAbsent("bottom_nav_hide_affordance")
        // Recall: the full bar comes back.
        composeRule.onNodeWithTag("btn_bottom_nav_recall").performClick()
        awaitTag("main_bottom_nav")
        awaitTag("bottom_nav_hide_affordance")
        assertTagAbsent("bottom_nav_recall")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h891dp")
    fun `MODES-01f switching unlocked Bottom to Adaptive compact removes the Bottom-only affordance and keeps the bar usable`() {
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(
                mode = NavigationMode.BOTTOM,
                lockTaskbar = false
            )
        )
        awaitTag("main_bottom_nav")
        awaitTag("bottom_nav_hide_affordance")
        // Set the Bottom runtime hidden state too (bar currently hidden,
        // recall handle visible).
        composeRule.onNodeWithTag("btn_bottom_nav_hide").performClick()
        awaitTag("bottom_nav_recall")
        // Switch to ADAPTIVE through the REAL Settings surface.
        switchModeViaSettings(NavigationMode.ADAPTIVE)
        // The flip travels the REAL async path (radio → the IO-scope
        // savePolicy → the store's flow → the re-shell recomposition) —
        // the same load-order family MODES-01g documents below and the
        // run-51811100582 MODES-07 lesson pinned: on the CI runner's slow
        // DataStore disk the re-shell can land AFTER the radio click's
        // idle point, and these chrome transitions have no positive node
        // to await (the bar stays composed across this flip) — so observe
        // them through the file's own bounded-wait absence idiom (the
        // MODES-13/14/15 precedent), never an instant probe that races
        // the recomposition. Green this round by timing luck; the family
        // fix removes the luck.
        // THE A1 CONTRACT: the compact bottom presentation of ADAPTIVE is
        // a responsive presentation of Adaptive — pinned by definition.
        // It must NOT inherit Bottom's hide affordance…
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("bottom_nav_hide_affordance")
                .fetchSemanticsNodes().isEmpty()
        }
        // …and it must NOT inherit Bottom's hidden state: the full bar is
        // back and the recall handle is gone.
        awaitTag("main_bottom_nav")
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("bottom_nav_recall")
                .fetchSemanticsNodes().isEmpty()
        }
        // Adaptive compact remains VISIBLE AND USABLE after the switch:
        // the bar still navigates through the single coordinator.
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitTag("projects_screen")
        // And the mode switch never rewrote the stored Bottom preference.
        runBlocking { assertFalse(navStore.loadSettings().lockTaskbar) }
    }

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h891dp")
    fun `MODES-01g returning to Bottom restores the stored Lock Taskbar preference`() {
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(
                mode = NavigationMode.BOTTOM,
                lockTaskbar = false
            )
        )
        awaitTag("main_bottom_nav")
        // Away to Adaptive and back — every hop through the REAL Settings
        // surface (the exact user path).
        switchModeViaSettings(NavigationMode.ADAPTIVE)
        awaitTag("main_bottom_nav") // adaptive compact: bottom presentation
        switchModeViaSettings(NavigationMode.BOTTOM)
        // THE CONTRACT: the user's stored Bottom preference re-applies the
        // moment Bottom is selected again — the unlocked bar regains its
        // hide affordance. The stored preference was never cleared or
        // rewritten while another mode was selected.
        awaitTag("bottom_nav_hide_affordance")
        // Load-order robustness (the MODES-01g CI failure on d547df7's cycle:
        // expected BOTTOM but was ADAPTIVE — the same race family this file's
        // device twin modesD5 documents and fixed with the bounded Flow wait):
        // the radio-driven write travels the REAL async path
        // (navStoreScope.launch { savePolicy }); the UI affordance settling
        // first does NOT prove the file write has landed. Observe the
        // asynchronous truth instead of racing it — await the store's OWN
        // emission of the switched mode (bounded), then read the file.
        runBlocking {
            withTimeout(30_000) {
                navStore.settings.first { it.mode == NavigationMode.BOTTOM }
            }
            val stored = navStore.loadSettings()
            assertEquals(NavigationMode.BOTTOM, stored.mode)
            assertFalse("the stored lockTaskbar preference must survive the mode round trip", stored.lockTaskbar)
        }
    }

    // ------------------------------------------------------------------
    // §6.2 — Side Navigation appears and collapses/expands
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "w840dp-h600dp")
    fun `MODES-02 Side Navigation shows the collapsible primary side bar`() {
        composeShell(preset = NavigationSettings.DEFAULT.copy(mode = NavigationMode.SIDE))
        awaitTag("main_nav_rail")
        assertTagAbsent("main_bottom_nav")
        // Expanded by default: the collapse affordance is present.
        awaitTag("btn_sidebar_collapse")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w840dp-h600dp")
    fun `MODES-02b the primary side bar collapses and expands - the current screen never leaves`() {
        composeShell(preset = NavigationSettings.DEFAULT.copy(mode = NavigationMode.SIDE))
        awaitTag("main_nav_rail")
        // Navigate somewhere real first.
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitTag("projects_screen")
        // Collapse: the toggle flips, the destination stays.
        composeRule.onNodeWithTag("btn_sidebar_collapse").performClick()
        awaitTag("btn_sidebar_expand")
        composeRule.onNodeWithTag("projects_screen").assertIsDisplayed()
        // Expand back: same screen, still composed (never disposed).
        composeRule.onNodeWithTag("btn_sidebar_expand").performClick()
        awaitTag("btn_sidebar_collapse")
        composeRule.onNodeWithTag("projects_screen").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h891dp")
    fun `MODES-02c Side Navigation on a compact width renders the drawer - zero permanent width - never a bottom bar`() {
        // PHASE 4 RESPONSIVE (§2.1): on narrow phones the bar becomes the
        // Start-side DRAWER — «دون حجز عرض دائم» — with the persistent
        // TopBar menu button as the recall. No 80dp strip pretending to be
        // hidden, no bottom bar, no docked rail at all.
        composeShell(preset = NavigationSettings.DEFAULT.copy(mode = NavigationMode.SIDE))
        assertTagAbsent("main_nav_rail")
        assertTagAbsent("main_bottom_nav")
        // THE PERSISTENT RECALL: the TopBar menu button is always available
        // while the primary navigation is in the drawer family.
        awaitTag("btn_open_nav_drawer")
        // Opening it renders the drawer panel + the scrim (the content
        // behind is not touchable) — the destinations are inside it.
        composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
        awaitTag("nav_drawer_panel")
        awaitTag("nav_drawer_scrim")
        // Navigating from the drawer works AND closes it (§2.1: «يؤدي
        // اختيار وجهة إلى إغلاق القائمة الجانبية تلقائياً»).
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitTag("projects_screen")
        assertTagAbsent("nav_drawer_panel")
        assertTagAbsent("nav_drawer_scrim")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h891dp")
    fun `MODES-02d compact SIDE keeps the stored expanded preference untouched`() = runBlocking {
        // The user's stored preference is EXPANDED…
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(
                mode = NavigationMode.SIDE,
                primarySidebarCollapsed = false
            )
        )
        // …but the compact width renders the DRAWER form (zero permanent
        // width) — the docked form does not exist below 600dp at all, so
        // there is no expand control composed either (nothing docked to
        // expand — never a clickable no-op)…
        assertTagAbsent("main_nav_rail")
        assertTagAbsent("btn_sidebar_expand")
        assertTagAbsent("btn_sidebar_collapse")
        awaitTag("btn_open_nav_drawer")
        // …and the STORED preference is never rewritten by the width — no
        // artificial preference change may land in the store when the
        // requested visual action cannot occur.
        val stored = navStore.loadSettings()
        assertEquals(NavigationMode.SIDE, stored.mode)
        assertFalse("the stored expanded preference must be untouched by the compact width", stored.primarySidebarCollapsed)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w700dp-h900dp")
    fun `MODES-02e the adaptive MEDIUM rail presentation offers no enabled expand action`() {
        // ADAPTIVE at MEDIUM width: the icon-only rail is the mode's OWN
        // presentation (the pre-Step-2 NavigationRail footprint, pinned by
        // NavigationLayoutResolverTest) — its expand control is disabled
        // there: never a no-op affordance, and never a preference write
        // (that toggle is a Side-mode setting at medium).
        composeShell() // default ADAPTIVE
        awaitTag("main_nav_rail")
        assertTagAbsent("main_bottom_nav")
        composeRule.onNodeWithTag("btn_sidebar_expand").assertIsNotEnabled()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w840dp-h600dp")
    fun `MODES-02f collapse state changes never dispose the NavHost or alter its back stack`() {
        composeShell(preset = NavigationSettings.DEFAULT.copy(mode = NavigationMode.SIDE))
        awaitTag("main_nav_rail")
        // A real journey first: the back stack must survive the collapse
        // cycle exactly as it was.
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitTag("projects_screen")
        // Collapse, then expand — the NavHost's composition is never
        // disposed (the side bar is a layout SIBLING of the content).
        composeRule.onNodeWithTag("btn_sidebar_collapse").performClick()
        awaitTag("btn_sidebar_expand")
        composeRule.onNodeWithTag("btn_sidebar_expand").performClick()
        awaitTag("btn_sidebar_collapse")
        composeRule.onNodeWithTag("projects_screen").assertIsDisplayed()
        // And the back stack still unwinds normally afterwards: back from
        // projects pops to the work center — never a reset or dead stack.
        pressSystemBack()
        awaitTag("home_screen")
    }

    // ------------------------------------------------------------------
    // §6.3 — The optional secondary panel appears and disappears
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "w900dp-h700dp")
    fun `MODES-03 the optional secondary panel appears when enabled in Side Navigation`() {
        // PHASE 4: the qualifier is 900dp (not 840) because the SPACE rule
        // now gates the panel: at 840dp with both bars in their expanded
        // forms (220 + 264) the workspace would keep only 356dp < 360dp
        // (M for EXPANDED) — exactly the §6 matrix's 843/844 lesson. 900dp
        // leaves 416dp ≥ 360dp, so the panel shows.
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = true
            )
        )
        awaitTag("secondary_panel")
        awaitTag("secondary_context_section_title")
        awaitTag("secondary_pinned_section_title")
        // The panel's own independent collapse toggle.
        awaitTag("btn_secondary_collapse")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w840dp-h600dp")
    fun `MODES-03b the secondary panel hides when the preference is off`() {
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = false
            )
        )
        awaitTag("main_nav_rail")
        assertTagAbsent("secondary_panel")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w900dp-h700dp")
    fun `MODES-03c the secondary panel collapses and expands independently of the primary bar`() {
        // PHASE 4: 900dp for the space rule (see MODES-03).
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = true
            )
        )
        awaitTag("secondary_panel")
        awaitTag("btn_secondary_collapse")
        // Collapse the PANEL only — the primary bar keeps its own state.
        composeRule.onNodeWithTag("btn_secondary_collapse").performClick()
        awaitTag("btn_secondary_expand")
        // The primary bar was never collapsed by the panel's toggle.
        awaitTag("btn_sidebar_collapse")
        // The current screen survives both panel states (the panel is a
        // layout sibling, never a screen-container).
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()
        // Expand the panel back — still independent.
        composeRule.onNodeWithTag("btn_secondary_expand").performClick()
        awaitTag("btn_secondary_collapse")
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w900dp-h700dp")
    fun `MODES-03d the secondary panel follows the current screen context`() {
        // PHASE 4: 900dp for the space rule (see MODES-03).
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = true
            )
        )
        awaitTag("secondary_panel")
        // The contextual section shows the CURRENT destination; navigate
        // and the panel follows (the label swaps) — a contextual surface,
        // not a navigation system.
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitTag("projects_screen")
        // PHASE 3 / R-L4: the destination label now resolves from the SAME
        // resource the shell renders (nav_projects) — the values-en table
        // added by Phase 3 makes the TEST locale (Robolectric's en-US
        // default) render the ENGLISH label, so a hard-coded Arabic literal
        // here would time out forever. The assertion strength is UNCHANGED:
        // it pins the taxonomy's own label text, read from the resource the
        // production code displays.
        val projectsLabel = composeRule.activity.getString(com.example.R.string.nav_projects)
        composeRule.waitUntil(timeoutMillis = 30_000) {
            val node = composeRule
                .onAllNodesWithTag("secondary_context_destination")
                .fetchSemanticsNodes()
                .firstOrNull()
            node != null && node.collectTexts().any { it.contains(projectsLabel) }
        }
        // THE CONTEXTUAL CONTRACT: the panel's destination row carries
        // the projects label (the taxonomy's own wording).
        val rowTexts = composeRule
            .onAllNodesWithTag("secondary_context_destination")
            .fetchSemanticsNodes()
            .first()
            .collectTexts()
        assertTrue(
            "the panel must show the projects destination label, got: $rowTexts",
            rowTexts.any { it.contains(projectsLabel) }
        )
    }

    // ------------------------------------------------------------------
    // §6.4 + §6.5 — Adaptive picks the layout by width; the 600/840
    // boundaries (and the values around them)
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "w599dp-h900dp")
    fun `MODES-04 Adaptive below 600dp keeps the bottom bar`() {
        composeShell() // default ADAPTIVE
        awaitTag("main_bottom_nav")
        assertTagAbsent("main_nav_rail")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w600dp-h900dp")
    fun `MODES-04b Adaptive at exactly 600dp flips to the side bar`() {
        composeShell()
        awaitTag("main_nav_rail")
        assertTagAbsent("main_bottom_nav")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w839dp-h700dp")
    fun `MODES-04c Adaptive at 839dp is still the side bar - no secondary panel yet`() {
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(secondaryPanelEnabled = true)
        )
        awaitTag("main_nav_rail")
        assertTagAbsent("main_bottom_nav")
        // Medium widths do not host the panel (a wide-width capability).
        assertTagAbsent("secondary_panel")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w840dp-h700dp")
    fun `MODES-04d Adaptive at exactly 840dp with the EXPANDED preference - space hides the panel`() {
        // PHASE 4 RESPONSIVE (the mission's EXPANDED rule): at exactly 840dp
        // the EXPANDED class begins (M=360). With the stored EXPANDED
        // preference (P=220): C = 840 − 220 − 264 = 356 < 360 → the panel
        // is NOT docked; the persistent TopBar recall offers the overlay
        // instead. The preference decides the FORM; the space rule guards
        // the workspace — the §6 matrix's row-11 lesson.
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(
                secondaryPanelEnabled = true,
                primarySidebarCollapsed = false
            )
        )
        awaitTag("main_nav_rail")
        assertTagAbsent("main_bottom_nav")
        assertTagAbsent("secondary_panel")
        awaitTag("btn_open_secondary_panel")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w840dp-h700dp")
    fun `MODES-04d2 Adaptive at exactly 840dp with the RAIL preference docks the panel`() {
        // The SAME width with the stored RAIL preference (P=80):
        // C = 840 − 80 − 264 = 496 ≥ 360 → the panel docks (§6 row 10) —
        // and no overlay recall is offered while the panel is docked.
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(
                secondaryPanelEnabled = true,
                primarySidebarCollapsed = true
            )
        )
        awaitTag("main_nav_rail")
        awaitTag("secondary_panel")
        assertTagAbsent("btn_open_secondary_panel")
    }

    // ------------------------------------------------------------------
    // §6.6 — The two bars' positions swap between RTL and LTR
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "w1000dp-h800dp")
    fun `MODES-05 RTL places the primary bar at Start-right and the secondary panel at End-left`() {
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = true
            ),
            layoutDirection = LayoutDirection.Rtl
        )
        awaitTag("main_nav_rail")
        awaitTag("secondary_panel")
        val railX = composeRule.onNodeWithTag("main_nav_rail")
            .fetchSemanticsNode().positionInRoot.x
        val panelX = composeRule.onNodeWithTag("secondary_panel")
            .fetchSemanticsNode().positionInRoot.x
        // RTL: the primary (first in the Row) sits at the RIGHT (larger
        // x), the secondary (last) at the LEFT (smaller x).
        assertTrue(
            "RTL must place the primary bar right of the secondary panel (railX=$railX panelX=$panelX)",
            railX > panelX
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "w1000dp-h800dp")
    fun `MODES-05b LTR mirrors the two bars - primary at Start-left, secondary at End-right`() {
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = true
            ),
            layoutDirection = LayoutDirection.Ltr
        )
        awaitTag("main_nav_rail")
        awaitTag("secondary_panel")
        val railX = composeRule.onNodeWithTag("main_nav_rail")
            .fetchSemanticsNode().positionInRoot.x
        val panelX = composeRule.onNodeWithTag("secondary_panel")
            .fetchSemanticsNode().positionInRoot.x
        // LTR: the primary sits at the LEFT (smaller x), the secondary
        // at the RIGHT (larger x) — the exact mirror of the RTL layout,
        // with zero positional hardcoding (Start/End semantics only).
        assertTrue(
            "LTR must place the primary bar left of the secondary panel (railX=$railX panelX=$panelX)",
            railX < panelX
        )
    }

    // ------------------------------------------------------------------
    // §6.7 — The chosen mode persists across an app restart
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h891dp")
    fun `MODES-06 the mode chosen in Settings lands in the persisted store`() = runBlocking {
        composeShell()
        awaitTag("main_bottom_nav") // default adaptive at compact width
        switchModeViaSettings(NavigationMode.SIDE)
        // The live re-shell (same composition). PHASE 4 RESPONSIVE: at
        // this compact width the SIDE mode renders the DRAWER family (zero
        // permanent width) with the persistent TopBar recall.
        awaitTag("btn_open_nav_drawer")
        assertTagAbsent("main_bottom_nav")
        assertTagAbsent("main_nav_rail")
        // The write landed in the store (the Settings path IS the store
        // — MainActivity's exact wiring, composed here).
        assertEquals(NavigationMode.SIDE, navStore.loadSettings().mode)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h891dp")
    fun `MODES-06b a fresh composition over the stored policy re-shells to the stored mode - the restart semantics`() {
        // The restart scenario, composed honestly (a test rule allows
        // ONE setContent per test — a restarted app is a NEW test
        // composition): the store holds SIDE (as MODES-06 persisted
        // it); a FRESH shell over a FRESH store instance on the SAME
        // file renders the STORED mode, never the default. The
        // file-across-instances persistence itself is pinned in
        // NavigationSettingsDataStoreTest.
        // PHASE 4 RESPONSIVE: at this compact width the STORED SIDE mode
        // renders the DRAWER family (zero permanent width) — the restart
        // semantics pin is the side-bar PRESENTATION with the persistent
        // recall (never the default's bottom bar).
        composeShell(preset = NavigationSettings.DEFAULT.copy(mode = NavigationMode.SIDE))
        assertTagAbsent("main_bottom_nav")
        awaitTag("btn_open_nav_drawer")
    }

    // ------------------------------------------------------------------
    // §6.8 — Switching the mode while a secondary screen is open keeps
    // the screen and the back stack
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h891dp")
    fun `MODES-07 switching the mode mid-journey keeps the current screen and the back stack`() {
        composeShell()
        awaitTag("main_bottom_nav")
        // A real secondary journey: المزيد → المستكشف.
        composeRule.onNodeWithTag("nav_tab_more").performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("dashboard_screen").fetchSemanticsNodes().isNotEmpty()
        }
        var swipes = 0
        while (swipes < 12 &&
            composeRule.onAllNodesWithTag("more_tab_explorer").fetchSemanticsNodes().isEmpty()
        ) {
            composeRule.onNodeWithTag("dashboard_screen").performTouchInput { swipeUp() }
            swipes++
        }
        composeRule.onNodeWithTag("more_tab_explorer").performClick()
        awaitTag("screen_workspace_explorer")

        // Flip the mode through Settings WHILE the journey is open.
        switchModeViaSettings(NavigationMode.SIDE)
        // THE CONTRACT: the re-shell is chrome-only — the CURRENT screen
        // (Settings, itself a secondary on top of the explorer) is still
        // the destination. PHASE 4 RESPONSIVE: at this compact width the
        // SIDE mode renders the DRAWER family (zero permanent width) with
        // its persistent TopBar recall.
        awaitTag("screen_settings")
        // CI round-5 (run 51811100582): the absence pin below raced the
        // flip's REAL async path (radio click → savePolicy on the IO scope
        // → the store's flow → the re-shell recomposition) — the same
        // load-order family MODES-01g documents below and modesD5 pinned on
        // the device side: on the CI runner's slow DataStore disk the write
        // lands AFTER the radio click's idle point, so the bottom
        // presentation was still composed at the probe's instant (the
        // whole gate's sole failure: "node main_bottom_nav must NOT be
        // composed", 0.268s — never a timeout). Observe the re-shell's
        // POSITIVE evidence first (the drawer family's persistent TopBar
        // recall — the exact MODES-06 idiom that stays green on CI), THEN
        // pin the bottom bar's absence: both compose in the SAME
        // recomposition, so the pin is deterministic once the recall is up.
        // No assertion is added, removed, or weakened — the observation
        // ORDER alone is corrected.
        awaitTag("btn_open_nav_drawer")
        assertTagAbsent("main_bottom_nav")

        // And the BACK STACK survived the mode switch: back pops to the
        // explorer (its entry source), then to المزيد — never home.
        pressSystemBack()
        awaitTag("screen_workspace_explorer")
        pressSystemBack()
        awaitTag("dashboard_screen")
        assertTagAbsent("home_screen")
    }

    // ------------------------------------------------------------------
    // §6.9 — From an open session to another screen and back: the SAME
    // session (in Side mode, with the panel on)
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "w900dp-h700dp")
    fun `MODES-08 an open session survives navigation away and back across a mode switch`() = runBlocking {
        // PHASE 4: 900dp for the space rule (see MODES-03).
        // Seed a REAL durable session before composing (the Home work
        // center's resume affordance opens it through the real UI row).
        val sessionId = seedSession()
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = true
            )
        )
        awaitTag("main_nav_rail")
        awaitTag("secondary_panel")
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("btn_home_resume_last").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("btn_home_resume_last").performClick()
        awaitTag("agent_studio_screen")
        assertEquals(sessionId, studioVm.state.value.activeSessionId)

        // Away to another top-level destination, then a MODE SWITCH with
        // the session open, then back to the chat tab.
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitTag("projects_screen")
        composeRule.onNodeWithTag("btn_sidebar_collapse").performClick()
        awaitTag("btn_sidebar_expand")
        composeRule.onNodeWithTag("nav_tab_chat").performClick()
        awaitTag("agent_studio_screen")

        // THE CONTRACT: the SAME conversation — no new instance, no lost
        // session, across the navigation AND the panel/bar collapse.
        assertEquals(
            "the chat must return to the SAME session across the mode-aware journey",
            sessionId,
            studioVm.state.value.activeSessionId
        )
    }

    // ------------------------------------------------------------------
    // §6.10 — No stale secondary resurrects after tab switches across a
    // mode switch
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h891dp")
    fun `MODES-09 no stale secondary resurrects after tab switches across a mode switch`() {
        composeShell()
        awaitTag("main_bottom_nav")
        // المزيد → المستكشف (a secondary over the more tab)…
        composeRule.onNodeWithTag("nav_tab_more").performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("dashboard_screen").fetchSemanticsNodes().isNotEmpty()
        }
        var swipes = 0
        while (swipes < 12 &&
            composeRule.onAllNodesWithTag("more_tab_explorer").fetchSemanticsNodes().isEmpty()
        ) {
            composeRule.onNodeWithTag("dashboard_screen").performTouchInput { swipeUp() }
            swipes++
        }
        composeRule.onNodeWithTag("more_tab_explorer").performClick()
        awaitTag("screen_workspace_explorer")
        // …switch to ANOTHER tab (the secondary chain is discarded)…
        composeRule.onNodeWithTag("nav_tab_home").performClick()
        awaitTag("home_screen")
        // …switch the MODE through Settings (a secondary over home)…
        switchModeViaSettings(NavigationMode.BOTTOM)
        awaitTag("screen_settings")
        awaitTag("main_bottom_nav")
        pressSystemBack()
        awaitTag("home_screen")
        // …and return to المزيد: ITS OWN content only — the explorer
        // must NOT resurrect (Step 1's rule b holds across mode switches).
        composeRule.onNodeWithTag("nav_tab_more").performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("dashboard_screen").fetchSemanticsNodes().isNotEmpty()
        }
        assertTagAbsent("screen_workspace_explorer")
        assertTagAbsent("screen_settings")
    }

    // ------------------------------------------------------------------
    // §6.11 — No workspace / project / session context is lost while
    // switching modes
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h891dp")
    fun `MODES-10 workspace project and session context survive mode switches`() {
        runBlocking {
            val sessionId = seedSession()
            composeShell()
            awaitTag("main_bottom_nav")
            composeRule.waitUntil(timeoutMillis = 30_000) {
                composeRule.onAllNodesWithTag("btn_home_resume_last").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("btn_home_resume_last").performClick()
            awaitTag("agent_studio_screen")
            assertEquals(sessionId, studioVm.state.value.activeSessionId)

            // Snapshot the REAL context BEFORE the switches.
            val workspaceBefore = appContainer.workspaceRuntimeService.activeWorkspace.value?.id
            val projectBefore = projectsVm.state.value.currentProject?.id
            val sessionBefore = studioVm.state.value.activeSessionId

            // Switch modes twice (through the REAL Settings surface).
            // PHASE 4 RESPONSIVE: at this compact width the SIDE mode
            // renders the drawer family (the persistent recall stands in
            // for the docked bar).
            switchModeViaSettings(NavigationMode.SIDE)
            // Await the async re-shell FIRST (the write travels the store
            // flow), THEN pin the side-bar presentation's chrome.
            awaitTag("btn_open_nav_drawer")
            assertTagAbsent("main_bottom_nav")
            switchModeViaSettings(NavigationMode.BOTTOM)
            awaitTag("main_bottom_nav")

            // THE CONTRACT: the workspace, the project binding and the open
            // session are all untouched by the shell re-shells.
            assertEquals(workspaceBefore, appContainer.workspaceRuntimeService.activeWorkspace.value?.id)
            assertEquals(
                projectBefore,
                projectsVm.state.value.currentProject?.id
            )
            assertEquals(sessionBefore, studioVm.state.value.activeSessionId)
            // The CURRENT destination is the Settings surface (it was
            // opened on top of the chat to flip the modes); back pops to
            // the chat — THE SAME session, its entry source intact.
            composeRule.onNodeWithTag("screen_settings").assertIsDisplayed()
            pressSystemBack()
            awaitTag("agent_studio_screen")
            assertEquals(
                "the chat must still hold the SAME session after the mode switches",
                sessionBefore,
                studioVm.state.value.activeSessionId
            )
        }
    }

    // ------------------------------------------------------------------
    // PHASE 4 (workspace geometry) — the §10.B real-interaction width
    // pins and the §10.C width-change sequence over ONE living composition
    // ------------------------------------------------------------------

    /**
     * Asserts the tag's REAL rendered width in dp (through the semantics
     * node's bounds-in-root width and the live density) — the actual
     * geometry the Phase 4 space rule computes with, proven on the REAL
     * component (never a mocked width).
     */
    private fun assertTagWidthDp(tag: String, expectedDp: Int) {
        val density = composeRule.activity.resources.displayMetrics.density
        val bounds = composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        val widthPx = bounds.width
        val expectedPx = expectedDp * density
        assertTrue(
            "$tag must render $expectedDp dp wide (expected ~$expectedPx px at density $density, got $widthPx px)",
            kotlin.math.abs(widthPx - expectedPx) <= 2f
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "w900dp-h700dp")
    fun `MODES-11 the primary collapse click changes the REAL rendered width 220dp to 80dp and back - with the preference saved`() {
        // §10.B: not just the toggle's existence — the CLICK moves the bar's
        // actual width from 220dp to 80dp (the dimensions the space rule
        // uses), the stored preference round-trips through the REAL store,
        // and the current screen never leaves.
        composeShell(preset = NavigationSettings.DEFAULT.copy(mode = NavigationMode.SIDE))
        awaitTag("main_nav_rail")
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitTag("projects_screen")
        // Expanded: the REAL 220dp width.
        assertTagWidthDp("main_nav_rail", 220)
        // Collapse: the real click → the REAL 80dp width, the preference
        // saved TRUE through the store (bounded wait — the write is async).
        composeRule.onNodeWithTag("btn_sidebar_collapse").performClick()
        awaitTag("btn_sidebar_expand")
        assertTagWidthDp("main_nav_rail", 80)
        runBlocking {
            withTimeout(30_000) { navStore.settings.first { it.primarySidebarCollapsed } }
        }
        composeRule.onNodeWithTag("projects_screen").assertIsDisplayed()
        // Expand back: the REAL 220dp width again, the preference FALSE.
        composeRule.onNodeWithTag("btn_sidebar_expand").performClick()
        awaitTag("btn_sidebar_collapse")
        assertTagWidthDp("main_nav_rail", 220)
        runBlocking {
            withTimeout(30_000) { navStore.settings.first { !it.primarySidebarCollapsed } }
        }
        composeRule.onNodeWithTag("projects_screen").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w900dp-h700dp")
    fun `MODES-11b the secondary collapse click changes the panel's REAL width 264dp to 56dp - independent of the primary`() {
        // §10.B: the panel's own real width 264dp → 56dp through the real
        // click, its preference saved independently, and the primary bar
        // never moves with it.
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = true
            )
        )
        awaitTag("secondary_panel")
        assertTagWidthDp("secondary_panel", 264)
        assertTagWidthDp("main_nav_rail", 220)
        // The panel's own collapse: 264 → 56, the preference saved TRUE.
        composeRule.onNodeWithTag("btn_secondary_collapse").performClick()
        awaitTag("btn_secondary_expand")
        assertTagWidthDp("secondary_panel", 56)
        runBlocking {
            withTimeout(30_000) { navStore.settings.first { it.secondaryPanelCollapsed } }
        }
        // INDEPENDENCE: the primary bar's width (and preference) are
        // untouched by the panel's toggle.
        assertTagWidthDp("main_nav_rail", 220)
        runBlocking {
            assertFalse("the primary's preference must stay expanded", navStore.loadSettings().primarySidebarCollapsed)
        }
        // Expand back: 56 → 264 through the real click.
        composeRule.onNodeWithTag("btn_secondary_expand").performClick()
        awaitTag("btn_secondary_collapse")
        assertTagWidthDp("secondary_panel", 264)
        runBlocking {
            withTimeout(30_000) { navStore.settings.first { !it.secondaryPanelCollapsed } }
        }
    }

    @Test
    @Config(sdk = [36], qualifiers = "w1024dp-h900dp")
    fun `MODES-12 the §10-C width-change sequence - the panel hides by space and returns with every preference intact`() {
        // THE §10.C sequence, over the SAME Activity and the SAME
        // composition: the harness Box's width state IS the shell's actual
        // constraint width. NOTE the pin this also proves: the window's
        // configuration width stays 1024dp for the WHOLE test — if the
        // shell still decided from LocalConfiguration.screenWidthDp the
        // panel would NEVER hide at 620dp (1024 − 220 − 264 = 540 ≥ 360);
        // it hides BECAUSE the shell measures the actual 620dp constraints
        // («عدم خلط العرض الفعلي بقياس النافذة النظري»).
        val widthState = mutableStateOf(900)
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(mode = NavigationMode.SIDE),
            shellWidthDpState = widthState
        )
        // 1. A non-Home destination through the real journey: المزيد → المستكشف.
        awaitTag("main_nav_rail")
        composeRule.onNodeWithTag("nav_tab_more").performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("dashboard_screen").fetchSemanticsNodes().isNotEmpty()
        }
        var swipes = 0
        while (swipes < 12 &&
            composeRule.onAllNodesWithTag("more_tab_explorer").fetchSemanticsNodes().isEmpty()
        ) {
            composeRule.onNodeWithTag("dashboard_screen").performTouchInput { swipeUp() }
            swipes++
        }
        composeRule.onNodeWithTag("more_tab_explorer").performClick()
        awaitTag("screen_workspace_explorer")

        // 2. Enable the secondary panel through the REAL Settings switch
        //    (the exact user path — the write travels the store → flow →
        //    same-composition re-shell). The switch rows live INSIDE the
        //    collapsible navigation category — collapsed by default — so
        //    expand it exactly the way switchModeViaSettings reveals the
        //    radios (the guard keeps an already-expanded category open).
        //    The switch's OWN toggleable node is the tap target (the row
        //    itself is not clickable — the device suite's idiom).
        composeRule.onNodeWithTag("btn_open_settings").performClick()
        awaitTag("screen_settings")
        if (composeRule.onAllNodesWithTag("switch_secondary_enabled").fetchSemanticsNodes().isEmpty()) {
            composeRule.onNodeWithTag("settings_cat_navigation").performScrollTo().performClick()
        }
        composeRule.onNodeWithTag("switch_secondary_enabled").performScrollTo()
        composeRule.onNodeWithTag("switch_secondary_enabled")
            .onChildren()
            .filterToOne(isToggleable())
            .performClick()
        // 3. The scenario's form: the panel EXPANDED (secondaryPanelCollapsed
        //    stays false — its default).
        // Back to the explorer (settings closes) — the journey continues.
        pressSystemBack()
        awaitTag("screen_workspace_explorer")

        // 4. The width ALLOWS the panel: 900dp (C = 900 − 220 − 264 = 416
        //    ≥ 360) — the panel is visible with the journey open.
        awaitTag("secondary_panel")
        assertTagWidthDp("main_nav_rail", 220)

        // 5. Shrink to 620dp → C = 620 − 220 − 264 = 136 < 320 → the panel
        //    hides ALONE; the primary bar stays (its 220dp untouched).
        composeRule.runOnIdle { widthState.value = 620 }
        assertTagAbsent("secondary_panel")
        assertTagWidthDp("main_nav_rail", 220)

        // 6. The destination, the back stack and EVERY preference survived:
        //    the explorer is still the composed destination (never disposed).
        composeRule.onNodeWithTag("screen_workspace_explorer").assertIsDisplayed()
        runBlocking {
            val stored = navStore.loadSettings()
            assertEquals(NavigationMode.SIDE, stored.mode)
            assertTrue(
                "the space hide must never rewrite the enable flag (§7)",
                stored.secondaryPanelEnabled
            )
            assertFalse("the panel's own collapse preference is untouched", stored.secondaryPanelCollapsed)
            assertFalse("the primary's preference is untouched", stored.primarySidebarCollapsed)
        }

        // 7. Widen the window again → 8. the panel RETURNS per the SAME
        //    stored preferences (the restore contract).
        composeRule.runOnIdle { widthState.value = 900 }
        awaitTag("secondary_panel")
        assertTagWidthDp("secondary_panel", 264)

        // And the back stack survived the whole resize cycle: back from the
        // explorer pops to its entry source (المزيد), never home.
        pressSystemBack()
        awaitTag("dashboard_screen")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w1024dp-h900dp")
    fun `MODES-12b the collapsed secondary strip fits a width the expanded form cannot - and still expands through the real control`() {
        // The §6 row-2 semantics live: at 620dp the EXPANDED panel cannot
        // fit (136 < 320) but the COLLAPSED strip can (620 − 220 − 56 =
        // 344 ≥ 320) — the space rule respects the panel's OWN form.
        val widthState = mutableStateOf(900)
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = true,
                secondaryPanelCollapsed = true
            ),
            shellWidthDpState = widthState
        )
        awaitTag("main_nav_rail")
        awaitTag("secondary_panel")
        assertTagWidthDp("secondary_panel", 56)
        // Shrink to 620dp: the strip still fits (C = 344 ≥ 320) — the panel
        // does NOT hide, and the current screen keeps its state.
        composeRule.runOnIdle { widthState.value = 620 }
        awaitTag("secondary_panel")
        assertTagWidthDp("secondary_panel", 56)
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()
        // Widen back and expand through the REAL control: 56 → 264.
        composeRule.runOnIdle { widthState.value = 900 }
        composeRule.onNodeWithTag("btn_secondary_expand").performClick()
        awaitTag("btn_secondary_collapse")
        assertTagWidthDp("secondary_panel", 264)
    }

    // ------------------------------------------------------------------
    // PHASE 4 RESPONSIVE WORKSPACE — the drawer / hidden / overlay matrix
    // (the mission's §2/§7: full hide with persistent recall, the overlay
    // layers, back-closes-topmost, tap-outside closes, independence, and
    // the screens' survival through every layer cycle)
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h891dp")
    fun `MODES-13 compact SIDE drawer - the scrim tap and Back close it before any navigation`() {
        // §2.1/§7: the scrim closes the drawer; Back closes the drawer
        // BEFORE the navigation back («زر Back يغلقها قبل الرجوع إلى وجهة
        // سابقة»); and a real destination is reachable behind the closed
        // drawer again.
        composeShell(preset = NavigationSettings.DEFAULT.copy(mode = NavigationMode.SIDE))
        awaitTag("btn_open_nav_drawer")
        // Navigate somewhere real first so Back has a destination to pop.
        composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
        awaitTag("nav_drawer_panel")
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitTag("projects_screen")

        // Reopen the drawer: the scrim is composed and the content behind
        // is untouchable while it stands.
        composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
        awaitTag("nav_drawer_scrim")

        // BACK closes the DRAWER — NOT the projects screen (the layer
        // outranks the navigation back; the destination stays composed).
        pressSystemBack()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("nav_drawer_panel").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag("projects_screen").assertIsDisplayed()

        // And the real navigation back works again after the layers closed.
        pressSystemBack()
        awaitTag("home_screen")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w840dp-h600dp")
    fun `MODES-14 the wide sidebar fully hides to ZERO width and docks back with every preference intact`() {
        // §2.1 at ≥600dp: the HIDDEN state — the bar's reserved width goes
        // to ZERO (the workspace reclaims it), the persistent TopBar menu
        // button appears, and the drawer's dock affordance re-anchors the
        // SAME docked form (the stored preferences are never rewritten).
        composeShell(preset = NavigationSettings.DEFAULT.copy(mode = NavigationMode.SIDE))
        awaitTag("main_nav_rail")
        assertTagWidthDp("main_nav_rail", 220)
        // Navigate somewhere real first — the screen must survive every
        // layer cycle.
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitTag("projects_screen")

        // THE FULL HIDE: the bar disappears COMPLETELY (no 80dp strip), the
        // workspace takes the full width, and the recall button appears.
        composeRule.onNodeWithTag("btn_sidebar_hide").performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("main_nav_rail").fetchSemanticsNodes().isEmpty()
        }
        awaitTag("btn_open_nav_drawer")
        composeRule.onNodeWithTag("projects_screen").assertIsDisplayed()

        // The transient hide NEVER rewrites the stored preferences.
        runBlocking {
            val stored = navStore.loadSettings()
            assertFalse("the stored expanded preference must survive the hide", stored.primarySidebarCollapsed)
            assertEquals(NavigationMode.SIDE, stored.mode)
        }

        // The recall opens the DRAWER; the dock affordance re-anchors the
        // bar at its docked 220dp form; the same screen is still composed.
        composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
        awaitTag("nav_drawer_panel")
        awaitTag("btn_sidebar_dock")
        composeRule.onNodeWithTag("btn_sidebar_dock").performClick()
        awaitTag("main_nav_rail")
        assertTagWidthDp("main_nav_rail", 220)
        composeRule.onNodeWithTag("projects_screen").assertIsDisplayed()
        // The bar itself stays usable for navigation after the dock.
        composeRule.onNodeWithTag("nav_tab_home").performClick()
        awaitTag("home_screen")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w700dp-h900dp")
    fun `MODES-15 the secondary overlay - user-invoked only - never steals workspace width - back and scrim close it`() {
        // §2.2 at a width where the panel cannot dock: the enabled panel
        // becomes overlay-ELIGIBLE; the TopBar recall opens it as the
        // END-side layer; the workspace never loses width; Back and the
        // scrim close it; the destination is unchanged through the cycle.
        // 700dp is below the dock threshold (C = 700 − 220 − 264 = 216 <
        // 320) — the overlay is the honest offer there.
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = true
            )
        )
        awaitTag("main_nav_rail")
        // The panel is NOT docked (the space rule) — but the recall is.
        assertTagAbsent("secondary_panel")
        awaitTag("btn_open_secondary_panel")
        // Navigate somewhere real first — the screen must survive the layer.
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitTag("projects_screen")

        // Open the overlay: the layer renders WITHOUT reserving any width
        // (the docked rail keeps its exact 220dp — the workspace is not
        // squeezed by the overlay).
        composeRule.onNodeWithTag("btn_open_secondary_panel").performClick()
        awaitTag("secondary_overlay_panel")
        awaitTag("secondary_overlay_scrim")
        assertTagWidthDp("main_nav_rail", 220)
        composeRule.onNodeWithTag("projects_screen").assertIsDisplayed()

        // BACK closes the TOPMOST layer (the overlay) — the destination is
        // untouched, and the navigation back is NOT consumed.
        pressSystemBack()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("secondary_overlay_panel").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag("projects_screen").assertIsDisplayed()

        // Reopen and close through the scrim tap («النقر خارجها يغلقها»).
        composeRule.onNodeWithTag("btn_open_secondary_panel").performClick()
        awaitTag("secondary_overlay_scrim")
        composeRule.onNodeWithTag("secondary_overlay_scrim").performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("secondary_overlay_panel").fetchSemanticsNodes().isEmpty()
        }
        // And the real navigation back still works afterwards.
        pressSystemBack()
        awaitTag("home_screen")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w900dp-h700dp")
    fun `MODES-15b the docked secondary panel fully hides and restores with every preference intact`() {
        // §2.2: the user can hide the panel without any reserved width
        // left; the stored enable/collapse preferences are independent of
        // the momentary visibility; the TopBar recall re-docks it.
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = true
            )
        )
        awaitTag("secondary_panel")
        assertTagWidthDp("secondary_panel", 264)
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitTag("projects_screen")

        // The panel's own HIDE affordance: zero reserved width.
        composeRule.onNodeWithTag("btn_secondary_hide").performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("secondary_panel").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag("projects_screen").assertIsDisplayed()
        // The stored preferences are INDEPENDENT of the transient hide.
        runBlocking {
            val stored = navStore.loadSettings()
            assertTrue("the stored enable preference must survive the hide", stored.secondaryPanelEnabled)
            assertFalse("the stored expanded preference must survive the hide", stored.secondaryPanelCollapsed)
        }

        // The TopBar recall re-DOCKS the panel (900dp has the space) with
        // the same stored form (264dp).
        awaitTag("btn_open_secondary_panel")
        composeRule.onNodeWithTag("btn_open_secondary_panel").performClick()
        awaitTag("secondary_panel")
        assertTagWidthDp("secondary_panel", 264)
        composeRule.onNodeWithTag("projects_screen").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w900dp-h700dp")
    fun `MODES-16 the two panels hide and restore fully independently of each other`() {
        // §2.3: hiding the primary never touches the secondary (and vice
        // versa) — width, visibility and preferences all independent.
        composeShell(
            preset = NavigationSettings.DEFAULT.copy(
                mode = NavigationMode.SIDE,
                secondaryPanelEnabled = true
            )
        )
        awaitTag("main_nav_rail")
        awaitTag("secondary_panel")

        // Hide the PRIMARY only: the secondary keeps its docked 264dp and
        // its visibility — only the primary's width returns to the workspace.
        composeRule.onNodeWithTag("btn_sidebar_hide").performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("main_nav_rail").fetchSemanticsNodes().isEmpty()
        }
        assertTagWidthDp("secondary_panel", 264)
        runBlocking {
            val stored = navStore.loadSettings()
            assertFalse(stored.primarySidebarCollapsed)
            assertTrue(stored.secondaryPanelEnabled)
        }

        // Restore the primary through the drawer's dock affordance; then
        // hide the SECONDARY only — the primary keeps its 220dp.
        composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
        awaitTag("nav_drawer_panel")
        composeRule.onNodeWithTag("btn_sidebar_dock").performClick()
        awaitTag("main_nav_rail")
        assertTagWidthDp("main_nav_rail", 220)

        composeRule.onNodeWithTag("btn_secondary_hide").performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("secondary_panel").fetchSemanticsNodes().isEmpty()
        }
        assertTagWidthDp("main_nav_rail", 220)
        runBlocking {
            val stored = navStore.loadSettings()
            assertFalse(stored.primarySidebarCollapsed)
            assertTrue(stored.secondaryPanelEnabled)
        }
    }

    @Test
    @Config(sdk = [36], qualifiers = "w840dp-h600dp")
    fun `MODES-17 adaptive EXPANDED respects the collapse preference - the control is live and writes the store`() {
        // The mission's EXPANDED rule: «إظهار Rail أو Sidebar وفق
        // التفضيلات والمساحة». At ≥840dp the stored preference is live for
        // ADAPTIVE: the default EXPANDED form renders 220dp with a working
        // control; collapsing writes the preference and lands on the real
        // 80dp rail; expanding restores 220dp.
        composeShell() // default ADAPTIVE, stored expanded preference
        awaitTag("main_nav_rail")
        assertTagWidthDp("main_nav_rail", 220)
        composeRule.onNodeWithTag("btn_sidebar_collapse").performClick()
        awaitTag("btn_sidebar_expand")
        assertTagWidthDp("main_nav_rail", 80)
        runBlocking {
            withTimeout(30_000) { navStore.settings.first { it.primarySidebarCollapsed } }
        }
        composeRule.onNodeWithTag("btn_sidebar_expand").performClick()
        awaitTag("btn_sidebar_collapse")
        assertTagWidthDp("main_nav_rail", 220)
        runBlocking {
            withTimeout(30_000) { navStore.settings.first { !it.primarySidebarCollapsed } }
        }
    }

    // ------------------------------------------------------------------
    // Helpers (the NavigationShellTest seeding precedents)
    // ------------------------------------------------------------------

    private suspend fun seedSession(): String {
        appContainer.workspaceRuntimeService.awaitActiveWorkspaceId(timeoutMs = 90_000)
            ?: error("workspace runtime never became active — bootstrap did not complete")
        val ws = appContainer.workspaceRuntimeService.activeWorkspace.value
            ?: error("active workspace mirror missing after await")
        val service = com.example.application.session.ConversationSessionService(
            repository = com.example.infrastructure.persistence.repository.RoomConversationSessionRepository(
                database = appContainer.database,
                sessionDao = appContainer.database.conversationSessionDao(),
                turnDao = appContainer.database.conversationTurnDao()
            ),
            workspaceIdProvider = { ws.id }
        )
        return service.createSession(
            mode = com.example.domain.core.session.ChatMode.QUICK_CHAT,
            workspaceId = ws.id,
            projectId = ws.activeProjectId.takeIf { it > 0L }
        ).id.value
    }
}
