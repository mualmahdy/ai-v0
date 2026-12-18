package com.example.e2e

import android.app.LocaleManager
import android.view.View
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.AiV0Application
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ============================================================================
 * LanguageSwitchDeviceTest — TN-13 (Phase 3 / D-16 / OD-05) on-device
 * acceptance: switching the language while standing in a DEEP screen.
 * ============================================================================
 *
 * The API 33+ OFFICIAL path, live: the CI emulator (API 34, e2e-device.yml)
 * runs the REAL framework — `LocaleManager.setApplicationLocales()`
 * persists the choice in system storage, applies it as a real configuration
 * change, recreates the activity itself, and the app's resources re-resolve
 * (Arabic from values/ · English from values-en). The JVM matrix
 * (LanguageSwitchJourneyTest @ 24–32 compat; LanguageSwitchFrameworkPathTest
 * @ 33+ store/read paths) pins the same contracts at the unit level; THIS
 * suite is the live-framework adjudication of the journey.
 *
 * ORDER-INDEPENDENCE (the CI adjudication lesson, run 282+): the framework
 * per-app store is PROCESS-GLOBAL and OUTLIVES every test method and class —
 * a test that ends in Arabic silently re-bases every later method's
 * "boots in English" premise (and any later class's). Every method therefore
 * starts from a SELF-ESTABLISHED baseline (applyPreference(SYSTEM) + a wait
 * until the CURRENT activity's effective locale is English), and the class
 * @After resets to SYSTEM so nothing leaks into the suite's later classes.
 *
 * NAMING (the repo's standing correction): JVM-valid identifiers WITHOUT
 * spaces (D8 rejects backtick names at dexBuilderDebugAndroidTest).
 */
@RunWith(AndroidJUnit4::class)
class LanguageSwitchDeviceTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** The application through the instrumentation's target context — NEVER
     *  through composeRule.activity (which is mid-recreation at the switch
     *  points and DESTROYED by test 3's reopen leg / the @After cleanup).
     *  The cast target is the target context's APPLICATION — the process's
     *  single AiV0Application (the manifest's android:name) — NEVER the
     *  ContextImpl itself: applicationContext is process-scoped and stays
     *  valid across activity destruction and mid-recreation, which is
     *  exactly what the @After reset and test 3's post-reopen resolution
     *  need. (The definitive CI cycle caught the a92b1bd rewrite casting
     *  the context directly: an unconditional ContextImpl CCE at every
     *  app() call.) */
    private fun app(): AiV0Application =
        InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as AiV0Application

    /** The deterministic per-test baseline: release any override a previous
     *  method/class may have persisted, then wait for the CURRENT activity
     *  to actually resolve English (the framework applies the empty per-app
     *  list and recreates as needed). Idempotent: a no-op when already at
     *  the system default.
     *
     *  POLL DISCIPLINE (the harness lesson of the two harness-fix rounds):
     *  the per-app write can trigger a REAL framework recreation, and the
     *  activity accessor THROWS while that window is open (the old activity
     *  already destroyed, the new one not yet created). The poll therefore
     *  (a) first waits for the write to land in the framework store (the
     *  write authority on 33+) and (b) treats a transiently-invalid
     *  activity as "not yet at the baseline" instead of letting the
     *  accessor's exception kill the wait from inside the poll loop. */
    private fun ensureEnglishBaseline() {
        runBlocking {
            app().appLanguageController.applyPreference(
                com.example.domain.core.ui.AppLanguagePreference.SYSTEM
            )
        }
        composeRule.waitUntil(timeoutMillis = 90_000) {
            val stored = app().getSystemService(LocaleManager::class.java)?.applicationLocales
            stored == null || stored.isEmpty
        }
        composeRule.waitUntil(timeoutMillis = 90_000) {
            try {
                composeRule.activity.resources.configuration.locales.get(0)?.language == "en"
            } catch (t: Throwable) {
                // Mid-recreation: the tracked activity is transiently not in
                // a queryable state — the baseline has not settled yet.
                false
            }
        }
    }

    /** The class-leak cleanup: the framework per-app store outlives the
     *  class — reset to SYSTEM so the suite's later classes inherit the
     *  honest system default. A pure controller write; NO UI interaction
     *  (the rule's activity may already be destroyed). */
    @After
    fun resetToSystemAfterTest() {
        runBlocking {
            app().appLanguageController.applyPreference(
                com.example.domain.core.ui.AppLanguagePreference.SYSTEM
            )
        }
    }

    private fun awaitShellBoot() {
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("bootstrap_failure_gate").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            "the app must boot past the failure gate on a clean device",
            composeRule.onAllNodesWithTag("bootstrap_failure_gate").fetchSemanticsNodes().isEmpty()
        )
    }

    /** The CURRENT activity's own string resolution — follows the live
     *  per-app locale (Arabic after an ar override; English after en). */
    private fun currentLanguageCategoryLabel(): String =
        composeRule.activity.getString(R.string.settings_cat_language)

    /** The label a given locale renders — resolved through a CONFIGURATION-
     *  PINNED context created from the PROCESS-SCOPED application, NEVER
     *  from composeRule.activity: these labels are evaluated inside poll
     *  loops that run straight through the framework's recreation window,
     *  where the activity accessor would throw (the labelFor precedent on
     *  the JVM half of the matrix — the same app-context resolution). */
    private fun localeForcedLabel(languageTag: String): String {
        val config = android.content.res.Configuration()
        config.setLocale(java.util.Locale.forLanguageTag(languageTag))
        return app().createConfigurationContext(config).getString(R.string.settings_cat_language)
    }

    /** The durable session count for the ACTIVE workspace (the registry
     *  the studio persists through — a new session would add a row). */
    private fun durableSessionCount(): Int = runBlocking {
        val container = app().appContainer
        val wsId = container.workspaceRuntimeService.awaitActiveWorkspaceId(timeoutMs = 90_000)
            ?: error("workspace runtime never became active")
        val ws = container.workspaceRuntimeService.activeWorkspace.value
            ?: error("active workspace mirror missing")
        container.database.conversationSessionDao()
            .forWorkspaceAndProjectOnce(wsId, ws.activeProjectId.takeIf { it > 0L })
            .size
    }

    private fun pickLanguage(radioTag: String) {
        composeRule.onNodeWithTag("settings_categories_list")
            .performScrollToNode(
                androidx.compose.ui.test.hasTestTag("settings_cat_language")
            )

        // The explicit existence wait keeps the click off a node that is
        // still settling after the scroll (the pickLanguage robustness
        // lesson from the harness-fix sessions).
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("settings_cat_language")
                .fetchSemanticsNodes()
                .size == 1
        }

        composeRule.onNodeWithTag("settings_cat_language").performClick()

        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag(radioTag)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeRule.onNodeWithTag(radioTag)
            .performScrollTo()
            .performClick()
    }

    private fun openSettingsFromCurrentScreen() {
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("btn_open_settings").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("btn_open_settings").performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun assertEffectiveLanguage(languageTag: String) {
        val activity = composeRule.activity
        assertEquals(
            "the activity's effective locale must be $languageTag",
            languageTag,
            activity.resources.configuration.locales.get(0)?.language
        )
        val expectedDirection = if (languageTag == "ar") {
            View.LAYOUT_DIRECTION_RTL
        } else {
            View.LAYOUT_DIRECTION_LTR
        }
        assertEquals(
            "the activity's layout direction must follow the effective locale",
            expectedDirection,
            activity.resources.configuration.layoutDirection
        )
        assertEquals(
            "the window itself must be mirrored consistently",
            expectedDirection,
            activity.window.decorView.layoutDirection
        )
        assertEquals(
            "the CURRENT activity's own string resolution must render the $languageTag resource",
            localeForcedLabel(languageTag),
            currentLanguageCategoryLabel()
        )
    }

    // ------------------------------------------------------------------
    // TN-13 — the full live journey (EN boot → deep screen → switch AR)
    // ------------------------------------------------------------------

    @Test
    fun tn13_deepScreenLanguageSwitch_preservesDestinationSessionWorkspaceMessages() {
        awaitShellBoot()
        ensureEnglishBaseline()
        assertEffectiveLanguage("en")

        // ---- The real working context: a session + a durable marker turn.
        val marker = "TN13 live marker 132"
        val sessionCountBefore = durableSessionCount()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("btn_home_new_session").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("btn_home_new_session").performClick()
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("agent_studio_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("prompt_text_field").performTextInput(marker)
        composeRule.onNodeWithTag("execute_prompt_button").performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithText(marker).fetchSemanticsNodes().isNotEmpty()
        }
        val sessionCountWithJourney = durableSessionCount()
        assertEquals(
            "the Home CTA must have created exactly one new session",
            sessionCountBefore + 1, sessionCountWithJourney
        )

        // ---- From the DEEP screen to the language settings.
        openSettingsFromCurrentScreen()

        // ---- THE SWITCH: English → Arabic through the REAL picker (the
        // framework's own recreation follows — no caller-side recreate).
        pickLanguage("radio_language_arabic")

        // The framework recreates the activity and applies the per-app
        // locale: the restored Settings screen renders ARABIC.
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText(localeForcedLabel("ar")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEffectiveLanguage("ar")
        // The framework store is the write authority (33+).
        val stored = app().getSystemService(LocaleManager::class.java)?.applicationLocales
        assertTrue(
            "the framework per-app store must hold Arabic after the switch",
            stored != null && !stored.isEmpty && stored.get(0)?.language == "ar"
        )

        // ---- The preservation contracts.
        assertEquals(
            "the language switch must NOT create a new session",
            sessionCountWithJourney, durableSessionCount()
        )
        // Back from the restored settings returns to the SAME deep screen
        // (the studio with the session).
        androidx.test.espresso.Espresso.pressBack()
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("agent_studio_screen").fetchSemanticsNodes().isNotEmpty()
        }
        // The SAME conversation: the marker message EXACTLY ONCE.
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithText(marker).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(
            "the marker message must appear EXACTLY ONCE after the switch (no duplication/loss)",
            1, composeRule.onAllNodesWithText(marker).fetchSemanticsNodes().size
        )
        // And still exactly the journey's session set.
        assertEquals(
            "the post-switch navigation must NOT create a new session either",
            sessionCountWithJourney, durableSessionCount()
        )
    }

    // ------------------------------------------------------------------
    // TN-13 — the reverse leg (AR → EN) through the same live mechanism
    // ------------------------------------------------------------------

    @Test
    fun tn13_reverseLeg_arabicToEnglish_restoresEnglishLtrAndState() {
        awaitShellBoot()
        ensureEnglishBaseline()
        assertEffectiveLanguage("en")

        // Establish Arabic first through the REAL picker.
        openSettingsFromCurrentScreen()
        pickLanguage("radio_language_arabic")
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithText(localeForcedLabel("ar")).fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isNotEmpty()
        }
        assertEffectiveLanguage("ar")

        // The reverse leg: back to home, open a session, then switch EN.
        androidx.test.espresso.Espresso.pressBack()
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty()
        }
        val marker = "TN13 reverse marker 132"
        val sessionCountBefore = durableSessionCount()
        composeRule.onNodeWithTag("btn_home_new_session").performClick()
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("agent_studio_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("prompt_text_field").performTextInput(marker)
        composeRule.onNodeWithTag("execute_prompt_button").performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithText(marker).fetchSemanticsNodes().isNotEmpty()
        }
        val sessionCountWithJourney = durableSessionCount()
        assertEquals(sessionCountBefore + 1, sessionCountWithJourney)

        openSettingsFromCurrentScreen()
        pickLanguage("radio_language_english")
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText(localeForcedLabel("en")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEffectiveLanguage("en")

        // The preservation contracts (the same set).
        assertEquals(sessionCountWithJourney, durableSessionCount())
        androidx.test.espresso.Espresso.pressBack()
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("agent_studio_screen").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(
            1, composeRule.onAllNodesWithText(marker).fetchSemanticsNodes().size
        )
    }

    // ------------------------------------------------------------------
    // TN-13 — SYSTEM DEFAULT + the persisted choice across a reopen
    // ------------------------------------------------------------------

    @Test
    fun tn13_systemDefault_andReopenKeepsPersistedChoice() {
        awaitShellBoot()
        ensureEnglishBaseline()
        assertEffectiveLanguage("en")

        // (a) A manual Arabic override, then SYSTEM — the device locale
        // (en-US) must win again through the picker's system row.
        openSettingsFromCurrentScreen()
        pickLanguage("radio_language_arabic")
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithText(localeForcedLabel("ar")).fetchSemanticsNodes().isNotEmpty()
        }
        pickLanguage("radio_language_system")
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithText(localeForcedLabel("en")).fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isNotEmpty()
        }
        assertEffectiveLanguage("en")
        val stored = app().getSystemService(LocaleManager::class.java)?.applicationLocales
        assertTrue(
            "SYSTEM must EMPTY the framework per-app store",
            stored == null || stored.isEmpty
        )

        // (b) REOPEN AFTER THE SWITCH: switch to Arabic, finish the
        // activity, and relaunch a fresh one — the OS-persisted per-app
        // locale must drive the fresh launch (Arabic + RTL). NOTE: after
        // the finish there is NO composeRule interaction (the rule's
        // activity is destroyed — its semantics tree is gone); the reopen
        // is adjudicated purely through the relaunched scenario.
        pickLanguage("radio_language_arabic")
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithText(localeForcedLabel("ar")).fetchSemanticsNodes().isNotEmpty()
        }
        val scenario = composeRule.activityRule.scenario
        scenario.onActivity { it.finish() }
        // Relaunch the launcher activity (the same task).
        val intent = android.content.Intent(
            InstrumentationRegistry.getInstrumentation().targetContext,
            MainActivity::class.java
        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        val relaunched = androidx.test.core.app.ActivityScenario.launch<MainActivity>(intent)
        try {
            relaunched.onActivity { fresh ->
                assertEquals(
                    "a reopened activity must resolve the OS-persisted ARABIC per-app locale",
                    "ar",
                    fresh.resources.configuration.locales.get(0)?.language
                )
                assertEquals(
                    "the reopened activity must be RTL",
                    View.LAYOUT_DIRECTION_RTL,
                    fresh.resources.configuration.layoutDirection
                )
            }
        } finally {
            relaunched.close()
        }
    }
}
