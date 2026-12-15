package com.example.presentation

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.application.decision.DecisionService
import com.example.application.orchestration.AgentOrchestrator
import com.example.application.orchestration.WorkflowEngine
import com.example.application.radar.IntelligenceRadarPipeline
import com.example.application.registry.ComponentRegistry
import com.example.application.security.SecurityGuardService
import com.example.application.usecases.DecisionSimulationUseCase
import com.example.application.usecases.ExecuteWorkflowUseCase
import com.example.application.workflow.WorkflowLibraryService
import com.example.application.workflow.WorkflowPersistenceService
import com.example.application.workspace.WorkspaceRuntimeService
import com.example.domain.core.agent.AgentRole
import com.example.domain.core.decision.CbrMdpEngine
import com.example.domain.core.task.TaskId
import com.example.domain.core.workflow.ExecutionMode
import com.example.domain.core.workflow.StepNode
import com.example.domain.core.workflow.WorkflowId
import com.example.domain.core.workflow.WorkflowPlan
import com.example.presentation.state.WorkflowBuilderState
import com.example.presentation.state.WorkflowBuilderStep
import com.example.presentation.ui.screens.decision.DecisionScreen
import com.example.presentation.ui.screens.radar.RadarScreen
import com.example.presentation.ui.screens.tasks.TasksScreen
import com.example.presentation.viewmodel.DecisionViewModel
import com.example.presentation.viewmodel.RadarViewModel
import com.example.presentation.viewmodel.TasksViewModel
import com.example.presentation.viewmodel.WorkflowsViewModel
import com.example.ui.theme.MyApplicationTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * ============================================================================
 * Slice6ScreensRoborazziEnMatrixTest — the TL-09 EN/LTR matrix pass for the
 * slice-6 surfaces (Radar / Decision / Tasks)
 * ============================================================================
 *
 * PHASE 3 (D-16 / OD-05): the EN/LTR half of the scheduled TL-09 matrix —
 * the AR half already pins the AR qualifier in [Slice6ScreensRoborazziMatrixTest]
 * (its recorded baselines stay untouched — rule 18.9). THIS class pins the
 * **EN qualifier** (`values-en` resource resolution) and wraps the same
 * screens in **LTR** — the direction an English display locale derives at the
 * app level — capturing NEW baselines under `src/test/screenshots/slice6_en/`.
 *
 * Baseline-record reason (rule 18.9): first EN/LTR captures — the screens
 * render through resources now (strings_wave4.xml both faces), so the EN
 * pass captures the production English rendering; the seeded workspace/
 * library/plan DATA stays its seeded Arabic (user content renders verbatim
 * per D-16 — the honest mixed-content state, exactly the TL-03 scenario).
 *
 * The states are the same honest states as the AR matrix (the same seeds,
 * the same REAL services — the no-stubbing contract).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-" + RobolectricDeviceQualifiers.Pixel8, sdk = [36])
class Slice6ScreensRoborazziEnMatrixTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val screenshotDir = "src/test/screenshots/slice6_en"

    private fun ltr(content: @androidx.compose.runtime.Composable () -> Unit) {
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    content()
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Radar — the loaded observatory
    // ------------------------------------------------------------------

    @Test
    fun radar_screen_loaded_observatory_en() {
        val pipeline = IntelligenceRadarPipeline(
            // Zero radar sources: NO network — the bootstrap feed renders.
            radarSources = emptyList(),
            radarItemDao = null,
            evolutionCandidateDao = null,
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )
        val viewModel = RadarViewModel(pipeline)

        ltr { RadarScreen(viewModel = viewModel, modifier = Modifier.fillMaxSize()) }

        composeTestRule.waitUntil(5_000) { viewModel.state.value.radarItems.isNotEmpty() }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage(filePath = "$screenshotDir/radar_loaded.png")
    }

    // ------------------------------------------------------------------
    // Decision — honest empty (the no-use-case fallback) + loaded cockpit
    // ------------------------------------------------------------------

    @Test
    fun decision_screen_honest_empty_preview_en() {
        val engine = CbrMdpEngine()
        // Legacy construction WITHOUT the use-case: the cockpit renders the
        // honest empty preview (no fabricated verdict, no spinner stuck).
        val viewModel = DecisionViewModel(cbrMdpEngine = engine, decisionSimulationUseCase = null)

        ltr { DecisionScreen(viewModel = viewModel, modifier = Modifier.fillMaxSize()) }

        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage(filePath = "$screenshotDir/decision_empty.png")
    }

    @Test
    fun decision_screen_loaded_cockpit_en() {
        val engine = CbrMdpEngine()
        val viewModel = DecisionViewModel(
            cbrMdpEngine = engine,
            decisionSimulationUseCase = DecisionSimulationUseCase(engine)
        )

        ltr { DecisionScreen(viewModel = viewModel, modifier = Modifier.fillMaxSize()) }

        composeTestRule.waitUntil(5_000) { viewModel.state.value.latestDecision != null }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage(filePath = "$screenshotDir/decision_loaded.png")
    }

    // ------------------------------------------------------------------
    // Tasks — the builder console on the richest honest state (EN pass)
    // ------------------------------------------------------------------

    @Test
    fun tasks_screen_builder_console_with_library_and_resumable_en() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, com.example.infrastructure.persistence.AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            // --- Light REAL stack (the same shapes the behavioral suites use) ---
            val registry = ComponentRegistry()
            val securityGuard = SecurityGuardService()
            val decisionService = DecisionService(CbrMdpEngine(), registry, securityGuard)
            val orchestrator = AgentOrchestrator(registry, securityGuard, decisionService)
            val workspaceScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            val workspaceService = WorkspaceRuntimeService(
                workspaceDao = com.example.presentation.viewmodel.FakeWorkspaceDaoForVm(),
                projectDao = com.example.presentation.viewmodel.FakeProjectDaoForVm(),
                coroutineScope = workspaceScope
            )
            Thread.sleep(100) // let the default bootstrap settle
            val workspace = workspaceService.createWorkspace("مساحة اللقطة", "roborazzi")
            orchestrator.workspaceIdProvider = { workspace.id }

            val persistence = WorkflowPersistenceService(
                workflowExecutionDao = db.workflowExecutionDao(),
                workflowStepStateDao = db.workflowStepStateDao()
            )
            val library = WorkflowLibraryService(
                workflowDefinitionDao = db.workflowDefinitionDao(),
                planSerializer = persistence,
                workspaceIdProvider = { workspace.id }
            )

            // ADR-6 slice 7: the agent catalog composes on the agents
            // feature VM (its owner) — same light REAL registry.
            val agentsViewModel = com.example.presentation.viewmodel.AgentsViewModel(
                agentRegistryService = null,
                componentRegistry = registry
            )
            val tasksViewModel = TasksViewModel(
                taskBoardService = com.example.application.orchestration.TaskBoardService(
                    // Light but REAL board service over the same Room DB.
                    taskDao = db.taskDao()
                ),
                agentOrchestrator = orchestrator,
                workspaceRuntimeService = workspaceService
            )
            val workflowsViewModel = WorkflowsViewModel(
                executeWorkflowUseCase = ExecuteWorkflowUseCase(WorkflowEngine(orchestrator)),
                workflowLibraryService = library,
                workflowPersistenceService = persistence,
                workspaceRuntimeService = workspaceService
            )

            // Seed the richest honest state: an authored definition saved to
            // the REAL library + a durable RUNNING execution (resumable row).
            library.saveDefinition(
                existingId = null,
                name = "خطة الإصدار التالي",
                plan = WorkflowPlan(
                    id = WorkflowId("wf_shot"),
                    goal = "إصدار الميزة الجديدة",
                    executionMode = ExecutionMode.DIRECTED_ACYCLIC_GRAPH,
                    steps = listOf(
                        StepNode("s1", TaskId("t1"), AgentRole.PLANNER, "تحليل", dependencies = emptySet()),
                        StepNode("s2", TaskId("t2"), AgentRole.CODER, "تنفيذ", dependencies = setOf("s1"))
                    )
                )
            )
            persistence.start(
                WorkflowId("wf_shot"),
                workspace.id,
                WorkflowPlan(
                    id = WorkflowId("wf_shot"),
                    goal = "إصدار الميزة الجديدة",
                    steps = listOf(StepNode("s1", TaskId("t1"), AgentRole.PLANNER, "تحليل", dependencies = emptySet()))
                )
            )
            workflowsViewModel.applyWorkflowTemplate(
                WorkflowBuilderState(
                    name = "خطة الإصدار التالي",
                    goal = "إصدار الميزة الجديدة بنهاية الأسبوع",
                    executionMode = ExecutionMode.DIRECTED_ACYCLIC_GRAPH,
                    steps = listOf(
                        WorkflowBuilderStep("step_1_plan", "تحليل المتطلبات والتخطيط المعماري", AgentRole.PLANNER, emptySet()),
                        WorkflowBuilderStep("step_2_code", "كتابة الشيفرات والنماذج", AgentRole.CODER, setOf("step_1_plan")),
                        WorkflowBuilderStep("step_3_security", "التدقيق الأمني وفحص السياسات", AgentRole.SECURITY_GUARD, setOf("step_2_code"))
                    )
                )
            )
            workflowsViewModel.loadResumableWorkflows()

            ltr {
                TasksScreen(
                    agentsViewModel = agentsViewModel,
                    tasksViewModel = tasksViewModel,
                    workflowsViewModel = workflowsViewModel,
                    modifier = Modifier.fillMaxSize()
                )
            }

            composeTestRule.waitUntil(5_000) { workflowsViewModel.state.value.resumableWorkflows.isNotEmpty() }
            composeTestRule.waitForIdle()
            composeTestRule.onRoot().captureRoboImage(filePath = "$screenshotDir/tasks_builder_console.png")
            // Deterministic teardown (the slice-7 CI failure family): stop
            // the feature VMs' standing collectors (the workflows library
            // relay is a STANDING Room flow) and the service scope BEFORE
            // the pool closes.
            workflowsViewModel.viewModelScope.cancel()
            tasksViewModel.viewModelScope.cancel()
            agentsViewModel.viewModelScope.cancel()
            workspaceScope.cancel()
        } finally {
            db.close()
        }
    }
}
