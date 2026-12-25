package com.example.e2e

import android.app.Activity
import android.app.Application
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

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
 *                 (Final stabilization, Workstream C: the finish is
 *                 observed through an Application.ActivityLifecycleCallbacks
 *                 observer registered BEFORE the key press — the previous
 *                 version polled the Activity through ActivityScenario
 *                 AFTER destruction, which threw "Cannot run onActivity
 *                 since Activity has been destroyed already": a test-
 *                 OBSERVATION defect, not a production Back defect. The
 *                 production contract itself is unchanged.)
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
        // THE LAZY-COMPOSITION SETTLE (the run-51740983929 lesson — the
        // same class the grid's own JVM suite, MoreGroupsTest, documents):
        // waitUntil polls WITHOUT idle-syncing, so the dashboard_screen tag
        // exists the moment the destination composes while the
        // LazyVerticalGrid's entry cards compose one frame later, at the
        // first layout pass. Probing for the cards in that gap races the
        // grid's lazy composition: the swipe loop starts on an empty tree,
        // and by the time the grid settles the first swipe has already
        // scrolled the top-group cards ABOVE the viewport — unreachable by
        // any further upward swipes. Settle the frame first, THEN probe:
        // the top-group cards are always inside the FIRST lazy viewport.
        composeRule.waitForIdle()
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
        // PHASE 3 / R-L4: the dialog affordance resolves from the SAME
        // resource the shell renders (shell_create_workspace) — the
        // values-en table added by Phase 3 makes the TEST locale (the
        // emulator's en-US default) render the ENGLISH label, so a
        // hard-coded Arabic literal here would time out forever.
        val createWorkspaceLabel =
            composeRule.activity.getString(com.example.R.string.shell_create_workspace)
        composeRule.onNodeWithTag("workspace_switcher").performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithText(createWorkspaceLabel).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(createWorkspaceLabel).performClick()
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
        // BOTH pre-press reads happen while the Activity is alive and
        // resumed; NOTHING after the press touches the Activity, the rule,
        // or ActivityScenario (see (c)).
        val rootActivity = composeRule.activity
        composeRule.runOnIdle {
            assertTrue(
                "no back consumer may be armed at the app root (TN-01: no silent navigation)",
                !rootActivity.onBackPressedDispatcher.hasEnabledCallbacks()
            )
        }
        // (c) THE OBSERVATION HARNESS (final stabilization, Workstream C):
        // an Application.ActivityLifecycleCallbacks observer registered
        // BEFORE the key press records the Activity's finishing state
        // DURING its own destruction — the only reliable observation
        // point. The previous version polled
        // `composeRule.activity.isFinishing` AFTER the press; that getter
        // goes through ActivityScenario.onActivity, which throws "Cannot
        // run onActivity since Activity has been destroyed already" the
        // moment the (REQUIRED!) finish lands — the harness contradicting
        // the behavior under test, exactly the deferred CI failure.
        val app = rootActivity.application
        val destroyedByFinish = AtomicBoolean(false)
        val targetDestroyed = AtomicBoolean(false)
        val destructionObserved = CountDownLatch(1)
        val observer = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityDestroyed(activity: Activity) {
                if (activity === rootActivity) {
                    // Captured DURING the destroy callback: a finish()
                    // destruction carries isFinishing == true; a
                    // config-change or unrelated destruction carries
                    // false and fails the assertion below — an honest
                    // FINISH check, not a "disappeared" check.
                    destroyedByFinish.set(activity.isFinishing)
                    targetDestroyed.set(true)
                    destructionObserved.countDown()
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: android.os.Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: android.os.Bundle) {}
        }
        app.registerActivityLifecycleCallbacks(observer)
        try {
            // (d) THE REAL BACK KEY. pressBackUnconditionally() injects the
            // actual KEYCODE_BACK through the Activity's window with NO
            // resumed-Activity post-condition (plain pressBack() would
            // throw NoActivityResumedException when the finish SUCCEEDS —
            // the harness contradicting the required behavior). Production
            // behavior is NOT changed to satisfy the test.
            pressBackUnconditionally()
            // (e) Bounded latch wait on the OBSERVER — never on the rule or
            // the scenario. A crash on the way out fails the whole run by
            // itself (the instrumentation propagates it), so reaching this
            // assertion with the finished flag set means a clean,
            // platform-default finish — not an unrelated disappearance.
            val observed = destructionObserved.await(60, TimeUnit.SECONDS)
            assertTrue(
                "the root Activity's destruction must be observed within the timeout",
                observed
            )
            assertTrue(
                "the destroyed Activity must be the root Activity under test",
                targetDestroyed.get()
            )
            assertTrue(
                "back at the root must FINISH the activity (platform default) — isFinishing must be true during destruction",
                destroyedByFinish.get()
            )
        } finally {
            app.unregisterActivityLifecycleCallbacks(observer)
        }
    }
}
