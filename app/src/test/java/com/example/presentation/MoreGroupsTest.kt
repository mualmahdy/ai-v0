package com.example.presentation

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.example.presentation.di.AppContainer
import com.example.presentation.di.MainViewModelFactory
import com.example.presentation.di.ProvidersViewModelFactory
import com.example.presentation.ui.screens.dashboard.DashboardScreen
import com.example.presentation.viewmodel.MainViewModel
import com.example.presentation.viewmodel.ProvidersViewModel
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * ============================================================================
 * MoreGroupsTest — the FIVE-HUB capability deck (Phase 6 §4 / P6-IA)
 * ============================================================================
 *
 * D-15's three groups became the five functional hubs ratified by the
 * Phase-6 contract (§4.2). This suite composes the dashboard over the
 * PRODUCTION wiring (AppContainer factories — the same no-stub contract as
 * NavigationShellTest) and pins the contract's §12.1 information-architecture
 * gate:
 *
 *  - the FIVE hub headers render with their real entries — no dead cards;
 *  - ALL THIRTEEN rows route to their advertised destination, including the
 *    three previously-unproven rows: Health (P6-R06), Budget (over the
 *    EXISTING `budget` route) and the Activity SHORTCUT (the existing
 *    top-level destination id — never a second Activity screen);
 *  - the 320dp one-column CI panel reality still composes the taxonomy;
 *  - the LOCAL search filters entries by their visible names, shows the
 *    honest empty state, and restores on clear.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class MoreGroupsTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var appContainer: AppContainer
    private val createdViewModels = mutableListOf<ViewModel>()

    /** The thirteen (tag → route) rows of the five-hub map (§4.2). */
    private val thirteenEntries = listOf(
        "more_tab_explorer" to "explorer",
        "more_tab_knowledge" to "knowledge",
        "more_tab_files" to "files",
        "more_tab_providers" to "providers",
        "more_tab_decision" to "decision",
        "more_tab_radar" to "radar",
        "more_tab_extensions" to "extensions",
        "more_tab_governance" to "governance",
        "more_tab_budget" to "budget",
        "more_tab_tasks" to "tasks",
        "more_tab_health" to "health",
        "more_tab_activity_shortcut" to "activity",
        "more_tab_settings" to "settings"
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        appContainer = AppContainer(ApplicationProvider.getApplicationContext<Context>())
    }

    @After
    fun tearDown() {
        createdViewModels.forEach { it.viewModelScope.cancel() }
        // CROSS-TEST ISOLATION (the documented process-death pattern):
        // AppDatabase.getInstance is a JVM-level singleton that OUTLIVES each
        // Robolectric test environment. Without closing the shared DB and
        // resetting the singleton, every LATER test in the same JVM inherits
        // a database bound to a DEAD environment — its first query never
        // lands and compose waitUntil calls time out. Production never does
        // this (one open DB per process); the test JVM must.
        // STEP 1 stabilization (Workstream B): cancel the container's OWNED
        // scope and JOIN it before the DB close — every container-owned
        // coroutine is a child of applicationScope, so this deterministically
        // finishes them (a still-cancelling writer landing on the closed DB
        // was a leaked-uncaught-exception source attributed to later tests as
        // UncaughtExceptionsBeforeTest).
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

    private fun composeDashboard(onNavigate: (String) -> Unit) {
        val main = MainViewModelFactory(appContainer).create(MainViewModel::class.java)
            .also { createdViewModels.add(it) }
        val providers = ProvidersViewModelFactory(appContainer).create(ProvidersViewModel::class.java)
            .also { createdViewModels.add(it) }
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MyApplicationTheme {
                    DashboardScreen(
                        viewModel = main,
                        providersViewModel = providers,
                        onNavigate = onNavigate,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }

    @Test
    fun `the five hubs render with their real entries`() {
        composeDashboard(onNavigate = {})

        // TOP band (the initial viewport): the page header, the search, the
        // evidence-derived stats row, and the FIRST hub with its entries.
        listOf(
            "more_page_title", "more_page_subtitle", "more_search_field",
            "more_stat_providers",
            "more_group_knowledge_files", "more_tab_explorer", "more_tab_knowledge",
            "more_tab_files"
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag).assertIsDisplayed()
        }

        // BOTTOM band: the compact rows carry more content per screen than
        // the old tall cards, so a fixed swipe count overshoots and lazy
        // disposal drops earlier rows — each tag is located with the SAME
        // adaptive settled-swipe search the click test uses (stops the
        // moment the tag composes; no overshoot).
        listOf(
            "more_group_intelligence_resources",
            "more_tab_providers", "more_tab_decision", "more_tab_radar",
            "more_tab_extensions",
            "more_group_governance_usage",
            "more_tab_governance", "more_tab_budget", "more_tab_tasks",
            "more_group_monitoring_system",
            "more_tab_health", "more_tab_activity_shortcut",
            "more_group_app_settings",
            "more_tab_settings"
        ).forEach { tag ->
            scrollGridToTag(tag)
        }
        // The evidence-derived stats row.
        composeRule.onNodeWithTag("more_stat_providers").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w320dp-h640dp")
    fun `the grid composes its first viewport at the ONE-COLUMN width - the 320dp CI panel reality`() {
        // PHASE 4 RESPONSIVE (the run-51783331579 root cause, locally
        // reproduced and A/B-confirmed): GridCells.Adaptive collapses to
        // ONE column at ~320dp widths, and a hard GridItemSpan(2) group
        // header cannot fit a one-column line — the span assigner defers it
        // forever and the ENTIRE grid lays out nothing (no crash, no items,
        // an empty scrollable — the CI emulator's default 320px AVD panel
        // is exactly this world, and the nav09/10 device journey died on
        // its empty More screen). The headers span maxLineSpan (the full
        // row at ANY column count) and this pin holds the grid's
        // composition at the one-column width: the first lazy viewport
        // must actually contain the taxonomy's beginning.
        composeDashboard(onNavigate = {})

        composeRule.waitForIdle()
        // The grid is NOT the empty scrollable the deferred span left: the
        // search, the stats row, the first hub header, and the first entry
        // rows all compose at the one-column width.
        composeRule.onNodeWithTag("more_stat_providers").assertIsDisplayed()
        composeRule.onNodeWithTag("more_group_knowledge_files").assertExists()
        composeRule.onNodeWithTag("more_tab_explorer").assertExists()
        composeRule.onNodeWithTag("more_tab_knowledge").assertExists()
    }

    @Test
    fun `every entry click routes to its advertised destination`() {
        val routed = mutableListOf<String>()
        composeDashboard(onNavigate = { routed.add(it) })

        thirteenEntries.forEach { (entryTag, _) ->
            scrollGridToTag(entryTag)
            composeRule.onNodeWithTag(entryTag).performClick()
            composeRule.waitForIdle()
        }
        assertEquals(thirteenEntries.map { it.second }, routed)
        // The previously-unproven routes are now pinned (P6-R06):
        assertTrue(routed.contains("health"))
        assertTrue(routed.contains("budget"))
        // The Activity SHORTCUT reuses the existing top-level destination
        // id — never a new screen id.
        assertTrue(routed.contains("activity"))
    }

    @Test
    fun `the local search filters entries by their visible names and restores on clear`() {
        composeDashboard(onNavigate = {})

        // Type a needle that matches the Budget entry's localized title
        // ("الميزانية" / "Budget" by locale) but nothing else at the row
        // level; the route id itself is also a legal match (§4.4).
        composeRule.onNodeWithTag("more_search_field").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("more_search_field")
            .performTextInput("budget")
        composeRule.waitForIdle()

        // The matching row exists; a NON-matching hub's entry does not.
        composeRule.onNodeWithTag("more_tab_budget").assertExists()
        assertFalse(
            composeRule.onAllNodesWithTag("more_tab_explorer").fetchSemanticsNodes().isNotEmpty()
        )

        // A needle matching nothing shows the honest empty state (no
        // fabricated results, no silent pass-through).
        composeRule.onNodeWithTag("more_search_field")
            .performTextInput("zz-no-such-capability")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("more_search_empty").assertExists()

        // Clearing the search restores the full taxonomy.
        composeRule.onNodeWithTag("more_search_field").performClick()
        composeRule.onNodeWithTag("more_search_field")
            .performTextClearance()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("more_tab_explorer").assertExists()
        composeRule.onNodeWithTag("more_group_knowledge_files").assertExists()
    }

    /**
     * Lazy grids only compose VISIBLE cards — below-the-fold cards enter
     * composition only when the list scrolls to them. PHASE 6 (P6-2 defect,
     * proven with a scratch probe in THIS environment): the old swipe
     * approach is structurally unreliable for the compact 64dp rows —
     * a full-height swipe FLINGS the (short) grid from its top clamp to
     * its bottom clamp in ONE gesture, and the rows in the middle (e.g.
     * more_tab_radar) sit in the composition GAP between the two clamped
     * settled sets: never in the initial viewport, never in the
     * fling-clamped bottom set. Small drags, meanwhile, scroll nothing in
     * Robolectric LEGACY graphics (the class's mode — items measure
     * taller than under NATIVE, which ALSO moves the initial viewport's
     * end). The deterministic instrument is the GRID ITSELF:
     * performScrollToNode walks the lazy axis STEP BY STEP (no fling
     * physics, no gap) and the product tags the scrollable (more_grid)
     * for exactly this.
     */
    private fun scrollGridToTag(tag: String) {
        composeRule.onNodeWithTag("more_grid")
            .performScrollToNode(hasTestTag(tag))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(tag).assertExists()
    }
}
