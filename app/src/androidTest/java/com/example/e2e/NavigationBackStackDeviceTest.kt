package com.example.e2e

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ============================================================================
 * NavigationBackStackDeviceTest — STEP 1 (navigation back-stack semantics)
 * on-device acceptance suite
 * ============================================================================
 *
 * The JVM matrix (NavigationShellTest NAV-01..NAV-12) drives the shell's
 * back path through the Activity's back DISPATCHER — the honest maximum a
 * Robolectric compose test can do. Three contracts can only be replayed
 * with the REAL system-back key or a REAL Activity recreation, which is
 * what this connected suite (connectedDebugAndroidTest — CI runs it on the
 * API-34 emulator via e2e-device.yml) pins over the REAL MainActivity
 * (the production wiring: its own AppContainer, its own VM factories):
 *
 *  NAV-08-device  The REAL system-back key closes a window-based layer
 *                 (the create-workspace Dialog) FIRST — the underlying
 *                 destination is not popped (the back ladder's degree 1).
 *  NAV-09/10      Activity recreation mid-journey (rotation's mechanism)
 *                 restores the current destination AND the back stack:
 *                 back after the recreation pops to the entry source, not
 *                 to home and not out of the app.
 *  NAV-11-device  The REAL back key at the app root follows the platform
 *                 default — the Activity finishes; no silent navigation.
 */
@RunWith(AndroidJUnit4::class)
class NavigationBackStackDeviceTest {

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

    /** Opens «المزيد» then scrolls to and taps one of its advertised cards. */
    private fun openMoreAndTapEntry(entryTag: String, expectedScreenTag: String) {
        composeRule.onNodeWithTag("nav_tab_more").performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("dashboard_screen").fetchSemanticsNodes().isNotEmpty()
        }
        var swipes = 0
        while (swipes < 12 &&
            composeRule.onAllNodesWithTag(entryTag).fetchSemanticsNodes().isEmpty()
        ) {
            composeRule.onNodeWithTag("dashboard_screen").performTouchInput { swipeUp() }
            swipes++
        }
        composeRule.onNodeWithTag(entryTag).performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag(expectedScreenTag).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(expectedScreenTag).assertIsDisplayed()
    }

    @Test
    fun `NAV-08 the real back key closes the Dialog layer first - the screen survives`() {
        awaitShellBoot()
        // Open the create-workspace DIALOG (a real window-based layer) over
        // the Home work center.
        composeRule.onNodeWithTag("workspace_switcher").performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithText("إنشاء مساحة عمل جديدة").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("إنشاء مساحة عمل جديدة").performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("new_workspace_name").fetchSemanticsNodes().isNotEmpty()
        }
        // THE REAL SYSTEM-BACK KEY: the Dialog's focused window consumes it
        // (DialogWrapper's back key listener → onDismissRequest) — the nav
        // entry below must NOT be popped.
        pressBack()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("new_workspace_name").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()
    }

    @Test
    fun `NAV-09 and NAV-10 activity recreation restores the destination AND the back stack`() {
        awaitShellBoot()
        // Journey: home → More → Explorer (a secondary above its parent tab).
        openMoreAndTapEntry("more_tab_explorer", "screen_workspace_explorer")

        // Recreate the Activity — the mechanism behind rotation and process
        // restoration: the NavController saves/restores its back stack
        // (rememberSaveable), every VM survives or reloads from the store.
        composeRule.activityRule.scenario.recreate()

        // NAV-10: the current destination is restored — still the Explorer,
        // NOT the start destination and NOT a cold home.
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("screen_workspace_explorer").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("screen_workspace_explorer").assertIsDisplayed()

        // NAV-09: the RESTORED STACK still works — back pops to the entry
        // source (More), not to home and not out of the app.
        pressBack()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("dashboard_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("dashboard_screen").assertIsDisplayed()
        assertTrue(
            "back after recreation must land on More (the entry source), not home",
            composeRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isEmpty()
        )
        // And one more pop returns to the work center — the full journey
        // unwinds exactly as it did before the recreation.
        pressBack()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `NAV-11 the real back key at the app root finishes the Activity - no silent navigation`() {
        awaitShellBoot()
        // At the root [home] stack NavController's back callback is disabled
        // — the REAL back key must reach the Activity's default finish()
        // behavior (TN-01: a clear, expected exit; never a silent move to
        // another destination).
        pressBack()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.activity.isFinishing || composeRule.activity.isDestroyed
        }
        assertTrue(
            "back at the root must finish the activity (platform default)",
            composeRule.activity.isFinishing || composeRule.activity.isDestroyed
        )
    }
}
