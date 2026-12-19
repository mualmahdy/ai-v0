package com.example.e2e

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.AiV0Application
import com.example.MainActivity
import com.example.domain.core.ui.NavigationMode
import com.example.domain.core.ui.NavigationSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ============================================================================
 * NavigationModesDeviceTest — STEP 2 (navigation modes) on-device acceptance
 * ============================================================================
 *
 * STEP 2 FINAL STABILIZATION (Workstream D): NavigationModesTest provides
 * Compose coverage over the production wiring on the JVM (Robolectric);
 * these tests are the minimum REAL-DEVICE acceptance coverage for the
 * D-14 navigation shell — the REAL MainActivity booted by the REAL
 * AiV0Application/AppContainer wiring (the production DataStore owner),
 * driven through the REAL Settings surface, on the emulator's ACTUAL
 * width (the exact 600dp/840dp boundaries stay pinned by the pure and
 * Compose matrices — NavigationLayoutResolverTest and NavigationModesTest).
 *
 * Covered here (the compact-width class; the wide-width coverage is
 * NavigationModesWideDeviceTest):
 *
 *  MODES-D1  Bottom mode renders the bottom bar and does NOT render the
 *            primary side bar (or the secondary panel).
 *  MODES-D2  Side mode renders the PRIMARY side bar; at this device's
 *            actual width the compact presentation exposes NO enabled
 *            expand action (the A2 contract, on a real Activity).
 *  MODES-D3  Adaptive selects the correct presentation for the ACTUAL
 *            device width.
 *  MODES-D4  Changing the selected mode through the REAL Settings UI
 *            preserves the current destination, the back stack and the
 *            workspace context.
 *  MODES-D5  A full settings round trip does not create another DataStore
 *            instance and does not crash the Activity across recreation
 *            (the Stage-7 "multiple DataStores active for the same file"
 *            regression class).
 *
 * NAMING: JVM-valid identifiers WITHOUT spaces (the D8 rule the connected
 * suite learned the hard way — see NavigationBackStackDeviceTest's header).
 *
 * ISOLATION: every test selects ITS OWN mode through the real Settings
 * surface before asserting (no dependence on the stored policy at boot);
 * @After restores the DEFAULT policy through the SAME production store so
 * the other classes of this instrumentation process boot from a clean
 * state.
 */
@RunWith(AndroidJUnit4::class)
class NavigationModesDeviceTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    /** Waits for the REAL app shell (AppLock policy load + bootstrap). */
    private fun awaitShellBoot() {
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("bootstrap_failure_gate").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            "the app must boot past the failure gate on a clean device",
            composeRule.onAllNodesWithTag("bootstrap_failure_gate").fetchSemanticsNodes().isEmpty()
        )
    }

    /**
     * MODES-D5's post-recreation boot wait.
     *
     * Step 1's back-stack contract makes the back stack SURVIVE recreation,
     * so the restored shell composes the destination the test was actually
     * driving — Settings (btn_open_settings pushed it above home) — NOT
     * home_screen. Waiting for home_screen here would time out against a
     * CORRECT restoration: cycle-5 e2e (run 48116238400) failed D5 exactly
     * here — 60s ComposeTimeoutException at the post-recreate
     * awaitShellBoot(), with neither home_screen nor the failure gate ever
     * composed because the composed screen was screen_settings. Accept any
     * live shell destination, then hold the same failure-gate invariant.
     */
    private fun awaitShellBootAcrossRecreation() {
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("bootstrap_failure_gate").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            "the app must boot past the failure gate across recreation",
            composeRule.onAllNodesWithTag("bootstrap_failure_gate").fetchSemanticsNodes().isEmpty()
        )
    }

    private fun awaitTag(tag: String) {
        composeRule.waitUntil(timeoutMillis = 60_000) {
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

    private fun waitBottomBar() {
        awaitTag("main_bottom_nav")
    }

    private fun waitRail() {
        awaitTag("main_nav_rail")
    }

    /** Flips the mode through the REAL Settings surface (radio click). */
    private fun switchModeViaSettings(newMode: NavigationMode) {
        if (composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isEmpty()) {
            composeRule.onNodeWithTag("btn_open_settings").performClick()
            awaitTag("screen_settings")
        }
        val radioTag = when (newMode) {
            NavigationMode.BOTTOM -> "radio_nav_mode_bottom"
            NavigationMode.SIDE -> "radio_nav_mode_side"
            NavigationMode.ADAPTIVE -> "radio_nav_mode_adaptive"
        }
        if (composeRule.onAllNodesWithTag(radioTag).fetchSemanticsNodes().isEmpty()) {
            composeRule.onNodeWithTag("settings_cat_navigation").performScrollTo().performClick()
        }
        composeRule.onNodeWithTag(radioTag).performScrollTo().performClick()
    }

    @After
    fun resetNavigationPolicyToDefault() {
        // The store this suite writes through the real Settings UI IS the
        // production Application-owned DataStore; restore the DEFAULT
        // policy so the other classes of this instrumentation process
        // (and the next run) boot from the clean default.
        runCatching {
            runBlocking {
                (composeRule.activity.application as AiV0Application)
                    .navigationSettings.savePolicy(NavigationSettings.DEFAULT)
            }
        }
    }

    // ------------------------------------------------------------------
    // MODES-D1 — Bottom mode renders the bottom bar, never the side bar
    // ------------------------------------------------------------------

    @Test
    fun modesD1_bottomModeRendersBottomBar_noPrimarySideBar() {
        awaitShellBoot()
        switchModeViaSettings(NavigationMode.BOTTOM)
        waitBottomBar()
        assertTagAbsent("main_nav_rail")
        assertTagAbsent("secondary_panel")
        // The stored Lock Taskbar default is ON (locked): the shared bar
        // is pinned — NO hide affordance (the A1 effective setting, on a
        // real Activity: the Bottom-only control exists only in Bottom).
        assertTagAbsent("bottom_nav_hide_affordance")
        // The bar navigates through the single coordinator.
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitTag("projects_screen")
    }

    // ------------------------------------------------------------------
    // MODES-D2 — Side mode renders the primary side bar; at this device's
    // actual width the compact presentation has no enabled expand action
    // ------------------------------------------------------------------

    @Test
    fun modesD2_sideModeRendersPrimarySideBar_compactPresentationHasNoEnabledExpand() {
        awaitShellBoot()
        switchModeViaSettings(NavigationMode.SIDE)
        waitRail()
        assertTagAbsent("main_bottom_nav")
        // The A2 contract against the REAL Activity: where the width
        // forces the icon-only form, the expand control exists but is
        // DISABLED (never a clickable no-op); where the width supports
        // expansion the control is enabled. The branch follows the ACTUAL
        // device width — the CI emulator is a compact phone.
        val widthDp = composeRule.activity.resources.configuration.screenWidthDp
        if (widthDp < 600) {
            composeRule.onNodeWithTag("btn_sidebar_expand").assertIsNotEnabled()
        } else {
            // width ≥600dp: the stored EXPANDED default applies and the
            // collapse control is actionable.
            composeRule.onNodeWithTag("btn_sidebar_collapse").assertIsDisplayed()
        }
        // The side bar still navigates in its compact form.
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitTag("projects_screen")
    }

    // ------------------------------------------------------------------
    // MODES-D3 — Adaptive selects the correct presentation for the ACTUAL
    // device width
    // ------------------------------------------------------------------

    @Test
    fun modesD3_adaptivePicksThePresentationForTheActualDeviceWidth() {
        awaitShellBoot()
        switchModeViaSettings(NavigationMode.ADAPTIVE)
        val widthDp = composeRule.activity.resources.configuration.screenWidthDp
        if (widthDp < 600) {
            // The actual width is compact: the adaptive presentation is
            // the shared bottom bar (pinned — no Bottom-only affordance).
            waitBottomBar()
            assertTagAbsent("main_nav_rail")
            assertTagAbsent("bottom_nav_hide_affordance")
        } else {
            // The actual width is medium+: the adaptive presentation is
            // the icon-only rail (its expand control is disabled — the
            // rail is the mode's own presentation).
            waitRail()
            assertTagAbsent("main_bottom_nav")
            composeRule.onNodeWithTag("btn_sidebar_expand").assertIsNotEnabled()
        }
    }

    // ------------------------------------------------------------------
    // MODES-D4 — Changing the selected mode through the REAL Settings UI
    // preserves the current destination, the back stack and the workspace
    // ------------------------------------------------------------------

    @Test
    fun modesD4_modeSwitchThroughRealSettings_preservesDestinationBackStackAndContext() {
        awaitShellBoot()
        val app = composeRule.activity.application as AiV0Application
        // The workspace context the shell composes on — captured BEFORE.
        composeRule.waitUntil(timeoutMillis = 60_000) {
            app.appContainer.workspaceRuntimeService.activeWorkspace.value != null
        }
        val workspaceBefore = app.appContainer.workspaceRuntimeService.activeWorkspace.value?.id
        // A real journey first: home → projects (a top-level tab).
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitTag("projects_screen")
        // Open Settings (a SECONDARY pushed on top of projects)…
        composeRule.onNodeWithTag("btn_open_settings").performClick()
        awaitTag("screen_settings")
        // …and flip the mode from there (the live re-shell through the
        // production DataStore flow).
        switchModeViaSettings(NavigationMode.SIDE)
        // THE CONTRACT: the re-shell is chrome-only — the CURRENT
        // destination (Settings, itself a secondary) is still composed…
        awaitTag("screen_settings")
        // …the shell re-shelled to the side bar presentation…
        waitRail()
        // …the workspace context is untouched…
        assertEquals(workspaceBefore, app.appContainer.workspaceRuntimeService.activeWorkspace.value?.id)
        // …and the BACK STACK survived the mode switch: back pops to
        // PROJECTS (the entry source) — never a reset, never a loss.
        pressBack()
        awaitTag("projects_screen")
    }

    // ------------------------------------------------------------------
    // MODES-D5 — A settings round trip never creates a second DataStore
    // and never crashes the Activity across recreation
    // ------------------------------------------------------------------

    @Test
    fun modesD5_settingsRoundTrip_oneDataStoreInstance_noCrashAcrossRecreation() {
        awaitShellBoot()
        val app = composeRule.activity.application as AiV0Application
        val storeInstanceBefore = app.navigationSettings
        // The full mode round trip through the REAL Settings surface.
        switchModeViaSettings(NavigationMode.SIDE)
        waitRail()
        switchModeViaSettings(NavigationMode.BOTTOM)
        waitBottomBar()
        switchModeViaSettings(NavigationMode.ADAPTIVE)
        // THE CONTRACT (one production DataStore per process): the SAME
        // Application-owned instance serves every write…
        assertTrue(
            "the navigation settings store must stay the SAME Application-owned instance",
            app.navigationSettings === storeInstanceBefore
        )
        // The ADAPTIVE leg is the only one of the three with NO re-shell
        // observation to settle on: at this suite's compact width the
        // adaptive presentation is IDENTICAL to the bottom bar already on
        // screen (the SIDE/BOTTOM legs above settle on waitRail()/
        // waitBottomBar() — the re-shell PROVES their writes landed;
        // adaptive-at-compact re-shells into the very bar already
        // composed). Reading the store IMMEDIATELY therefore races the
        // in-flight DataStore edit — e2e run 48097274703 failed exactly
        // here with the STALE previous mode ("expected:<ADAPTIVE> but
        // was:<BOTTOM>" — BOTTOM being the mode written and visually
        // confirmed moments earlier; the DEFAULT mode is ADAPTIVE, so a
        // fallback would NOT have produced BOTTOM). Settle the write
        // through the store's OWN Flow, bounded — the same
        // observation-harness class as NAV-11's fb73be1 fix: observe the
        // asynchronous truth instead of racing it. If the radio-driven
        // write never lands, the bounded wait FAILS the test — with the
        // store's ACTUAL value and the shell's live radio state attached
        // to the failure (the run-309 timeout carried no such evidence;
        // the next red cycle must explain itself).
        try {
            runBlocking {
                withTimeout(60_000) {
                    storeInstanceBefore.settings.first { it.mode == NavigationMode.ADAPTIVE }
                }
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            val storedNow = runBlocking {
                kotlinx.coroutines.withTimeout(10_000) { storeInstanceBefore.loadSettings() }
            }
            val adaptiveRadioComposed = composeRule.onAllNodesWithTag("radio_nav_mode_adaptive")
                .fetchSemanticsNodes().isNotEmpty()
            val adaptiveRadioSelected = adaptiveRadioComposed && runCatching {
                val cfg = composeRule.onNodeWithTag("radio_nav_mode_adaptive")
                    .fetchSemanticsNode().config
                val selectedKey = androidx.compose.ui.semantics.SemanticsProperties.Selected
                cfg.contains(selectedKey) && cfg[selectedKey]
            }.getOrDefault(false)
            throw AssertionError(
                "the ADAPTIVE write never reached the DataStore within 60s — store held " +
                    "mode=${storedNow.mode} lockTaskbar=${storedNow.lockTaskbar}; the radio row " +
                    "was composed=$adaptiveRadioComposed selected=$adaptiveRadioSelected " +
                    "(selected=true + stale mode proves the radio's onClick ran but its write " +
                    "never landed — capture this message with the run's artifacts)",
                e
            )
        }
        runBlocking {
            assertEquals(NavigationMode.ADAPTIVE, storeInstanceBefore.loadSettings().mode)
        }
        // …and an Activity recreation in the SAME process borrows the SAME
        // store — the Stage-7 regression class ("multiple DataStores
        // active for the same file") would crash exactly here.
        composeRule.activityRule.scenario.recreate()
        awaitShellBootAcrossRecreation()
        assertTrue(
            "recreation must reuse the SAME store instance (no Activity-owned store)",
            app.navigationSettings === storeInstanceBefore
        )
        runBlocking {
            assertEquals(
                "the policy must survive the recreation through the same store",
                NavigationMode.ADAPTIVE,
                app.navigationSettings.loadSettings().mode
            )
        }
        // And the shell still renders the adaptive presentation for this
        // device's actual width (the recreation did not strand the shell).
        val widthDp = composeRule.activity.resources.configuration.screenWidthDp
        if (widthDp < 600) {
            waitBottomBar()
        } else {
            waitRail()
        }
        // Activity Recreation coverage only — NOT process death (that
        // stronger claim stays UNVERIFIED; see the honest-scope note in
        // NavigationBackStackDeviceTest's header).
        assertFalse(composeRule.activity.isFinishing)
    }
}
