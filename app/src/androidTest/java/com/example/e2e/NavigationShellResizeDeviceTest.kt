package com.example.e2e

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.AiV0Application
import com.example.MainActivity
import com.example.domain.core.ui.NavigationMode
import com.example.domain.core.ui.NavigationSettings
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileInputStream

/**
 * ============================================================================
 * NavigationShellResizeDeviceTest — PHASE 4 §10.C on a REAL device
 * ============================================================================
 *
 * The Phase 4 execution contract's §10.C width-change test, executed with
 * REAL window resizes on a real emulator: the class forces a MEDIUM-class
 * width (~620dp) BEFORE any Activity exists (the NavigationModesWideDeviceTest
 * wm-size/density precedent — deterministic on any panel), drives the real
 * journey (Side mode + the optional panel enabled through the REAL Settings
 * switch), and then RESIZES the window live (`wm density`) to the expanded
 * class (~900dp) MID-RUN.
 *
 * PROOF LEVEL, named precisely (§10.D's honesty rule applied to §10.C):
 * a `wm` change forces a configuration change, and MainActivity does NOT
 * declare screenSize in configChanges — the Activity therefore RECREATES.
 * The same-ACTIVITY/same-COMPOSITION resize proof is the JVM suite's
 * NavigationModesTest MODES-12 (the harness Box drives the shell's real
 * constraints over one living composition — nothing recreates). THIS
 * class pins what only a real device can: the REAL window resize path —
 * the space rule re-applies on the REAL measured width (hidden at
 * ~620dp: 620 − 220 − 264 = 136 < 320; visible at ~900dp: 416 ≥ 360),
 * and the current destination, the back stack and EVERY stored
 * preference survive the forced recreation — the panel returns per the
 * user's stored preferences, never a fabricated state.
 *
 * Covered here:
 *
 *  RESZ-D1 At the medium width the panel enabled through the REAL switch
 *          stays HIDDEN by the space rule — and the stored enable flag is
 *          NOT rewritten (§7).
 *  RESZ-D2 The live `wm density` resize to ~900dp brings the panel back
 *          per the stored preference, the destination restores, and back
 *          pops to the journey's entry source (the back stack survived).
 *
 * NAMING: JVM-valid identifiers WITHOUT spaces (the D8 rule).
 */
@RunWith(AndroidJUnit4::class)
class NavigationShellResizeDeviceTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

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

    /** The REAL device width in dp, read from the live Activity. */
    private fun actualWidthDp(): Int = composeRule.activity.resources.configuration.screenWidthDp

    /** Toggles the REAL Switch control inside a tagged settings row. */
    private fun toggleSwitchRow(tag: String) {
        composeRule.onNodeWithTag(tag).performScrollTo()
        composeRule.onNodeWithTag(tag)
            .onChildren()
            .filterToOne(isToggleable())
            .performClick()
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
        runCatching {
            runBlocking {
                (composeRule.activity.application as AiV0Application)
                    .navigationSettings.savePolicy(NavigationSettings.DEFAULT)
            }
        }
    }

    companion object {
        /**
         * Forces the MEDIUM width class before any Activity of this class
         * exists: the wide-panel override (1080x1920) first, then the
         * density override computed for a ~620dp logical width —
         * 1080px / density 278 → ~621dp ( comfortably inside 600–839).
         */
        @BeforeClass
        @JvmStatic
        fun forceMediumWidthClass() {
            execShell("wm size 1080x1920")
            val widthPx = displayWidthPx()
            check(widthPx >= 1080) {
                "the wm size override did not take (wm size still reports " +
                    "${widthPx}px wide) — the resize class cannot run on this display"
            }
            execShell("wm density 278")
        }

        @AfterClass
        @JvmStatic
        fun restoreDisplay() {
            execShell("wm density reset")
            execShell("wm size reset")
        }

        /** Runs a shell command as the instrumentation (shell) user and drains its output. */
        private fun execShell(command: String): String {
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            val parcel = automation.executeShellCommand(command)
            return parcel.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { it.readBytes() }.toString(Charsets.UTF_8)
            }
        }

        /** The current display width in px (the OVERRIDE size if one is set, else the physical). */
        private fun displayWidthPx(): Int {
            val out = execShell("wm size")
            val matches = Regex("([0-9]+)x([0-9]+)").findAll(out).toList()
            check(matches.isNotEmpty()) { "cannot parse 'wm size' output: $out" }
            return matches.last().groupValues[1].toInt()
        }
    }

    // ------------------------------------------------------------------
    // RESZ-D1 — at ~620dp the panel stays HIDDEN by the space rule and
    // the stored enable flag is NEVER rewritten
    // ------------------------------------------------------------------

    @Test
    fun reszD1_mediumWidthHidesThePanelBySpaceWithoutRewritingThePreference() {
        awaitShellBoot()
        val widthDp = actualWidthDp()
        assertTrue(
            "this phase requires the MEDIUM class (600–839dp), got $widthDp",
            widthDp in 600 until 840
        )
        switchModeViaSettings(NavigationMode.SIDE)
        awaitTag("main_nav_rail")
        // The panel preference is OFF by default — nothing renders yet.
        assertTagAbsent("secondary_panel")
        // Enable it through the REAL Settings switch (the actual toggle
        // control — the device suite's documented idiom).
        toggleSwitchRow("switch_secondary_enabled")
        // THE SPACE RULE, live: ~620dp with both bars in their expanded
        // forms (220 + 264) leaves ~136dp < 320dp (M for MEDIUM) — the
        // panel stays HIDDEN.
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isNotEmpty()
        }
        assertTagAbsent("secondary_panel")
        // …and the STORED enable flag was NEVER rewritten by the hide —
        // the space rule is width-scoped, never a persisted state change
        // (§7). Read the store's own truth (the diagnostic read, not the
        // DEFAULT-masked load).
        val stored = runBlocking {
            (composeRule.activity.application as AiV0Application)
                .navigationSettings.loadSettingsOrThrow()
        }
        assertTrue(
            "the enable flag must stay stored ON behind the space hide",
            stored.secondaryPanelEnabled
        )
        assertFalse("the panel's own collapse preference is untouched", stored.secondaryPanelCollapsed)
        assertFalse("the primary's preference is untouched", stored.primarySidebarCollapsed)
    }

    // ------------------------------------------------------------------
    // RESZ-D2 — the live resize to ~900dp brings the panel back per the
    // stored preference; the destination and the back stack survive
    // ------------------------------------------------------------------

    @Test
    fun reszD2_liveResizeToExpandedReturnsThePanelAndKeepsTheJourney() {
        awaitShellBoot()
        val widthDp = actualWidthDp()
        assertTrue(
            "this phase starts in the MEDIUM class (600–839dp), got $widthDp",
            widthDp in 600 until 840
        )
        // A real journey first: side mode + the panel enabled, then a
        // non-Home destination (Projects) open when the resize lands.
        switchModeViaSettings(NavigationMode.SIDE)
        awaitTag("main_nav_rail")
        toggleSwitchRow("switch_secondary_enabled")
        // The medium width keeps the panel hidden (the space rule)…
        assertTagAbsent("secondary_panel")
        // …so leave Settings and open the Projects tab — the destination
        // that must survive the live resize.
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitTag("projects_screen")
        assertTagAbsent("secondary_panel")

        // THE LIVE RESIZE: density 192 → 1080px = 900dp (the expanded
        // class). This forces a REAL window resize mid-run — the Activity
        // recreates (screenSize is not in configChanges; named honestly in
        // the class header — the same-composition proof is the JVM
        // MODES-12 pin).
        execShell("wm density 192")

        // THE RESTORE CONTRACT: the panel RETURNS per the stored
        // preference (900 − 220 − 264 = 416 ≥ 360), on the SAME journey —
        // the destination restored to Projects (never a reset to Home).
        awaitTag("secondary_panel")
        awaitTag("projects_screen")
        assertTagAbsent("home_screen")

        // And the back stack survived the resize + recreation: back from
        // Projects pops to its entry source (Home — the tab-switch
        // parent), with the panel still composed.
        composeRule.runOnIdle {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        awaitTag("home_screen")
        awaitTag("secondary_panel")

        // Restore the medium-class density for the NEXT test in this class
        // (each test boots its own Activity at the class-level width).
        execShell("wm density 278")
    }
}
