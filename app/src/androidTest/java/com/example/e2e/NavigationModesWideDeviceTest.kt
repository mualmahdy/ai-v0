package com.example.e2e

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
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
 * NavigationModesWideDeviceTest — STEP 2 on-device acceptance, WIDE width
 * ============================================================================
 *
 * STEP 2 FINAL STABILIZATION (Workstream D): the wide-width half of the
 * real-device acceptance matrix. This class FORCES an expanded width
 * class BEFORE its Activity ever launches, on ANY emulator panel: a
 * @BeforeClass `wm size 1080x1920` override (a deterministic wide logical
 * panel — the emulator scales the framebuffer, so it works on any
 * physical panel) followed by a `wm density` override computed from the
 * OVERRIDDEN pixel width so screenWidthDp lands comfortably ≥840dp
 * (1080px → density 196 → ~882dp), with `wm density reset` + `wm size
 * reset` in @AfterClass. The overrides are set while NO Activity of this
 * class exists — the rule launches AFTER @BeforeClass — so the shell
 * composes once, directly in the wide configuration (no mid-test
 * config-change dance).
 *
 * WHY the size override exists (the e2e-device.yml run 48097274703
 * post-mortem): that workflow's android-emulator-runner step passes NO
 * profile, so the AVD is created WITHOUT --device and avdmanager's
 * DEFAULT 320px-wide panel applies. On that panel density scaling ALONE
 * can never reach the expanded class — the formula's 120dpi floor tops
 * out at exactly 320*160/120 = 427dp, the width all three guards reported
 * in that run ("got 427"). Density-only forcing reaches ≥840dp solely on
 * panels ≥660px wide; the size override first makes this class
 * independent of whatever default panel the CI runner du jour creates.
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

    /**
     * Toggles the REAL Switch control inside a tagged settings row.
     *
     * The row tag (SettingsSwitchRow) sits on the LABEL row — which is NOT
     * clickable; only the trailing Switch is. performClick() on the row
     * injects a tap at the ROW's center (androidx ui-test: performClickImpl
     * = performTouchInput { click() }) — that tap lands on the label text
     * and toggles NOTHING: the preference write never happens, so the
     * awaited panel never composes. Cycle-5 e2e (run 48116238400): D7 and
     * D8 both died exactly there — 60s ComposeTimeoutException at
     * awaitTag("secondary_panel") — while D6 stayed green on the SAME run
     * (radio rows ARE row-clickable and the collapse/expand buttons are
     * tagged on their own clickable nodes). The JVM Compose matrix never
     * caught this because NavigationModesTest presets the policy instead
     * of clicking the switch. Fix: target the row's toggleable child — the
     * Switch's own semantics node — and tap IT (the androidx Switch tests'
     * own idiom: onNode(isToggleable()) + pointer input at its center).
     */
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
         * exists: FIRST overrides the display size to a deterministic wide
         * panel (`wm size` works on any physical panel — the emulator
         * scales the framebuffer), THEN computes the density override from
         * the OVERRIDDEN pixel width so screenWidthDp lands comfortably
         * ≥840dp (target 880dp: 1080px → density 196 → ~882dp).
         *
         * The size override is not optional polish: android-emulator-runner
         * with no profile creates the AVD without --device, and the
         * avdmanager default is a 320px-wide panel where density scaling
         * alone tops out at the 120dpi floor → 427dp (run 48097274703: all
         * three guards reported exactly that). See the class header.
         */
        @BeforeClass
        @JvmStatic
        fun forceExpandedWidthClass() {
            execShell("wm size 1080x1920")
            val widthPx = displayWidthPx()
            check(widthPx >= 1080) {
                "the wm size override did not take (wm size still reports " +
                    "${widthPx}px wide) — the wide class cannot run on this display"
            }
            val density = (160 * widthPx / 880).coerceAtLeast(120)
            execShell("wm density $density")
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
            // NOTE: the digit class is written explicitly ([0-9]) instead of
            // the equivalent backslash-d escape — the raw-content API push of
            // ce308a0 mangled that escape into an invalid Kotlin literal and
            // red-lit cycle-6's androidTest compile before any test ran. A
            // backslash-free source is immune to transport mangling; the two
            // forms match exactly the same ASCII digits in java.util.regex.
            val matches = Regex("([0-9]+)x([0-9]+)").findAll(out).toList()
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
        // Enable it through the REAL Settings switch — the actual toggle
        // control, not the tagged label row's center.
        toggleSwitchRow("switch_secondary_enabled")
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
    fun modesD8_adaptiveAtWideWidth_rendersSidebarPerStoredPreference_andOptionalPanel() {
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
        toggleSwitchRow("switch_secondary_enabled")
        awaitTag("secondary_panel")
        // PHASE 4 RESPONSIVE (the mission's EXPANDED rule): at ≥840dp the
        // adaptive side presentation follows the STORED collapse preference
        // («إظهار Rail أو Sidebar وفق التفضيلات والمساحة») — the default
        // EXPANDED preference renders the 220dp sidebar form with a LIVE
        // collapse/expand control (collapsing lands on the real 80dp rail).
        composeRule.onNodeWithTag("btn_sidebar_collapse").assertIsEnabled()
        composeRule.onNodeWithTag("btn_sidebar_collapse").performClick()
        awaitTag("btn_sidebar_expand")
        composeRule.onNodeWithTag("btn_sidebar_expand").assertIsEnabled()
        // Expanding restores the sidebar form through the same control.
        composeRule.onNodeWithTag("btn_sidebar_expand").performClick()
        awaitTag("btn_sidebar_collapse")
    }

    // ------------------------------------------------------------------
    // MODES-D9 — PHASE 4 RESPONSIVE (§2.1): the full HIDE state at a wide
    // width — zero docked width, the persistent TopBar recall, and the
    // drawer's dock affordance re-anchoring the bar with the stored
    // preferences untouched.
    // ------------------------------------------------------------------

    @Test
    fun modesD9_wideSidebarFullyHides_zeroDockedWidth_andDocksBackThroughTheDrawer() {
        awaitShellBoot()
        assertTrue(
            "this class requires a width where the docked sidebar exists (≥600dp), got ${actualWidthDp()}",
            actualWidthDp() >= 600
        )
        switchModeViaSettings(NavigationMode.SIDE)
        awaitTag("main_nav_rail")
        // THE FULL HIDE: the bar disappears COMPLETELY — no 80dp strip
        // pretending to be collapsed — and the persistent TopBar recall
        // (the menu button) appears.
        composeRule.onNodeWithTag("btn_sidebar_hide").performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("main_nav_rail").fetchSemanticsNodes().isEmpty()
        }
        awaitTag("btn_open_nav_drawer")

        // The transient hide NEVER rewrites the stored preferences.
        val stored = runBlocking {
            (composeRule.activity.application as AiV0Application)
                .navigationSettings.loadSettingsOrThrow()
        }
        assertFalse("the stored expanded preference must survive the hide", stored.primarySidebarCollapsed)

        // The recall opens the DRAWER; the dock affordance re-anchors the
        // docked bar (the transient hidden request is released — never a
        // preference write), and the bar is navigable again.
        composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
        awaitTag("nav_drawer_panel")
        composeRule.onNodeWithTag("btn_sidebar_dock").performClick()
        awaitTag("main_nav_rail")
        composeRule.onNodeWithTag("nav_tab_projects").performClick()
        awaitTag("projects_screen")
    }
}
