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
import androidx.test.espresso.Espresso.pressBackUnconditionally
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
 * (the production wiring: the Application-owned AppContainer — one process-
 * wide container, the Workstream A fix — and its own VM factories):
 *
 *  NAV-08-device  The REAL system-back key closes a window-based layer
 *                 (the create-workspace Dialog) FIRST — the underlying
 *                 destination is not popped (the back ladder's degree 1).
 *  NAV-09/10      ACTIVITY RECREATION mid-journey (rotation's mechanism)
 *                 restores the current destination AND the back stack:
 *                 back after the recreation pops to the entry source, not
 *                 to home and not out of the app.
 *                 (Scope note, correction round: this proves Activity
 *                 Recreation ONLY — `scenario.recreate()`. It is NOT
 *                 Process Death Restoration, which remains UNVERIFIED
 *                 until a real process-death test exists.)
 *  NAV-11-device  The REAL back key at the app root follows the platform
 *                 default — the Activity finishes; no silent navigation.
 *
 * NAMING (correction round, Workstream A): these test functions use
 * JVM-valid identifiers WITHOUT spaces. The previous backtick names with
 * spaces (e.g. «NAV-08 the real back key …») compiled in Kotlin but were
 * rejected by D8 at :app:dexBuilderDebugAndroidTest (AGP 9.1.1), failing
 * the whole connected suite before a single test could run.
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
    fun nav08_realBackKeyClosesDialogLayerFirst_theScreenSurvives() {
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
    fun nav09_nav10_activityRecreationRestoresDestinationAndBackStack() {
        awaitShellBoot()
        // Journey: home → More → Explorer (a secondary above its parent tab).
        openMoreAndTapEntry("more_tab_explorer", "screen_workspace_explorer")

        // Recreate the Activity — the mechanism behind ROTATION. This is
        // Activity Recreation, NOT Process Death (the NavController saves/
        // restores its back stack via rememberSaveable, every VM survives in
        // the ViewModelStore — process-death restoration is a DIFFERENT,
        // stronger claim that stays UNVERIFIED until a real process-death
        // test exists).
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
    fun nav11_realBackKeyAtAppRootFinishesActivity_noSilentNavigation() {
        awaitShellBoot()
        // (a) REALLY at the app root first: the work center is the composed
        // destination — the state from which the root-exit contract is
        // asserted.
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()
        // (b) The coordinator does NOT intercept back at the root: no enabled
        // OnBackPressedCallback exists (the JVM matrix pins the same fact over
        // the production wiring — NAV-11's `hasEnabledCallbacks` assertion),
        // so the REAL back key must fall through to the Activity's platform-
        // default finish() — never a silent navigation to another route.
        composeRule.runOnIdle {
            assertTrue(
                "no back consumer may be armed at the app root (TN-01: no silent navigation)",
                !composeRule.activity.onBackPressedDispatcher.hasEnabledCallbacks()
            )
        }
        // (c) THE REAL BACK KEY. STEP 1 FINAL STABILIZATION (Workstream C —
        // the NAV-11 fix): pressBackUnconditionally() instead of pressBack().
        // The contract under test is precisely that the back press FINISHES
        // the Activity, but Espresso.pressBack() asserts the post-condition
        // that the Activity is still RESUMED and threw
        // NoActivityResumedException("Pressed back and killed the app") here —
        // failing the suite before the finish could even be observed. That
        // exception was the HARNESS contradicting the required behavior, not
        // the app violating it. pressBackUnconditionally() sends the same
        // REAL back key with no resumed-activity assumption; the assertions
        // below then prove the required behavior on their own.
        pressBackUnconditionally()
        // (d) The Activity actually finished — the platform default. A silent
        // navigation to Home or any other route would have CONSUMED the key
        // and left the Activity alive and resumed, so `isFinishing` within
        // the timeout proves no silent navigation happened; and any crash on
        // the way out would have failed the suite instead of finishing
        // cleanly.
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.activity.isFinishing || composeRule.activity.isDestroyed
        }
        assertTrue(
            "back at the root must finish the activity (platform default)",
            composeRule.activity.isFinishing || composeRule.activity.isDestroyed
        )
    }
}
