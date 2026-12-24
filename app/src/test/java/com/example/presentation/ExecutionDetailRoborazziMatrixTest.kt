package com.example.presentation

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.core.app.ApplicationProvider
import com.example.infrastructure.persistence.entities.TaskEntity
import com.example.presentation.di.AppContainer
import com.example.presentation.di.ExecutionDetailViewModelFactory
import com.example.presentation.ui.screens.tasks.ExecutionDetailScreen
import com.example.ui.theme.MyApplicationTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * ============================================================================
 * ExecutionDetailRoborazziMatrixTest — the TL-09 matrix pass for the
 * EXECUTION CENTER's detail surface (exd_* wave-3 surface)
 * ============================================================================
 *
 * Both language faces over the SAME honest loaded state: one REAL durable
 * task row (the production DAO — the NavigationShellTest seeding pattern)
 * with a seeded canonical execution context carrying a source session,
 * composed over the REAL production per-taskId VM factory — the exact
 * wiring MainActivity passes the route.
 *
 * Baseline-record reason (rule 18.9): first captures for this surface in
 * both faces — the screen renders through the exd_* resources (wave 3),
 * so the captures pin the production per-locale rendering of the header,
 * the lifecycle state, the context block and the resumable affordances.
 * The seeded raw prompt stays its seeded ASCII (user content per D-16).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ExecutionDetailRoborazziMatrixTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val taskRowId = "shot_task_detail"

    /** Seeds one REAL durable RUNNING task row bound to the active
     *  workspace's sandbox project (the production DAO path). */
    private fun seedTask(container: AppContainer) = runBlocking {
        withTimeout(90_000) {
            val wsId = container.workspaceRuntimeService.awaitActiveWorkspaceId(timeoutMs = 90_000)
                ?: error("workspace runtime never became active")
            container.database.taskDao().insertOrUpdateTask(
                TaskEntity(
                    id = taskRowId,
                    assignedAgentId = "seed_agent_shot",
                    rawPrompt = "Seed execution row for the TL-09 matrix capture",
                    lifecycleState = "RUNNING",
                    autonomyPolicy = "STRICT",
                    resultSummary = null,
                    createdAtEpochMs = 1_700_000_000_000L,
                    updatedAtEpochMs = 1_700_000_000_000L,
                    workspaceId = wsId
                )
            )
        }
    }

    @After
    fun tearDown() {
        // The container is application-owned under Robolectric (a fresh
        // environment per test) — the shared-DB teardown the navigation
        // suite applies belongs to suites that OWN the container.
    }

    private fun captureExecutionDetail(dir: String, direction: LayoutDirection) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = AppContainer(context)
        seedTask(container)
        val factory = ExecutionDetailViewModelFactory(container, taskRowId)
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    val vm: com.example.presentation.viewmodel.ExecutionDetailViewModel =
                        viewModel(factory = factory)
                    ExecutionDetailScreen(
                        viewModel = vm,
                        onOpenSession = {},
                        onBack = {},
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage(filePath = "$dir/execution_detail_loaded.png")
        // Deterministic teardown (the suite's documented family): close the
        // container's DB so later tests in this JVM get a clean environment.
        runCatching { container.applicationScope.cancel() }
        runCatching { container.database.close() }
        runCatching {
            com.example.infrastructure.persistence.AppDatabase.resetInstanceForProcessDeath()
        }
    }

    @Test
    @Config(qualifiers = "ar-" + RobolectricDeviceQualifiers.Pixel8)
    fun execution_detail_loaded_ar_rtl() {
        captureExecutionDetail("src/test/screenshots/execution_detail", LayoutDirection.Rtl)
    }

    @Test
    @Config(qualifiers = "en-" + RobolectricDeviceQualifiers.Pixel8)
    fun execution_detail_loaded_en_ltr() {
        captureExecutionDetail("src/test/screenshots/execution_detail_en", LayoutDirection.Ltr)
    }
}
