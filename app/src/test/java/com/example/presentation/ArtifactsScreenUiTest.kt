package com.example.presentation

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.assertIsNotEnabled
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
import com.example.application.artifacts.ArtifactService
import com.example.application.project.ProjectRuntimeService
import com.example.domain.core.artifact.ProjectArtifactAccess
import com.example.infrastructure.persistence.AppDatabase
import com.example.infrastructure.persistence.entities.ProjectEntity
import com.example.infrastructure.persistence.entities.WorkspaceEntity
import com.example.infrastructure.storage.SandboxProjectFileStore
import com.example.presentation.state.ChatArtifactRef
import com.example.presentation.ui.screens.artifacts.ArtifactsScreen
import com.example.presentation.viewmodel.ArtifactsViewModel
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
 * PHASE 5 (Contract V1.2 §9 / §14.7 — P5-F3): the Artifact Browser's real
 * states over the REAL stack — rows with their real data, the explicit
 * "more results exist" control and the end-of-list line, the honest empty
 * state, a MISSING body that is never hidden, the versions sheet and the
 * read-only preview, and an "Open in Studio" control that is disabled WITH
 * a stated reason unless the browser's project is the live active project.
 * Arabic RTL and English LTR.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ArtifactsScreenUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var db: AppDatabase
    private lateinit var baseDir: File
    private lateinit var artifacts: ArtifactService
    private lateinit var viewModel: ArtifactsViewModel
    private var serviceScope: CoroutineScope? = null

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

    private fun newStack() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        baseDir = File(context.filesDir, "test_artifacts_ui").apply { deleteRecursively(); mkdirs() }
        artifacts = ArtifactService(db, SandboxProjectFileStore(baseDir))
        val projects = ProjectRuntimeService(db, { id -> File(baseDir, "proj_$id") })
        viewModel = ArtifactsViewModel(artifacts, projects, ioDispatcher = dispatcher)
        runBlocking {
            db.workspaceDao().insertOrUpdate(
                WorkspaceEntity(
                    id = "wsA", name = "ws A", description = "", networkPolicy = "HYBRID", autonomyPolicy = "SUPERVISED",
                    settingsJson = "{}", isActive = true, lastActiveProjectId = 1L, createdAtEpochMs = 1, lastAccessedEpochMs = 1
                )
            )
            db.projectDao().insertProject(
                ProjectEntity(id = 1, name = "مشروع ألف", description = null, rootPath = "", createdAtEpochMs = 1, updatedAtEpochMs = 1, workspaceId = "wsA")
            )
            db.projectDao().insertProject(
                ProjectEntity(id = 2, name = "مشروع باء", description = null, rootPath = "", createdAtEpochMs = 1, updatedAtEpochMs = 1, workspaceId = "wsA")
            )
            File(baseDir, "proj_1").mkdirs()
        }
    }

    private suspend fun save(name: String, content: String = "c-$name", stamp: Long = System.currentTimeMillis()): com.example.domain.core.artifact.ArtifactDescriptor {
        val d = artifacts.saveAssistantResultAsArtifact("wsA", 1, null, null, name, content.toByteArray())
        db.artifactDao().advanceVersion(d.id, 1, d.storageUri, d.sizeBytes, d.contentHash, stamp)
        return d
    }

    private fun setContent(
        direction: LayoutDirection,
        owningProjectIsActive: Boolean = true,
        activeWorkspaceId: String? = "wsA",
        onOpenInStudio: (ChatArtifactRef) -> Unit = {}
    ) {
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    ArtifactsScreen(
                        viewModel = viewModel,
                        activeWorkspaceId = activeWorkspaceId,
                        activeProjectId = if (owningProjectIsActive) 1L else 2L,
                        owningProjectIsActive = owningProjectIsActive,
                        onSwitchToOwningProject = {},
                        onOpenInStudio = onOpenInStudio,
                        onBack = {},
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }

    private fun open() {
        viewModel.open(ProjectArtifactAccess("wsA", 1))
        viewModel.state.awaitWhere { it.isLoading.not() && it.hasLoaded }
    }

    @Test
    @Config(qualifiers = "ar-" + "w360dp-h800dp-xhdpi")
    fun `Arabic RTL - rows with real data, the explicit more-results control, then the end of the list`() {
        newStack()
        runBlocking { repeat(60) { i -> save("مخرج-$i", stamp = 1_000L + i) } }
        open()
        setContent(LayoutDirection.Rtl)
        composeTestRule.waitForIdle()
        assertEquals(50, viewModel.state.value.items.size)
        composeTestRule.onNodeWithTag("artifact_row_${viewModel.state.value.items.first().descriptor.id}").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("مخرج-59").assertIsDisplayed()
        // The footer is a lazy item at the end of 50 rows: scroll the list to it.
        composeTestRule.onNodeWithTag("artifacts_list").performScrollToNode(hasTestTag("btn_artifacts_load_more"))
        composeTestRule.onNodeWithTag("btn_artifacts_load_more").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("artifacts_end_of_list").assertDoesNotExist()

        composeTestRule.onNodeWithTag("btn_artifacts_load_more").performClick()
        viewModel.state.awaitWhere { it.isLoadingMore.not() && it.items.size == 60 }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("artifacts_list").performScrollToNode(hasTestTag("artifacts_end_of_list"))
        composeTestRule.onNodeWithTag("btn_artifacts_load_more").assertDoesNotExist()
        composeTestRule.onNodeWithTag("artifacts_end_of_list").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "ar-" + "w360dp-h800dp-xhdpi")
    fun `Arabic RTL - empty state is honest`() {
        newStack()
        open()
        setContent(LayoutDirection.Rtl)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("artifacts_empty").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_artifacts_load_more").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "ar-" + "w360dp-h800dp-xhdpi")
    fun `Arabic RTL - a missing body stays listed with its state and never offers an open`() {
        newStack()
        val d = runBlocking { save("بلا-جسم") }
        open()
        setContent(LayoutDirection.Rtl)
        composeTestRule.waitForIdle()
        // Remove the body, then preview: the state lands and the row stays.
        val row = runBlocking { db.artifactDao().byId(d.id) }!!
        File(File(baseDir, "proj_1"), row.storageUri).delete()
        composeTestRule.onNodeWithTag("btn_preview_artifact_${d.id}").performClick()
        viewModel.state.awaitWhere { it.previewError != null }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("artifact_body_${d.id}").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("المحتوى غير متاح").assertIsDisplayed()
        composeTestRule.onNodeWithTag("artifact_row_${d.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_open_in_studio_${d.id}").assertIsNotEnabled()
    }

    @Test
    @Config(qualifiers = "ar-" + "w360dp-h800dp-xhdpi")
    fun `Arabic RTL - versions sheet and read-only preview inside the owning scope`() {
        newStack()
        val d = runBlocking { save("تقرير", content = "v1") }
        val scope = ProjectArtifactAccess("wsA", 1).resourceScope
        runBlocking { artifacts.createVersion(scope, d.id, "v2".toByteArray(), "تعديل") }
        open()
        setContent(LayoutDirection.Rtl)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("btn_versions_artifact_${d.id}").performClick()
        viewModel.state.awaitWhere { it.versions != null }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("artifact_versions_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("artifact_version_1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("artifact_version_2").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_rollback_version_2").assertIsNotEnabled()

        composeTestRule.onNodeWithTag("btn_preview_version_1").performClick()
        viewModel.state.awaitWhere { it.preview != null }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("artifact_preview_content").assertIsDisplayed()
        composeTestRule.onNodeWithText("v1").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "ar-" + "w360dp-h800dp-xhdpi")
    fun `Arabic RTL - open in Studio is disabled with a reason unless the owning project is active, and hands off when it is`() {
        newStack()
        val d = runBlocking { save("مخرج") }
        open()
        setContent(LayoutDirection.Rtl, owningProjectIsActive = false)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("btn_open_in_studio_${d.id}").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("artifact_open_blocked_${d.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_switch_to_owning_project").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("art_context_ready").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en-" + "w360dp-h800dp-xhdpi")
    fun `English LTR - rows, the owning-project context line and the Studio handoff`() {
        newStack()
        val d = runBlocking { save("report") }
        open()
        val opened = mutableListOf<ChatArtifactRef>()
        setContent(LayoutDirection.Ltr, owningProjectIsActive = true, onOpenInStudio = { opened += it })
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("art_context_ready").assertIsDisplayed()
        composeTestRule.onNodeWithText("report").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Generated artifact").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_open_in_studio_${d.id}").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf(d.id), opened.map { it.artifactId })
        assertTrue(opened.single().name == "report")
    }

    @Test
    @Config(qualifiers = "en-" + "w360dp-h800dp-xhdpi")
    fun `another workspace is stated plainly and never offers a switch`() {
        newStack()
        runBlocking { save("report") }
        open()
        setContent(LayoutDirection.Ltr, owningProjectIsActive = false, activeWorkspaceId = "wsB")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("art_context_other_workspace").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_switch_to_owning_project").assertDoesNotExist()
        assertNotNull(viewModel.state.value.items.firstOrNull())
    }
}
