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
import com.example.application.session.ConversationSessionService
import com.example.application.bootstrap.WorkspaceBootstrapOrchestrator
import com.example.application.workspace.WorkspaceRuntimeService
import com.example.application.project.ProjectRuntimeService
import com.example.infrastructure.persistence.AppDatabase
import com.example.infrastructure.persistence.repository.RoomConversationSessionRepository
import com.example.presentation.ui.screens.projects.ProjectsScreen
import com.example.presentation.viewmodel.ProjectsViewModel
import com.example.testing.awaitWhere
import com.example.ui.theme.MyApplicationTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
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
import java.io.File

/**
 * ============================================================================
 * ProjectsRoborazziMatrixTest — the TL-09 matrix pass for the PROJECTS
 * surface (proj_* wave-4-closure surface)
 * ============================================================================
 *
 * Both language faces over the SAME honest loaded state: the real projects
 * stack (Room + WorkspaceRuntimeService + ProjectRuntimeService — wired
 * exactly as ProjectsViewModelTest wires it) with the bootstrap-created
 * sandbox project plus two user-named projects created through the REAL
 * ViewModel API.
 *
 * Baseline-record reason (rule 18.9): first captures for this surface in
 * both faces — the screen renders through the proj_* resources (wave-4
 * closure), so the captures pin the production per-locale rendering. The
 * user-named project titles stay their seeded Arabic (user content renders
 * verbatim per D-16).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ProjectsRoborazziMatrixTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var db: AppDatabase
    private lateinit var baseDir: File
    private var serviceScope: CoroutineScope? = null
    private lateinit var workspaceService: com.example.application.workspace.WorkspaceRuntimeService
    private lateinit var viewModel: ProjectsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        if (this::viewModel.isInitialized) viewModel.viewModelScope.cancel()
        serviceScope?.cancel()
        if (this::db.isInitialized) db.close()
        if (this::baseDir.isInitialized) baseDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    /** The REAL projects stack, wired exactly like the feature suite does. */
    private fun newStack() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        baseDir = File(context.filesDir, "test_shot_projects").apply { deleteRecursively(); mkdirs() }
        val orchestrator = WorkspaceBootstrapOrchestrator(
            database = db,
            projectRootResolver = { id -> File(baseDir, "proj_$id") }
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).also { serviceScope = it }
        val service = WorkspaceRuntimeService(
            workspaceDao = db.workspaceDao(),
            projectDao = db.projectDao(),
            bootstrapOrchestrator = orchestrator,
            coroutineScope = scope
        ).also { workspaceService = it }
        val projectRuntime = ProjectRuntimeService(
            database = db,
            projectRootResolver = { id -> File(baseDir, "proj_$id") }
        )
        val sessionService = ConversationSessionService(
            repository = RoomConversationSessionRepository(
                database = db,
                sessionDao = db.conversationSessionDao(),
                turnDao = db.conversationTurnDao()
            ),
            workspaceIdProvider = { service.activeWorkspace.value?.id ?: "default" }
        )
        viewModel = ProjectsViewModel(
            projectRuntimeService = projectRuntime,
            workspaceRuntimeService = service,
            conversationSessionService = sessionService
        )
    }

    private fun captureProjects(dir: String, direction: LayoutDirection) {
        newStack()
        // The feature suite's own determinism rule: the workspace bootstrap
        // must COMPLETE before any project is created through the VM (the
        // "no active workspace" refusal is the honest error path otherwise).
        runBlocking {
            workspaceService.activeWorkspace.awaitWhere { it != null }
        }
        // Two user projects through the REAL ViewModel API; the bootstrap's
        // sandbox project also lands in the list (the honest loaded state).
        viewModel.createProject("مشروع التطبيق الرئيسي", "تطوير الإصدار القادم")
        viewModel.createProject("أرشيف المراجعة", "توثيق التجارب السابقة")
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    ProjectsScreen(
                        viewModel = viewModel,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        composeTestRule.waitUntil(20_000) {
            viewModel.state.value.projects.size >= 2
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage(filePath = "$dir/projects_loaded.png")
    }

    @Test
    @Config(qualifiers = "ar-" + RobolectricDeviceQualifiers.Pixel8)
    fun projects_loaded_ar_rtl() {
        captureProjects("src/test/screenshots/projects", LayoutDirection.Rtl)
    }

    @Test
    @Config(qualifiers = "en-" + RobolectricDeviceQualifiers.Pixel8)
    fun projects_loaded_en_ltr() {
        captureProjects("src/test/screenshots/projects_en", LayoutDirection.Ltr)
    }
}
