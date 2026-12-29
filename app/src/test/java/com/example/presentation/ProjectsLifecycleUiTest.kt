package com.example.presentation

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.application.bootstrap.WorkspaceBootstrapOrchestrator
import com.example.application.project.ProjectRuntimeService
import com.example.application.session.ConversationSessionService
import com.example.application.workspace.WorkspaceRuntimeService
import com.example.infrastructure.persistence.AppDatabase
import com.example.infrastructure.persistence.repository.RoomConversationSessionRepository
import com.example.presentation.ui.screens.projects.ProjectsScreen
import com.example.presentation.viewmodel.ProjectsViewModel
import com.example.testing.awaitWhere
import com.example.ui.theme.MyApplicationTheme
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
import org.junit.Assert.assertEquals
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
 * PHASE 5 (Contract V1.2 §4.1 / §14.7 — P5-F1) — lifecycle UI: RTL/LTR,
 * states, semantics, touch targets
 * ============================================================================
 *
 * Compose UI pins over the REAL projects stack (the ProjectsRoborazziMatrix
 * wiring): the ARCHIVED/TRASHED sections open on tap, list only their own
 * state with the state spelled out as text, expose a ≥48dp Restore control
 * whose accessible name carries the project, and restoring moves the row
 * back to the ACTIVE list WITHOUT changing the current project — under
 * Arabic RTL and English LTR alike. Empty and Error+Retry are real states.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProjectsLifecycleUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var db: AppDatabase
    private lateinit var baseDir: File
    private var serviceScope: CoroutineScope? = null
    private lateinit var service: WorkspaceRuntimeService
    private lateinit var projectRuntime: ProjectRuntimeService
    private lateinit var viewModel: ProjectsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        if (this::viewModel.isInitialized) viewModel.viewModelScope.cancel()
        serviceScope?.cancel()
        if (this::db.isInitialized) runCatching { db.close() }
        if (this::baseDir.isInitialized) baseDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    private fun newStack() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        baseDir = File(context.filesDir, "test_projects_lifecycle_ui").apply { deleteRecursively(); mkdirs() }
        val orchestrator = WorkspaceBootstrapOrchestrator(
            database = db,
            projectRootResolver = { id -> File(baseDir, "proj_$id") }
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).also { serviceScope = it }
        service = WorkspaceRuntimeService(
            workspaceDao = db.workspaceDao(),
            projectDao = db.projectDao(),
            bootstrapOrchestrator = orchestrator,
            coroutineScope = scope
        )
        projectRuntime = ProjectRuntimeService(
            database = db,
            projectRootResolver = { id -> File(baseDir, "proj_$id") }
        )
        val sessions = ConversationSessionService(
            repository = RoomConversationSessionRepository(
                database = db,
                sessionDao = db.conversationSessionDao(),
                turnDao = db.conversationTurnDao()
            ),
            workspaceIdProvider = { service.activeWorkspace.value?.id ?: "default" }
        )
        viewModel = ProjectsViewModel(projectRuntime, service, sessions)
    }

    private fun setContent(direction: LayoutDirection) {
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    ProjectsScreen(viewModel = viewModel, modifier = Modifier.fillMaxSize())
                }
            }
        }
    }

    /** Boots the stack, keeps the sandbox project current and archives one project via the VM. */
    private fun archiveOneProject(name: String): Long {
        runBlocking { service.activeWorkspace.awaitWhere { it != null } }
        viewModel.state.awaitWhere { it.isLoading.not() && it.projects.isNotEmpty() }
        val keep = viewModel.state.value.currentProject!!
        viewModel.createProject(name, "")
        viewModel.state.awaitWhere { it.currentProject?.name == name }
        val archived = viewModel.state.value.currentProject!!
        viewModel.openProject(keep.id)
        viewModel.state.awaitWhere { it.currentProject?.id == keep.id }
        viewModel.archiveProject(archived.id)
        viewModel.state.awaitWhere { it.projects.none { p -> p.id == archived.id } }
        // Sticky: the binding survived the archive of a NON-current project.
        viewModel.state.awaitWhere { it.currentProject?.id == keep.id }
        return archived.id
    }

    private fun restoreFlow(direction: LayoutDirection, archivedStateLabel: String, activeStateLabel: String) {
        newStack()
        val archivedId = archiveOneProject("مشروع مؤرشف للواجهة")
        val currentBefore = viewModel.state.value.currentProject!!.id
        setContent(direction)

        // The section header is a ≥48dp target and reports its collapsed state.
        composeTestRule.onNodeWithTag("projects_section_archived")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.waitUntil(10_000) {
            composeTestRule.onNodeWithTag("projects_section_archived")
                .fetchSemanticsNode().config[SemanticsProperties.StateDescription] != null
        }
        composeTestRule.onNodeWithTag("projects_section_archived").performClick()
        composeTestRule.waitUntil(20_000) { viewModel.state.value.archivedProjects.any { it.id == archivedId } }
        composeTestRule.waitForIdle()

        // The archived row: tagged, shows the state as TEXT, carries a ≥48dp Restore
        // control whose accessible name names the project.
        val row = composeTestRule.onNodeWithTag("archived_project_$archivedId").performScrollTo()
        row.assertIsDisplayed()
        assertEquals(archivedStateLabel, row.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        composeTestRule.onNodeWithTag("projects_section_archived").performScrollTo()
        composeTestRule.onNodeWithText(archivedStateLabel).assertIsDisplayed()
        val restore = composeTestRule.onNodeWithTag("btn_restore_project_$archivedId").performScrollTo()
        restore.assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        val restoreName = restore.fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString()
        assertTrue("restore accessible name must name the project, was: $restoreName", restoreName.contains("مشروع مؤرشف للواجهة"))

        // Restore: the row leaves the archived section and reappears in the ACTIVE list
        // with the ACTIVE label — the current project is unchanged.
        restore.performClick()
        composeTestRule.waitUntil(20_000) { viewModel.state.value.projects.any { it.id == archivedId } }
        composeTestRule.waitUntil(20_000) { viewModel.state.value.archivedProjects.none { it.id == archivedId } }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("project_card_$archivedId").performScrollTo().assertIsDisplayed()
        // The ACTIVE section header names the state (the archived row lost its own badge).
        composeTestRule.onNodeWithText(activeStateLabel).performScrollTo().assertIsDisplayed()
        composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("archived_project_$archivedId")).assertCountEquals(0)
        assertEquals(currentBefore, viewModel.state.value.currentProject?.id)
        assertEquals(currentBefore, service.activeWorkspace.value?.activeProjectId)
    }

    @Test
    @Config(qualifiers = "ar-" + "w360dp-h800dp-xhdpi")
    fun `archived section restores a project under Arabic RTL without changing the current project`() {
        restoreFlow(LayoutDirection.Rtl, archivedStateLabel = "مؤرشف", activeStateLabel = "المشاريع النشطة")
    }

    @Test
    @Config(qualifiers = "en-" + "w360dp-h800dp-xhdpi")
    fun `archived section restores a project under English LTR without changing the current project`() {
        restoreFlow(LayoutDirection.Ltr, archivedStateLabel = "Archived", activeStateLabel = "Active projects")
    }

    @Test
    @Config(qualifiers = "ar-" + "w360dp-h800dp-xhdpi")
    fun `an open section with no rows shows the honest empty state`() {
        newStack()
        runBlocking { service.activeWorkspace.awaitWhere { it != null } }
        viewModel.state.awaitWhere { it.isLoading.not() }
        setContent(LayoutDirection.Rtl)
        composeTestRule.onNodeWithTag("projects_section_trashed").performScrollTo().performClick()
        composeTestRule.waitUntil(10_000) { viewModel.state.value.isTrashedSectionExpanded && !viewModel.state.value.isTrashedLoading }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("trashed_section_empty").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "ar-" + "w360dp-h800dp-xhdpi")
    fun `a failed snapshot load shows the error state with a working retry`() {
        newStack()
        runBlocking { service.activeWorkspace.awaitWhere { it != null } }
        viewModel.state.awaitWhere { it.isLoading.not() }
        // The FIRST snapshot read fails with a REAL I/O error (injected through the
        // ViewModel's documented test seam); the retry reads the authoritative service.
        val failOnce = java.util.concurrent.atomic.AtomicBoolean(true)
        val failingReader: suspend (String, com.example.domain.core.project.ProjectLifecycleState) -> List<com.example.domain.core.project.Project> = { ws, state ->
            if (failOnce.getAndSet(false)) throw java.io.IOException("storage unavailable")
            projectRuntime.listProjectsInState(ws, state)
        }
        val vm = ProjectsViewModel(projectRuntime, service, sessionService(), lifecycleSnapshotReader = failingReader)
        viewModel = vm
        setContent(LayoutDirection.Rtl)
        vm.state.awaitWhere { it.isLoading.not() }
        vm.toggleArchivedSection(expanded = true)
        vm.state.awaitWhere { it.archivedError != null }
        assertEquals(
            "proj_vm_section_load_failed",
            com.example.domain.core.uitext.ServiceMessageCodec.decode(vm.state.value.archivedError)?.key
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archived_section_error").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("archived_section_retry").performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
        // Retry → the honest empty state (the real read succeeds and finds no archived rows).
        composeTestRule.onNodeWithTag("archived_section_retry").performClick()
        vm.state.awaitWhere { it.archivedError == null && !it.isArchivedLoading }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archived_section_error").assertDoesNotExist()
        composeTestRule.onNodeWithTag("archived_section_empty").performScrollTo().assertIsDisplayed()
    }

    private fun sessionService(): ConversationSessionService = ConversationSessionService(
        repository = RoomConversationSessionRepository(db, db.conversationSessionDao(), db.conversationTurnDao()),
        workspaceIdProvider = { service.activeWorkspace.value?.id ?: "default" }
    )
}
