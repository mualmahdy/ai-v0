package com.example.presentation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.viewModelScope
import com.example.application.bootstrap.BootstrapPhase
import com.example.application.bootstrap.BootstrapState
import com.example.application.governed.FakeWorkspaceStorage
import com.example.application.usecases.ManageWorkspaceFilesUseCase
import com.example.domain.core.workspace.Workspace
import com.example.presentation.ui.screens.files.FilesScreen
import com.example.presentation.viewmodel.FilesViewModel
import com.example.ui.theme.MyApplicationTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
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
 * FilesRoborazziMatrixTest — the TL-09 matrix pass for the FILES surface
 * (files_* wave-4 surface)
 * ============================================================================
 *
 * Both language faces over the SAME honest loaded state: the real
 * ManageWorkspaceFilesUseCase over the port-level FakeWorkspaceStorage
 * (the FilesViewModelTest pattern) with three seeded files in the bound
 * project — the exact stack the feature suite uses.
 *
 * Baseline-record reason (rule 18.9): first captures for this surface in
 * both faces — the screen renders through the files_* resources (wave 4),
 * so the captures pin the production per-locale rendering (the sizes
 * through displayFileSize, the timestamps through displayDateTime — the
 * TL-05 central-layer migrations). The seeded file NAMES stay their
 * seeded Arabic (user content per D-16).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class FilesRoborazziMatrixTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var storage: FakeWorkspaceStorage
    private lateinit var activeWorkspace: MutableStateFlow<Workspace?>
    private lateinit var bootstrapState: MutableStateFlow<BootstrapState>
    private lateinit var viewModel: FilesViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        storage = FakeWorkspaceStorage()
        activeWorkspace = MutableStateFlow(null)
        bootstrapState = MutableStateFlow(BootstrapState.BOOTSTRAPPING)
    }

    @After
    fun tearDown() {
        if (this::viewModel.isInitialized) viewModel.viewModelScope.cancel()
        Dispatchers.resetMain()
    }

    private fun captureFiles(dir: String, direction: LayoutDirection) {
        storage.seed(7L, "docs/ملاحظات-الاجتماع.md", "محتوى ملاحظات الاجتماع الأسبوعي")
        storage.seed(7L, "docs/خطة-الإصدار.md", "محتوى خطة الإصدار")
        storage.seed(7L, "بيانات/النتائج.json", "{\"نموذج\": \"اختبار\"}")
        activeWorkspace.value = Workspace(
            id = "ws_shot",
            name = "مساحة اللقطة",
            description = "",
            activeProjectId = 7L
        )
        bootstrapState.value = BootstrapState(
            BootstrapPhase.Ready(workspaceId = "ws_shot", projectId = 7L)
        )
        viewModel = FilesViewModel(
            manageWorkspaceFilesUseCase = ManageWorkspaceFilesUseCase(storage),
            activeWorkspace = activeWorkspace,
            bootstrapState = bootstrapState
        )
        viewModel.refreshFiles()
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    FilesScreen(
                        filesViewModel = viewModel,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        composeTestRule.waitUntil(10_000) {
            viewModel.state.value.files.size >= 3
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage(filePath = "$dir/files_loaded.png")
    }

    @Test
    @Config(qualifiers = "ar-" + RobolectricDeviceQualifiers.Pixel8)
    fun files_loaded_ar_rtl() {
        captureFiles("src/test/screenshots/files", LayoutDirection.Rtl)
    }

    @Test
    @Config(qualifiers = "en-" + RobolectricDeviceQualifiers.Pixel8)
    fun files_loaded_en_ltr() {
        captureFiles("src/test/screenshots/files_en", LayoutDirection.Ltr)
    }
}
