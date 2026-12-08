package com.example.e2e

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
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
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileInputStream

/**
 * ============================================================================
 * NavigationModesWideDeviceTest — STEP 2 on-device acceptance, WIDE width
 * ============================================================================
 *
 * STEP 2 FINAL STABILIZATION (Workstream D): the wide-width half of the
 * real-device acceptance matrix. The CI emulator's natural width is a
 * compact phone (~411dp), so this class FORCES an expanded width class
 * BEFORE its Activity ever launches: a @BeforeClass `wm density` override
 * computed from the emulator's real pixel width (the density is chosen so
 * screenWidthDp lands ≥840dp — e.g. 1080px → density 196 → ~881dp), and
 * `wm density reset` in @AfterClass. The override is set while NO Activity
 * of this class exists — the rule launches AFTER @BeforeClass — so the
 * shell composes once, directly in the wide configuration (no mid-test
 * config-change dance).
 *
 * Covered here:
 *
 *  MODES-D6  Side mode CAN collapse/expand at a width where expansion is
 *            supported (≥600dp) — the real toggle over the real store,
 *            and the screen never leaves.
 *  MODES-D7  The optional secondary panel APPEARS when enabled through
 *            the real Settings UI at a width that supports it, shows its
 *            real contextual content, and collapses/expands
 *            independently of the primary bar.
 *  MODES-D8  Adaptive at a wide width renders the icon-only rail and the
 *            optional secondary panel per the stored preference (and its
 *            expand control is disabled — the rail is the mode's own
 *            presentation, the A2 contract).
 *
 * The exact breakpoint math (599/600/839/840) stays pinned by the pure
 * and Compose matrices; this class proves the REAL Activity integration
 * and lifecycle behavior at a real wide width.
 *
 * NAMING: JVM-valid identifiers WITHOUT spaces (the D8 rule).
 */
@RunWith(AndroidJUnit4::class)
class NavigationModesWideDeviceTest {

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

    /** The REAL device width in dp, read from the live Activity. */
    private fun actualWidthDp(): Int = composeRule.activity.resources.configuration.screenWidthDp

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
         * Forces the EXPANDED width class before any Activity of this class
         * exists: reads the emulator's real pixel width from `wm size` and
         * sets a density override so screenWidthDp lands comfortably ≥840dp
         * (target 880dp: 1080px → density 196 → ~881dp; the same formula
         * adapts to any panel width).
         */
        @BeforeClass
        @JvmStatic
        fun forceExpandedWidthClass() {
            val widthPx = displayWidthPx()
            val density = (160 * widthPx / 880).coerceAtLeast(120)
            execShell("wm density $density")
        }

        @AfterClass
        @JvmStatic
        fun restoreDensity() {
            execShell("wm density reset")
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
            val matches = Regex("(\\d+)x(\\d+)").findAll(out).toList()
            check(matches.isNotEmpty()) { "cannot parse 'wm size' output: $out" }
            return matches.last().groupValues[1].toInt()
        }
    }

    // ------------------------------------------------------------------
    // MODES-D6 — Side mode collapses/expands at a supported width
    // ------------------------------------------------------------------

    @Test
    fun modesD6_sideModeCollapsesAndExpandsAtSupportedWidth() {
        awaitShellBoot()
        val widthDp = actualWidthDp()
        assertTrue(
            "this class requires a width where expansion is supported (≥600dp), got $widthDp",
            widthDp >= 600
        )
        switchModeViaSettings(NavigationMode.SIDE)
        awaitTag("main_nav_rail")
        // The stored EXPANDED preference applies: the collapse control is
        // composed and ENABLED (this is the width-supported case).
        awaitTag("btn_sidebar_collapse")
        composeRule.onNodeWithTag("btn_sidebar_collapse").assertIsEnabled()
        // A real journey first — the screen must survive the whole cycle.
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitTag("projects_screen")
        // Collapse: the icon-only form, the expand control enabled.
        composeRule.onNodeWithTag("btn_sidebar_collapse").performClick()
        awaitTag("btn_sidebar_expand")
        composeRule.onNodeWithTag("btn_sidebar_expand").assertIsEnabled()
        composeRule.onNodeWithTag("projects_screen").assertIsDisplayed()
        // Expand back: the label form again, the screen never left.
        composeRule.onNodeWithTag("btn_sidebar_expand").performClick()
        awaitTag("btn_sidebar_collapse")
        composeRule.onNodeWithTag("projects_screen").assertIsDisplayed()
    }

    // ------------------------------------------------------------------
    // MODES-D7 — The secondary panel appears when enabled and supported
    // by the current width; collapses independently
    // ------------------------------------------------------------------

    @Test
    fun modesD7_secondaryPanelAppearsWhenEnabledAndSupported_collapsesIndependently() {
        awaitShellBoot()
        assertTrue(
            "this class requires a width that supports the secondary panel (≥600dp for Side), got ${actualWidthDp()}",
            actualWidthDp() >= 600
        )
        switchModeViaSettings(NavigationMode.SIDE)
        awaitTag("main_nav_rail")
        // The panel preference is OFF by default — nothing renders yet.
        assertTagAbsent("secondary_panel")
        // Enable it through the REAL Settings switch.
        composeRule.onNodeWithTag("switch_secondary_enabled").performScrollTo().performClick()
        awaitTag("secondary_panel")
        awaitTag("secondary_context_section_title")
        awaitTag("secondary_pinned_section_title")
        // The contextual section shows the CURRENT destination (Settings —
        // the screen the flip happened on): real context, not a stub.
        awaitTag("secondary_context_destination")
        // The panel's OWN independent collapse (the primary bar keeps its
        // own state; the current screen never leaves).
        composeRule.onNodeWithTag("btn_secondary_collapse").performClick()
        awaitTag("btn_secondary_expand")
        composeRule.onNodeWithTag("btn_secondary_expand").assertIsEnabled()
        awaitTag("screen_settings")
        // Expand the panel back — still independent.
        composeRule.onNodeWithTag("btn_secondary_expand").performClick()
        awaitTag("btn_secondary_collapse")
        awaitTag("screen_settings")
    }

    // ------------------------------------------------------------------
    // MODES-D8 — Adaptive at a wide width: the rail + the optional panel
    // ------------------------------------------------------------------

    @Test
    fun modesD8_adaptiveAtWideWidth_rendersRailAndOptionalPanel_perPreference() {
        awaitShellBoot()
        assertTrue(
            "this class requires the expanded width class (≥840dp) for the adaptive panel, got ${actualWidthDp()}",
            actualWidthDp() >= 840
        )
        switchModeViaSettings(NavigationMode.ADAPTIVE)
        awaitTag("main_nav_rail")
        assertTagAbsent("main_bottom_nav")
        // The panel preference gates the panel even at expanded width.
        assertTagAbsent("secondary_panel")
        composeRule.onNodeWithTag("switch_secondary_enabled").performScrollTo().performClick()
        awaitTag("secondary_panel")
        // The adaptive side presentation is the ICON-ONLY rail — the A2
        // contract on a real Activity: the expand control is DISABLED.
        composeRule.onNodeWithTag("btn_sidebar_expand").assertIsNotEnabled()
    }
}
