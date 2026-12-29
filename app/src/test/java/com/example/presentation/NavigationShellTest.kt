package com.example.presentation

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.example.R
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
import com.example.presentation.ui.navigation.NavWidthClass
import com.example.presentation.ui.navigation.WorkspaceRoutes
import com.example.presentation.ui.navigation.navWidthClassForWidthDp
import com.example.presentation.ui.navigation.topLevelDestinations
import com.example.presentation.viewmodel.ActivityViewModel
import com.example.application.session.ConversationSessionService
import com.example.application.execution.ExecutionContextCodec
import com.example.domain.core.agent.AgentId
import com.example.domain.core.agent.AgentRole
import com.example.domain.core.execution.CanonicalExecutionContext
import com.example.domain.core.session.ChatMode
import com.example.domain.core.task.TaskId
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import com.example.ui.theme.MyApplicationTheme
import com.example.infrastructure.persistence.entities.TaskEntity
import com.example.infrastructure.persistence.entities.KnowledgeDocumentEntity
import com.example.infrastructure.persistence.repository.RoomConversationSessionRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * ============================================================================
 * NavigationShellTest — the navigation semantics suite (UI Design Closure,
 * phases B/C — the package's explicit test requirements)
 * ============================================================================
 *
 * The FIRST compose coverage of the full app shell, over the PRODUCTION
 * wiring: one REAL AppContainer (the exact factories MainActivity uses —
 * no service stubbing, the repo's standing test contract) and every
 * feature ViewModel created through its production factory.
 *
 * Pins (the package's mandated regressions):
 *
 *  1. ICON DEDUPLICATION (D-03/D-04): the ONE taxonomy's five destinations
 *     carry five DISTINCT icons (Home no longer shares Psychology with
 *     Chat; Projects' open-folder is not the Explorer compass).
 *  2. THE PROJECTS ROUTE (D-01): tapping «المشاريع» opens the REAL
 *     projects surface — and the regression this route ever again opening
 *     the Tasks board MUST FAIL HERE (the package: "if PROJECTS →
 *     TasksScreen recurs without an explicit decision, new tests fail").
 *  3. MORE REACHABILITY: every secondary route the capability center
 *     advertises actually opens its real screen (no dead entries).
 *  4. THE ADAPTIVE SHELL (D-10): compact widths get the bottom bar, and
 *     medium/expanded widths get the rail (canonical 600/840dp M3
 *     breakpoints — the width-classifier is pinned too).
 *  5. THE HOME WORK CENTER (D-05): the shell's start destination is the
 *     work center with the honest context header and the new-session CTA.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class NavigationShellTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var appContainer: AppContainer
    private val studioSignalBus = MutableSharedFlow<StudioSignal>(extraBufferCapacity = 256)
    private val createdViewModels = mutableListOf<ViewModel>()

    // STEP 1 (navigation back-stack semantics): references into the SAME
    // production wiring buildAndCompose() creates — used by the NAV journey
    // assertions (session identity, workspace context). Never a second
    // instance: the assertions read the exact VMs the shell composes on.
    private lateinit var mainVm: MainViewModel
    private lateinit var studioVm: StudioViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        appContainer = AppContainer(context)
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
        // CROSS-TEST ISOLATION (the documented process-death pattern):
        // AppDatabase.getInstance is a JVM-level singleton that OUTLIVES each
        // Robolectric test environment. Without closing the shared DB and
        // resetting the singleton, every LATER test in the same JVM inherits
        // a database bound to a DEAD environment — its first query never
        // lands and compose waitUntil calls time out. Production never does
        // this (one open DB per process); the test JVM must.
        //
        // STEP 1 FINAL STABILIZATION (Workstream B — the UncaughtExceptionsBeforeTest
        // fix): every container-owned scope is now a CHILD of applicationScope
        // (the container passes it to every service and DataStore it builds —
        // see AppContainer.applicationScope's ownership doc). The teardown
        // therefore cancels EVERY coroutine the container owns — and JOINs the
        // scope's Job before the DB close, so no still-cancelling coroutine
        // (telemetry/audit writers, the workspace-runtime collectors, DataStore
        // actors) can land a write on the already-closed shared DB. A leaked
        // uncaught exception from that window was collected process-wide by
        // kotlinx-coroutines-test and re-attributed to whichever unrelated
        // test ran next ("NavigationShellTest > expanded widths get the side
        // NavigationRail — UncaughtExceptionsBeforeTest" in CI). The join is
        // deterministic waiting (not a sleep/timeout): a cancelled scope's
        // children complete promptly, and a scope that could NOT complete
        // would be a real leak worth failing on.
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

    /** Creates a VM through its PRODUCTION factory (never a stub). */
    private inline fun <reified T : ViewModel> vm(factory: androidx.lifecycle.ViewModelProvider.Factory): T {
        val created = factory.create(T::class.java)
        createdViewModels.add(created)
        return created
    }

    private fun buildAndCompose() {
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
        // STEP 1: keep the production references for the NAV assertions.
        mainVm = main
        studioVm = studio

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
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
                        // STEP 1 (NAV-03): the execution center's PRODUCTION
                        // per-taskId VM factory — the exact wiring MainActivity
                        // passes, so EXECUTION_DETAIL composes the real screen
                        // (without it the route renders its honest not-found
                        // branch and the journey cannot be asserted).
                        executionDetailViewModelFactory = { taskId ->
                            ExecutionDetailViewModelFactory(appContainer, taskId)
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        // Await the REAL bootstrap (the failure gate must NOT be showing).
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("bootstrap_failure_gate").fetchSemanticsNodes().isEmpty()
        }
    }

    // ------------------------------------------------------------------
    // 1. Icon deduplication (taxonomy-level pin)
    // ------------------------------------------------------------------

    @Test
    fun `the five primary destinations carry five DISTINCT icons`() {
        val icons = topLevelDestinations.map { it.icon }
        assertEquals(5, topLevelDestinations.size)
        // Material icon singletons: reference equality IS icon identity.
        assertEquals("icon duplication in the bottom-bar taxonomy (D-03)", 5, icons.distinct().size)
        // Home must not be the Chat icon (D-03: both were Psychology), and
        // Projects must not be the plain Folder family glyph (D-04: the
        // quick-links collision) — the two documented collisions.
        val home = topLevelDestinations.first { it.route == WorkspaceRoutes.HOME }
        val chat = topLevelDestinations.first { it.route == WorkspaceRoutes.STUDIO }
        val projects = topLevelDestinations.first { it.route == WorkspaceRoutes.PROJECTS }
        assertNotEquals(home.icon, chat.icon)
        assertNotEquals(projects.icon, Icons.Default.Folder)
        // And the pinned identity is exactly the deduplicated set.
        assertEquals(Icons.Default.Home, home.icon)
        assertEquals(Icons.AutoMirrored.Filled.Chat, chat.icon)
        assertEquals(Icons.Default.FolderOpen, projects.icon)
    }

    @Test
    fun `the width classifier follows the canonical M3 breakpoints`() {
        assertEquals(NavWidthClass.COMPACT, navWidthClassForWidthDp(411))
        assertEquals(NavWidthClass.COMPACT, navWidthClassForWidthDp(599))
        assertEquals(NavWidthClass.MEDIUM, navWidthClassForWidthDp(600))
        assertEquals(NavWidthClass.MEDIUM, navWidthClassForWidthDp(839))
        assertEquals(NavWidthClass.EXPANDED, navWidthClassForWidthDp(840))
        assertEquals(NavWidthClass.EXPANDED, navWidthClassForWidthDp(1280))
    }

    // ------------------------------------------------------------------
    // 2. The PROJECTS regression guard (D-01)
    // ------------------------------------------------------------------

    @Test
    fun `tapping المشاريع opens the REAL projects surface - never the Tasks board`() {
        buildAndCompose()

        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("projects_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("projects_screen").assertIsDisplayed()

        // THE REGRESSION GUARD (the package's explicit mandate): if the
        // PROJECTS destination ever opens TasksScreen again — without an
        // explicit product decision — this assertion FAILS the suite.
        assertTrue(
            "PROJECTS must never open the Tasks board again (D-01 regression)",
            composeRule.onAllNodesWithTag("screen_tasks_workflows").fetchSemanticsNodes().isEmpty()
        )
    }

    // ------------------------------------------------------------------
    // 3. The Home work center (D-05)
    // ------------------------------------------------------------------

    @Test
    fun `the shell starts on the work center with the honest context and CTA`() {
        buildAndCompose()

        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("home_context_header").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_home_new_session").assertIsDisplayed()
        composeRule.onNodeWithTag("home_project_card").assertIsDisplayed()
    }

    // ------------------------------------------------------------------
    // 4. More reachability — every advertised route opens its real screen
    // ------------------------------------------------------------------

    @Test
    fun `every المزيد route opens its advertised real screen`() {
        buildAndCompose()

        val routes = listOf(
            "more_tab_explorer" to "screen_workspace_explorer",
            "more_tab_knowledge" to "screen_knowledge_rag",
            "more_tab_files" to "files_workspace_screen",
            "more_tab_tasks" to "screen_tasks_workflows",
            "more_tab_providers" to "providers_screen",
            "more_tab_decision" to "screen_decision_intelligence",
            "more_tab_radar" to "screen_radar_evolution",
            "more_tab_governance" to "governance_screen",
            "more_tab_extensions" to "screen_extensions",
            "more_tab_settings" to "screen_settings"
        )
        routes.forEach { (entryTag, screenTag) ->
            composeRule.onNodeWithTag("nav_tab_more").performClick()
            composeRule.waitUntil(timeoutMillis = 30_000) {
                composeRule.onAllNodesWithTag("dashboard_screen").fetchSemanticsNodes().isNotEmpty()
            }
            // Lazy grids only compose VISIBLE cards. PHASE 6 (P6-2 defect,
            // proven with a scratch probe in THIS environment): a swiped
            // gesture is structurally unreliable for the compact 64dp rows
            // — one full-height swipe FLINGS this short grid from its top
            // clamp to its bottom clamp, and middle rows (e.g.
            // more_tab_radar / more_tab_providers under LEGACY metrics) sit
            // in the composition GAP between the two clamped settled sets.
            // The deterministic instrument is the GRID ITSELF: the product
            // tags the scrollable (more_grid) and performScrollToNode walks
            // the lazy axis step by step — no fling physics, no gap.
            composeRule.onNodeWithTag("more_grid")
                .performScrollToNode(hasTestTag(entryTag))
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(entryTag).performClick()
            composeRule.waitUntil(timeoutMillis = 30_000) {
                composeRule.onAllNodesWithTag(screenTag).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(screenTag).assertIsDisplayed()
        }
    }

    // ------------------------------------------------------------------
    // 5. The adaptive shell (D-10)
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h891dp")
    fun `compact widths get the bottom NavigationBar`() {
        buildAndCompose()
        composeRule.onNodeWithTag("main_bottom_nav").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("main_nav_rail").fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Config(sdk = [36], qualifiers = "w840dp-h600dp")
    fun `expanded widths get the side NavigationRail`() {
        buildAndCompose()
        composeRule.onNodeWithTag("main_nav_rail").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("main_bottom_nav").fetchSemanticsNodes().isEmpty())
        // The rail navigates too: the five tabs are reachable from it.
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("projects_screen").fetchSemanticsNodes().isNotEmpty()
        }
    }

    // ==================================================================
    // STEP 1 (navigation back-stack semantics & state restoration) —
    // the NAV acceptance matrix, over the SAME production wiring as the
    // suite above (one REAL AppContainer, every VM through its production
    // factory, the shell's own RTL wrap). Each test pins one journey from
    // the approved Back Navigation Contract:
    //
    //   NAV-01 back from a secondary returns to its ENTRY SOURCE
    //   NAV-02 back over the chat returns to the SAME conversation
    //   NAV-03 execution detail → back → the Tasks board that opened it
    //   NAV-04 a secondary over the Activity feed → back → the feed
    //   NAV-05 Settings → back → the screen that opened it (any context)
    //   NAV-06 top-level ⇄ secondary ⇄ top-level keeps tab state intact
    //   NAV-07 More → Explorer → other tab → More = MORE content (J10 guard)
    //   NAV-08 a transient layer closes without leaving the screen
    //   NAV-11 back at the app root = the platform default (no silent nav)
    //   NAV-12 repeated navigation — every back pops to its exact source
    //
    // The REAL system-back key on a device (and the layer-first ordering
    // through a Dialog's own window) is additionally pinned by
    // NavigationBackStackDeviceTest in the connected (androidTest) source
    // set — the JVM cannot replay key events through a Dialog window.
    // ==================================================================

    /** Drives the shell's REAL back path (the host activity's dispatcher). */
    private fun pressSystemBack() {
        composeRule.runOnIdle {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
    }

    /** Waits until a screen tag exists, then asserts it is displayed. */
    private fun awaitScreen(tag: String, timeout: Long = 30_000) {
        composeRule.waitUntil(timeoutMillis = timeout) {
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(tag).assertIsDisplayed()
    }

    private fun assertScreenAbsent(tag: String) {
        assertTrue(
            "screen $tag must NOT be composed",
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty()
        )
    }

    /** Opens «المزيد» then scrolls to and taps one of its advertised cards. */
    private fun openMoreAndTapEntry(entryTag: String, expectedScreenTag: String) {
        composeRule.onNodeWithTag("nav_tab_more").performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("dashboard_screen").fetchSemanticsNodes().isNotEmpty()
        }
        // P6-2: the grid's own programmatic scroll (the same deterministic
        // instrument as the journey loop — see the comment there).
        composeRule.onNodeWithTag("more_grid")
            .performScrollToNode(hasTestTag(entryTag))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(entryTag).performClick()
        awaitScreen(expectedScreenTag)
    }

    private suspend fun activeWorkspaceIdForSeeding(): String {
        // The runtime's own bootstrap-aware accessor (bounded wait): the
        // board/session flows scope on THIS id, so seeding must wait for
        // the workspace bootstrap to complete — never a DB guess.
        return appContainer.workspaceRuntimeService.awaitActiveWorkspaceId(timeoutMs = 90_000)
            ?: error("workspace runtime never became active — bootstrap did not complete")
    }

    /**
     * Seeds one REAL task row for the ACTIVE workspace through the
     * production DAO (the Tasks board's own data path) and returns its id.
     */
    private suspend fun seedTaskRow(taskId: String): String {
        val wsId = activeWorkspaceIdForSeeding()
        appContainer.database.taskDao().insertOrUpdateTask(
            TaskEntity(
                id = taskId,
                assignedAgentId = "seed_agent_nav",
                rawPrompt = "NAV seed row $taskId",
                lifecycleState = "RUNNING",
                autonomyPolicy = "STRICT",
                resultSummary = null,
                createdAtEpochMs = System.currentTimeMillis(),
                updatedAtEpochMs = System.currentTimeMillis(),
                workspaceId = wsId
            )
        )
        return taskId
    }

    /**
     * Seeds one REAL durable session through the production session service
     * (the same service the studio's own persistence uses) so the Home work
     * center's recent-sessions list can OPEN it via the real UI row.
     */
    private suspend fun seedSession(): String {
        // Await the runtime's OWN active workspace, then seed into its
        // BOUND project: the Home CTA's session list scopes by workspace
        // AND project (GAP-14) — a workspace-shared row (projectId = null)
        // is filtered out the moment the workspace binds its sandbox
        // project, which is exactly what bootstrap does.
        appContainer.workspaceRuntimeService.awaitActiveWorkspaceId(timeoutMs = 90_000)
            ?: error("workspace runtime never became active — bootstrap did not complete")
        val ws = appContainer.workspaceRuntimeService.activeWorkspace.value
            ?: error("active workspace mirror missing after await")
        val service = ConversationSessionService(
            repository = RoomConversationSessionRepository(
                database = appContainer.database,
                sessionDao = appContainer.database.conversationSessionDao(),
                turnDao = appContainer.database.conversationTurnDao()
            ),
            workspaceIdProvider = { ws.id }
        )
        return service.createSession(
            mode = ChatMode.QUICK_CHAT,
            workspaceId = ws.id,
            projectId = ws.activeProjectId.takeIf { it > 0L }
        ).id.value
    }

    @Test
    fun `NAV-01 back from Explorer returns to More with its state - never to home`() {
        buildAndCompose()
        // Journey J3: «المزيد» ← المستكشف ← رجوع → «المزيد» بحالته
        openMoreAndTapEntry("more_tab_explorer", "screen_workspace_explorer")
        pressSystemBack()
        awaitScreen("dashboard_screen")
        // THE CONTRACT: the entry source is More — the old popUpTo(start)
        // behavior dropped the user to home and must never come back.
        assertScreenAbsent("home_screen")
        assertScreenAbsent("screen_workspace_explorer")
    }

    /**
     * Seeds one REAL knowledge document (the knowledge surface's own
     * durable row — its listing flow reads exactly this table).
     */
    private suspend fun seedKnowledgeDoc(docId: String): String {
        val wsId = activeWorkspaceIdForSeeding()
        appContainer.database.knowledgeDocumentDao().insertOrUpdate(
            KnowledgeDocumentEntity(
                id = docId,
                workspaceId = wsId,
                title = "مستند اختبار NAV-08",
                sourceUri = "nav08://seed",
                content = "محتوى مستند الاختبار — لا يحتاج تجذئة لسلوك الحوار.",
                tagsJson = "[]",
                totalChunks = 0,
                totalTokensEstimated = 10,
                createdAtEpochMs = System.currentTimeMillis(),
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
        return docId
    }

    /**
     * CORRECTION ROUND (TN-06): seeds one REAL task row whose canonical
     * execution context carries a SOURCE SESSION — the exact shape the
     * execution center's «فتح المحادثة المصدر» affordance requires (the
     * context decodes with a sessionId AND a sessionTitle resolves from
     * the durable session table). Seeded through the production DAO +
     * the production codec, like every other seed in this suite.
     */
    private suspend fun seedTaskRowWithSourceSession(
        taskId: String,
        sessionId: String
    ): String {
        val wsId = activeWorkspaceIdForSeeding()
        appContainer.database.taskDao().insertOrUpdateTask(
            TaskEntity(
                id = taskId,
                assignedAgentId = "seed_agent_nav",
                rawPrompt = "TN-06 seed row $taskId",
                lifecycleState = "RUNNING",
                autonomyPolicy = "STRICT",
                resultSummary = null,
                createdAtEpochMs = System.currentTimeMillis(),
                updatedAtEpochMs = System.currentTimeMillis(),
                workspaceId = wsId,
                executionContextJson = ExecutionContextCodec.encode(
                    CanonicalExecutionContext(
                        executionId = "exec_$taskId",
                        taskId = TaskId(taskId),
                        workspaceId = wsId,
                        sessionId = sessionId,
                        agentId = AgentId("seed_agent_nav"),
                        agentRole = AgentRole.GENERAL_ASSISTANT
                    )
                )
            )
        )
        return taskId
    }

    /** Waits for a tag to exist, scrolls it into view, taps it. */
    private fun scrollToTagAndClick(tag: String) {
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(tag).performScrollTo().performClick()
    }

    @Test
    fun `NAV-02 back over the chat returns to the SAME conversation - never a new instance`() = runBlocking {
        // Seed BEFORE composing: the sessions list's initial load runs when
        // the VMs are created (not a live Room flow), so the row must be
        // durable first — the workspace bootstrap is awaited inside.
        val sessionId = seedSession()
        buildAndCompose()
        // Open the seeded session through the Home work center's REAL
        // resume-latest affordance (recentSessions.first() == the seeded
        // row on this fresh DB — the list renders lazily, the CTA does not).
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("btn_home_resume_last").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("btn_home_resume_last").performClick()
        awaitScreen("agent_studio_screen")
        assertNotNull("the opened session must be the durable one", studioVm.state.value.activeSessionId)
        assertEquals(sessionId, studioVm.state.value.activeSessionId)
        // Stack a secondary (Settings, from the TopBar — J11's hardest case)
        // on top of the chat, then come back.
        composeRule.onNodeWithTag("btn_open_settings").performClick()
        awaitScreen("screen_settings")
        pressSystemBack()
        awaitScreen("agent_studio_screen")
        // THE CONTRACT: the SAME conversation is restored — the studio VM's
        // active session is untouched by the navigation round trip (the
        // source entry stayed in the back stack, the VM is activity-scoped).
        assertEquals(
            "back must return to the SAME chat session (J6 contract)",
            sessionId,
            studioVm.state.value.activeSessionId
        )
        assertScreenAbsent("screen_settings")
    }

    @Test
    fun `NAV-03 back from Execution Detail returns to the Tasks board that opened it`() = runBlocking {
        buildAndCompose()
        val taskId = seedTaskRow("nav03_seed_task")
        // Journey J5: «المزيد» ← المهام ← صف المهمة ← تفاصيل ← onBack → لوحة المهام
        openMoreAndTapEntry("more_tab_tasks", "screen_tasks_workflows")
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("task_board_row_$taskId").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("task_board_row_$taskId").performScrollTo().performClick()
        awaitScreen("screen_execution_detail")
        // Back via the center's own back affordance (the production path).
        composeRule.onNodeWithTag("btn_execution_detail_back").performClick()
        awaitScreen("screen_tasks_workflows")
        // THE CONTRACT: the board is restored WITH its state — the seeded
        // row is still there (VM-owned data survived; the board re-enters
        // through its still-alive back-stack entry, not a cold instance).
        assertTrue(
            "the tasks board must still show its row after back (J5)",
            composeRule.onAllNodesWithTag("task_board_row_$taskId").fetchSemanticsNodes().isNotEmpty()
        )
        assertScreenAbsent("home_screen")
    }

    @Test
    fun `NAV-04 back from a secondary over the Activity feed returns to the Activity feed`() {
        buildAndCompose()
        // Journey J7 family: النشاط ← ثانوية ← رجوع → النشاط نفسه
        composeRule.onNodeWithTag("nav_tab_activity").performClick()
        awaitScreen("screen_unified_activity")
        composeRule.onNodeWithTag("btn_open_settings").performClick()
        awaitScreen("screen_settings")
        pressSystemBack()
        awaitScreen("screen_unified_activity")
        // THE CONTRACT: the entry source (the Activity feed) — not home.
        assertScreenAbsent("home_screen")
        assertScreenAbsent("screen_settings")
    }

    @Test
    fun `NAV-05 Settings opened from different contexts returns to each opener`() {
        buildAndCompose()
        // (a) from the HOME work center (TopBar)
        composeRule.onNodeWithTag("btn_open_settings").performClick()
        awaitScreen("screen_settings")
        pressSystemBack()
        awaitScreen("home_screen")

        // (b) from INSIDE a secondary (Explorer) — the J11 regression:
        // previously back dropped to home from EVERY context.
        openMoreAndTapEntry("more_tab_explorer", "screen_workspace_explorer")
        composeRule.onNodeWithTag("btn_open_settings").performClick()
        awaitScreen("screen_settings")
        pressSystemBack()
        awaitScreen("screen_workspace_explorer")
        assertScreenAbsent("home_screen")
    }

    @Test
    fun `NAV-06 top-level to secondary to top-level keeps every tab state intact`() {
        buildAndCompose()
        // home → more → explorer (secondary above the More tab)
        openMoreAndTapEntry("more_tab_explorer", "screen_workspace_explorer")
        // switch to the CHAT tab, then visit every other tab
        composeRule.onNodeWithTag("nav_tab_chat").performClick()
        awaitScreen("agent_studio_screen")
        composeRule.onNodeWithTag("nav_tab_more").performClick()
        awaitScreen("dashboard_screen")
        composeRule.onNodeWithTag("nav_tab_home").performClick()
        awaitScreen("home_screen")
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitScreen("projects_screen")
        composeRule.onNodeWithTag("nav_tab_activity").performClick()
        awaitScreen("screen_unified_activity")
        // THE CONTRACT: every tab shows ITS OWN content — no secondary
        // bleed, no stuck content from another destination.
        assertScreenAbsent("screen_workspace_explorer")
        assertScreenAbsent("dashboard_screen")
        assertScreenAbsent("home_screen")
    }

    @Test
    fun `NAV-07 More then Explorer then another tab then More shows MORE - the J10 guard`() {
        buildAndCompose()
        openMoreAndTapEntry("more_tab_explorer", "screen_workspace_explorer")
        composeRule.onNodeWithTag("nav_tab_chat").performClick()
        awaitScreen("agent_studio_screen")
        composeRule.onNodeWithTag("nav_tab_more").performClick()
        awaitScreen("dashboard_screen")
        // THE CONTRACT (the guarded fix this step must not regress): the
        // More tab restores ITS OWN state — the Explorer that was stacked
        // above it when the tab chain was closed must NOT resurrect.
        assertScreenAbsent("screen_workspace_explorer")
        // And the poisoned-era symptom cannot return: tapping More AGAIN
        // keeps showing More (never a silent no-op with Explorer content).
        composeRule.onNodeWithTag("nav_tab_more").performClick()
        awaitScreen("dashboard_screen")
        assertScreenAbsent("screen_workspace_explorer")
    }

    @Test
    fun `NAV-08 the delete-document dialog closes without leaving the knowledge screen`() = runBlocking {
        // Seed BEFORE composing: the knowledge listing loads from
        // persistence at VM init (on the workspace becoming active), so
        // the durable row must exist first.
        val docId = seedKnowledgeDoc("nav08_seed_doc")
        buildAndCompose()
        // Journey: «المزيد» ← قاعدة المعرفة ← حذف مستند ← الحوار (AlertDialog)
        // — a REAL window-based transient layer over the knowledge screen.
        openMoreAndTapEntry("more_tab_knowledge", "screen_knowledge_rag")
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("btn_delete_doc_$docId").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("btn_delete_doc_$docId").performScrollTo().performClick()
        // R-L4 (Phase 3, wave 4): the delete-document dialog's title moved
        // from the inline Arabic literal to the know_delete_doc_title
        // resource — which resolves ENGLISH under this suite's en-US test
        // locale (values-en), so the test must locate the SAME real node
        // through the SAME resource the dialog renders (the R-L4 precedent
        // NAV-08 already applies to action_cancel below). The journey and
        // assertion strength are unchanged: the node must exist, and after
        // cancel it must be gone — no timeout-arithmetic or assertion
        // weakening, only the honest resource-read of the rendered text.
        val deleteDocTitle = composeRule.activity.getString(R.string.know_delete_doc_title)
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithText(deleteDocTitle).fetchSemanticsNodes().isNotEmpty()
        }
        // THE CONTRACT (degree 1 of the back ladder): the layer's own
        // dismiss affordance (the localized action_cancel — «إلغاء» /
        // «Cancel») closes the DIALOG alone — the underlying destination
        // is not popped and not replaced. R-L4 (Phase 3, wave 1): the
        // shared ConfirmDialog's cancel label moved from the inline
        // literal to the action_cancel resource, so the test locates the
        // SAME real affordance through the SAME resource the dialog
        // renders — no assertion weakened (the node must still exist
        // and clicking it must still close the dialog).
        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.action_cancel)
        ).performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithText(deleteDocTitle).fetchSemanticsNodes().isEmpty()
        }
        awaitScreen("screen_knowledge_rag")
        assertScreenAbsent("home_screen")
        // The layer-first ordering for the REAL system-back key (and the
        // M3 sheet's window-level back handling, which the JVM dispatcher
        // path cannot replay) is pinned on-device by
        // NavigationBackStackDeviceTest (NAV-08).
    }

    @Test
    fun `NAV-11 back at the app root is the platform default - no silent navigation`() {
        buildAndCompose()
        awaitScreen("home_screen")
        // At the root [home] stack, NavController DISABLES its back callback
        // (destinationCountOnBackStack == 1 — verified against the
        // androidx.navigation 2.8.9 sources): system back falls through to
        // the Activity's default exit behavior. The strongest JVM-level
        // pin of TN-01: no callback of ours may consume/redirect back at
        // the root (a silent navigation to another destination).
        assertFalse(
            "no enabled back consumer at the app root (TN-01: no silent navigation)",
            composeRule.activity.onBackPressedDispatcher.hasEnabledCallbacks()
        )
        // Contrast: one level up the callback IS enabled (back pops).
        composeRule.onNodeWithTag("nav_tab_more").performClick()
        awaitScreen("dashboard_screen")
        assertTrue(
            "back must be armed again above the root",
            composeRule.activity.onBackPressedDispatcher.hasEnabledCallbacks()
        )
    }

    @Test
    fun `NAV-12 repeated navigation - every back pops to its exact source`() {
        buildAndCompose()
        // A long chain with a secondary-of-a-secondary and interleaved
        // TopBar settings — the ladder must unwind one rung at a time.
        openMoreAndTapEntry("more_tab_explorer", "screen_workspace_explorer")
        composeRule.onNodeWithTag("explorer_files").performScrollTo().performClick()
        awaitScreen("files_workspace_screen")
        pressSystemBack()
        awaitScreen("screen_workspace_explorer")
        pressSystemBack()
        awaitScreen("dashboard_screen")

        openMoreAndTapEntry("more_tab_knowledge", "screen_knowledge_rag")
        composeRule.onNodeWithTag("btn_open_settings").performClick()
        awaitScreen("screen_settings")
        pressSystemBack()
        awaitScreen("screen_knowledge_rag")
        pressSystemBack()
        awaitScreen("dashboard_screen")

        // Leaving the chain via a tab, then returning to the tab, restores
        // the TAB alone (NAV-07's guard once more, after heavy traffic) —
        // and no accumulation zombie from the whole journey remains.
        composeRule.onNodeWithTag("nav_tab_chat").performClick()
        awaitScreen("agent_studio_screen")
        composeRule.onNodeWithTag("nav_tab_more").performClick()
        awaitScreen("dashboard_screen")
        assertScreenAbsent("screen_workspace_explorer")
        assertScreenAbsent("screen_knowledge_rag")
        assertScreenAbsent("files_workspace_screen")
        assertScreenAbsent("screen_settings")
    }

    // ==================================================================
    // CORRECTION ROUND (Step 1 review fixes) — three defects the review
    // found in the first Step-1 cut, each pinned here over the SAME
    // production wiring as the NAV matrix above:
    //
    //   NAV-13  The HOME-parent secondary chain: leaving the Home tab
    //          discards the chain UNSAVED (Workstream C). Previously the
    //          discard was skipped when the parent was HOME, so the tab
    //          switch's popUpTo(start){saveState=true} saved the secondary
    //          as a segment keyed to HOME as well (androidx.navigation
    //          2.8.9 keys a non-inclusive saved pop to the pop target)
    //          — and the NEXT Home tab tap restored that segment on top
    //          of home: the journey Home → Explorer → Chat → Home
    //          resurrected Explorer instead of showing Home.
    //   TN-02   «محادثة جديدة» presses the REAL btn_home_new_session and
    //          proves a NEW session (Workstream D): the previous NAV-02
    //          only opened a PREVIOUS session — it never proved new-session
    //          creation.
    //   TN-06   Opening a session from Execution Detail returns to the
    //          SAME detail on back (Workstream B): the source entry must
    //          NOT be destroyed by the session open.
    // ==================================================================

    @Test
    fun `NAV-13 home secondary chain - leaving Home discards it unsaved and Home never resurrects it`() {
        buildAndCompose()
        // Home → Explorer: a SECONDARY pushed directly above HOME (the
        // quick-access link) — parent = HOME, the exact shape the old
        // special case exempted from the discard.
        scrollToTagAndClick("btn_home_explorer")
        awaitScreen("screen_workspace_explorer")
        assertScreenAbsent("home_screen")

        // Home → Explorer → CHAT tab: the switch itself lands on the chat.
        composeRule.onNodeWithTag("nav_tab_chat").performClick()
        awaitScreen("agent_studio_screen")
        assertScreenAbsent("screen_workspace_explorer")

        // Home → Explorer → Chat → HOME: the Home tab must show HOME —
        // the discarded Explorer must NOT resurrect via home's
        // restoreState (the poisoning the old HOME exemption allowed).
        composeRule.onNodeWithTag("nav_tab_home").performClick()
        awaitScreen("home_screen")
        assertScreenAbsent("screen_workspace_explorer")
        assertScreenAbsent("agent_studio_screen")

        // Home's own state is intact: the quick-access link still works
        // and opens Explorer FRESH (never a restored stale instance), and
        // back from it returns to the work center.
        scrollToTagAndClick("btn_home_explorer")
        awaitScreen("screen_workspace_explorer")
        pressSystemBack()
        awaitScreen("home_screen")
        assertScreenAbsent("screen_workspace_explorer")
    }

    @Test
    fun `NAV-13b tab cycling after a Home secondary chain - every tab shows its own content only`() {
        buildAndCompose()
        // Home → Explorer (secondary above HOME) → ANOTHER tab (Projects).
        scrollToTagAndClick("btn_home_explorer")
        awaitScreen("screen_workspace_explorer")
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitScreen("projects_screen")
        assertScreenAbsent("screen_workspace_explorer")

        // Cycling through the tabs AFTER the secondary chain existed:
        // each tab shows exactly its own content — no Explorer, and no
        // stale Chat resurrection where another tab was requested.
        composeRule.onNodeWithTag("nav_tab_chat").performClick()
        awaitScreen("agent_studio_screen")
        assertScreenAbsent("screen_workspace_explorer")
        composeRule.onNodeWithTag("nav_tab_more").performClick()
        awaitScreen("dashboard_screen")
        assertScreenAbsent("screen_workspace_explorer")
        assertScreenAbsent("agent_studio_screen")
        composeRule.onNodeWithTag("nav_tab_home").performClick()
        awaitScreen("home_screen")
        assertScreenAbsent("screen_workspace_explorer")
        assertScreenAbsent("dashboard_screen")
        // And the chat tab comes back as THE CHAT TAB (an intended
        // restore of its own state — never with Explorer above it).
        composeRule.onNodeWithTag("nav_tab_chat").performClick()
        awaitScreen("agent_studio_screen")
        assertScreenAbsent("screen_workspace_explorer")
    }

    @Test
    fun `TN-02 btn_home_new_session opens a NEW session - never a stale restore`() = runBlocking {
        // The PREVIOUS session: seeded durably and opened through the
        // Home work center's real resume affordance (the strongest
        // «previous session» state the app can be in).
        val oldSessionId = seedSession()
        buildAndCompose()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("btn_home_resume_last").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("btn_home_resume_last").performClick()
        awaitScreen("agent_studio_screen")
        assertEquals(oldSessionId, studioVm.state.value.activeSessionId)

        // Back to the work center, then THE REAL CTA: btn_home_new_session.
        pressSystemBack()
        awaitScreen("home_screen")
        composeRule.onNodeWithTag("btn_home_new_session").performClick()
        awaitScreen("agent_studio_screen")

        // A NEW session: the transient open has NO durable id yet (the
        // durable row is established at the first turn — CLOSURE P0-2),
        // so the previous session's id MUST be gone, and the transcript
        // must be EMPTY — a stale restore of the old conversation fails
        // both assertions.
        composeRule.waitUntil(timeoutMillis = 30_000) {
            studioVm.state.value.activeSessionId != oldSessionId
        }
        assertTrue(
            "the new session must not resurrect the old durable id",
            studioVm.state.value.activeSessionId != oldSessionId
        )
        assertTrue(
            "the new session must start with an empty transcript (no stale restore)",
            studioVm.state.value.timeline.isEmpty() &&
                studioVm.state.value.studioSession.isEmpty()
        )

        // Another screen then BACK: the new session is still the same
        // new session (its transient state survives a secondary round
        // trip through the still-alive studio entry).
        composeRule.onNodeWithTag("btn_open_settings").performClick()
        awaitScreen("screen_settings")
        pressSystemBack()
        awaitScreen("agent_studio_screen")
        assertTrue(studioVm.state.value.activeSessionId != oldSessionId)
        assertTrue(studioVm.state.value.timeline.isEmpty())

        // And a full tab round trip (More → the chat tab — an INTENDED
        // restoreState of the studio tab) keeps the NEW session: the
        // saved studio segment contains the studio entry alone, and the
        // activity-scoped studio VM still holds the new session's state.
        composeRule.onNodeWithTag("nav_tab_more").performClick()
        awaitScreen("dashboard_screen")
        composeRule.onNodeWithTag("nav_tab_chat").performClick()
        awaitScreen("agent_studio_screen")
        assertTrue(studioVm.state.value.activeSessionId != oldSessionId)
        assertTrue(studioVm.state.value.timeline.isEmpty())
    }

    @Test
    fun `TN-06 open a session from Execution Detail - back returns to the SAME detail with its context`() = runBlocking {
        // The source session (durable) + a task whose canonical execution
        // context links to it — the real shape of a chat-originated
        // execution, seeded through the production DAOs.
        val sessionId = seedSession()
        buildAndCompose()
        val taskId = seedTaskRowWithSourceSession("tn06_seed_task", sessionId)

        // Tasks board → the seeded row → the execution detail.
        openMoreAndTapEntry("more_tab_tasks", "screen_tasks_workflows")
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("task_board_row_$taskId").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("task_board_row_$taskId").performScrollTo().performClick()
        awaitScreen("screen_execution_detail")

        // «فتح المحادثة المصدر» — the real affordance (present because the
        // context decodes with the source session id).
        scrollToTagAndClick("btn_open_source_session")
        awaitScreen("agent_studio_screen")
        // THE CORRECT session opened — the task's source session.
        composeRule.waitUntil(timeoutMillis = 30_000) {
            studioVm.state.value.activeSessionId == sessionId
        }
        assertEquals(sessionId, studioVm.state.value.activeSessionId)

        // BACK: the IMMEDIATE entry source — the execution detail itself
        // (the old navigateToTopLevelFresh switch destroyed it and back
        // landed on home; no exception to the contract is approved).
        pressSystemBack()
        awaitScreen("screen_execution_detail")
        assertScreenAbsent("home_screen")
        assertScreenAbsent("agent_studio_screen")

        // The source context is PRESERVED: the SAME task id is on screen
        // (the detail's identity card still shows the seeded task).
        assertTrue(
            "the detail must still show the SAME task after back (TN-06)",
            composeRule.onAllNodesWithText(taskId).fetchSemanticsNodes().isNotEmpty()
        )

        // And the ladder keeps unwinding to the board that opened the
        // detail (J5) — the studio layer left the chain consistent.
        pressSystemBack()
        awaitScreen("screen_tasks_workflows")
        assertScreenAbsent("home_screen")
    }
}
