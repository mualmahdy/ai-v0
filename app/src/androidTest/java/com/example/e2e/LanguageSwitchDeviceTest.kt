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

    /**
     * THE MARKER'S OCCURRENCES INSIDE THE CONVERSATION TIMELINE ONLY — the
     * message stream is where the no-duplication contract lives.
     *
     * A WHOLE-tree text count is NOT that contract: the first-turn titling
     * policy (ConversationSessionService.titleFromPrompt — "the default
     * title becomes the prompt") legitimately renders the SAME marker as
     * the active session's TITLE in the chat header, OUTSIDE the timeline.
     * That second semantics occurrence is honest production rendering (a
     * title, not a duplicated message), and it appears asynchronously once
     * the failed execution persists its turn — the timing that made the
     * old whole-tree `== 1` assertion flip to 2 mid-journey (run 309's
     * recorded EN→AR failure). The duplication CONTRACT is measured on
     * the timeline's own subtree, and the durable truth is asserted
     * directly from the database (durableTurnMarkerCount below) — STRONGER
     * than the old whole-tree count, not weaker.
     */
    private fun timelineMarkerCount(marker: String): Int =
        composeRule.onAllNodesWithText(marker).fetchSemanticsNodes().count { node ->
            generateSequence(node.parent) { it.parent }.any { ancestor ->
                ancestor.config.contains(
                    androidx.compose.ui.semantics.SemanticsProperties.TestTag
                ) && ancestor.config[
                    androidx.compose.ui.semantics.SemanticsProperties.TestTag
                ] == "conversation_timeline"
            }
        }

    /**
     * THE DURABLE TRUTH behind the display: the marker's turn rows across
     * the ACTIVE workspace/project's sessions. Exactly ONE row is the
     * contract (the switch must not duplicate OR lose the persisted turn);
     * two rows would be a REAL duplicated turn — the display-scoped count
     * alone could never prove this.
     */
    private fun durableTurnMarkerCount(marker: String): Int = runBlocking {
        kotlinx.coroutines.withTimeout(30_000) {
            val container = app().appContainer
            val wsId = container.workspaceRuntimeService.awaitActiveWorkspaceId(timeoutMs = 90_000)
                ?: error("workspace runtime never became active")
            val ws = container.workspaceRuntimeService.activeWorkspace.value
                ?: error("active workspace mirror missing")
            val sessions = container.database.conversationSessionDao()
                .forWorkspaceAndProjectOnce(wsId, ws.activeProjectId.takeIf { it > 0L })
            val turnDao = container.database.conversationTurnDao()
            sessions.sumOf { session ->
                turnDao.forSessionOnce(session.sessionId)
                    .count { it.prompt == marker }
            }
        }
    }

    private fun pickLanguage(radioTag: String) {
        // ----------------------------------------------------------------
        // THE MEASURED DEFECTS THIS DRIVE AVOIDS (the CI failures of runs
        // 301/302/303, reproduced and measured locally on the REAL screen
        // geometry — see LanguagePickerDriveMechanicsTest for the pins):
        //
        //  1. A CENTER click on the EXPANDED category card lands inside
        //     the picker content — ON A RADIO ROW (measured: the expanded
        //     card's center hits radio_language_system) — silently
        //     SELECTING a language instead of toggling the section.
        //  2. A CENTER click on the COLLAPSED card lands in the shell's
        //     error-snackbar band when the card sits at the viewport fold
        //     (measured: the execution-error snackbar occupies
        //     597-632dp while the card's center sits at 604dp) — the
        //     overlay consumes the click and the section NEVER opens.
        //  3. Waiting for a radio WITHOUT scrolling the list can never
        //     resolve when the radio rows are below the composed fold.
        //
        // The drive therefore reads the section state from the LIVE tree
        // (never assumes it), opens through the CATEGORY TITLE TEXT's own
        // node (the unmerged text composes inside the clickable header
        // row in BOTH states — clear of the bottom overlay band), and
        // brings the target radio into the composed region through the
        // LIST's own scroll-to-node.
        // ----------------------------------------------------------------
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

        // Read the ACTUAL open/closed state from the live semantics tree
        // — never assume it: the section survives the framework's
        // activity recreation EXPANDED (rememberSaveable), and a fresh
        // settings entry starts COLLAPSED. Clicking the card while it is
        // already open would toggle it closed (or select a radio — see
        // defect 1) and hide the very rows this drive must click.
        val categoryAlreadyOpen = LANGUAGE_RADIO_TAGS.any { tag ->
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
        if (!categoryAlreadyOpen) {
            // Open through the CATEGORY TITLE TEXT's own node — the
            // state-guarded, geometry-independent header click.
            //
            // THE MEASURED FACTS THIS MECHANISM IS BUILT ON (this fix's
            // diagnosis session, JVM-reproduced over the REAL screen
            // geometry in BOTH locales):
            //
            //  1. Compose's performClick is a REAL TOUCH dispatched at the
            //     TARGET NODE's CENTER — not a semantics action. A performClick
            //     on the CARD therefore clicks the card's CENTER, which — when
            //     the card sits at the viewport fold under the shell's
            //     error-snackbar band — lands INSIDE the band and is CONSUMED
            //     (measured: the band 597-632dp over the collapsed card
            //     557-651dp; a card-center click at y=604 did not toggle; the
            //     same click with the card mid-viewport did). This is the root
            //     cause of BOTH historical red cycles: the pre-a372d39 drive's
            //     blind card performClick (runs 301/302/303: ComposeTimeout at
            //     the radio wait — the section never opened), and — after the
            //     15%-strip mitigation — the AR→EN leg's strip point under the
            //     TALLER Arabic error snackbar (run 50293478523: the Arabic
            //     message's extra lines lift the band over the strip point —
            //     "radio_language_english" never found for the same reason).
            //  2. The UNMERGED title text node (the actual "Language &
            //     accessibility" / "اللغة وإمكانية الوصول" text — NOT the
            //     merged whole-row node) lives inside the clickable header
            //     row BY CONSTRUCTION, at the row's TOP text line (measured
            //     center ≈ the row's top +29.5dp in BOTH locales — 586.5dp
            //     where the English band starts at 597dp; the click is
            //     PROVEN to open the section under BOTH the English and the
            //     Arabic error snackbars). Its center is therefore a header
            //     click point that no realistic snackbar band (the bottom
            //     overlay) can consume, in either locale, at any text scale —
            //     with no hand-computed offsets.
            composeRule.onAllNodesWithText(
                currentLanguageCategoryLabel(),
                useUnmergedTree = true
            )[0].performClick()
        }

        // Bring the TARGET radio into the composed region through the
        // LIST's scroll-to-node (reaches rows beyond the fold), then
        // scroll one MORE settings category into view so the radio rows
        // clear the bottom overlay band as well (the fold-adjacent
        // strip is exactly where the snackbar sits — defect 3).
        composeRule.onNodeWithTag("settings_categories_list")
            .performScrollToNode(
                androidx.compose.ui.test.hasTestTag(radioTag)
            )
        composeRule.onNodeWithTag("settings_categories_list")
            .performScrollToNode(
                androidx.compose.ui.test.hasTestTag("settings_cat_chat_ai")
            )
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag(radioTag)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeRule.onNodeWithTag(radioTag)
            .performScrollTo()
            .performClick()
    }

    /** Waits for the restored Settings screen after a language switch:
     *  the destination restored (the framework's own recreation) AND the
     *  language-category title rendering the NEW language. The title
     *  check runs AFTER scrolling the category back into the composed
     *  region — the restored list position can sit anywhere in the list,
     *  and a text check against an arbitrary scroll position is exactly
     *  the fold-fragility the picker drive's measurement documented. */
    private fun awaitRestoredSettingsIn(languageTag: String) {
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("screen_settings")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("settings_categories_list")
            .performScrollToNode(
                androidx.compose.ui.test.hasTestTag("settings_cat_language")
            )
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithText(localeForcedLabel(languageTag))
                .fetchSemanticsNodes().isNotEmpty()
        }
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
        awaitRestoredSettingsIn("ar")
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
        // The SAME conversation: the marker message EXACTLY ONCE — measured
        // on the CONVERSATION TIMELINE's own subtree (the header's
        // first-turn-title echo is a legitimate title, not a duplicated
        // message — see timelineMarkerCount) AND proven on the durable
        // log itself (one turn row) — the whole-tree text count this test
        // previously asserted is not the duplication contract.
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithText(marker).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(
            "the marker message must appear EXACTLY ONCE in the conversation timeline " +
                "after the switch (no duplication/loss in the message stream)",
            1, timelineMarkerCount(marker)
        )
        assertEquals(
            "the durable conversation log must hold the marker turn EXACTLY ONCE " +
                "(the switch must neither duplicate nor lose the persisted turn)",
            1, durableTurnMarkerCount(marker)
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
        awaitRestoredSettingsIn("ar")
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
        awaitRestoredSettingsIn("en")
        assertEffectiveLanguage("en")

        // The SAME conversation preservation contracts (the reverse leg's
        // set): the timeline-scoped marker count + the durable turn row —
        // the same display/durable split as the forward leg.
        assertEquals(sessionCountWithJourney, durableSessionCount())
        androidx.test.espresso.Espresso.pressBack()
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("agent_studio_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithText(marker).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(
            "the reverse leg's marker must appear EXACTLY ONCE in the conversation timeline",
            1, timelineMarkerCount(marker)
        )
        assertEquals(
            "the reverse leg's durable log must hold the marker turn EXACTLY ONCE",
            1, durableTurnMarkerCount(marker)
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
        awaitRestoredSettingsIn("ar")
        pickLanguage("radio_language_system")
        awaitRestoredSettingsIn("en")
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
        awaitRestoredSettingsIn("ar")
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

    private companion object {
        /** The language picker's three option rows — ANY of them composed
         *  proves the language section is open (the section's content is
         *  either fully composed through the AnimatedVisibility or not
         *  composed at all). */
        val LANGUAGE_RADIO_TAGS = listOf(
            "radio_language_system",
            "radio_language_arabic",
            "radio_language_english"
        )
    }
}
