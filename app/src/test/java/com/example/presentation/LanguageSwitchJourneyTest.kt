package com.example.presentation

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.example.AiV0Application
import com.example.MainActivity
import com.example.R
import com.example.application.language.AppLanguageController
import com.example.domain.core.ui.AppLanguagePreference
import com.example.domain.core.ui.AppLocaleResolver
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * ============================================================================
 * LanguageSwitchJourneyTest — TN-13 (Phase 3 / D-16 / OD-05): switching the
 * language while standing in a DEEP screen must flip the texts and the
 * direction WITHOUT losing the destination, the session, the project, the
 * workspace, or the messages — and must not create a new session.
 * ============================================================================
 *
 * THE COMPAT PATH (API 24–32), the honest JVM maximum: the REAL MainActivity
 * over the REAL production wiring — the Application-owned AppContainer +
 * AppLanguageController, MainActivity's own attachBaseContext configuration
 * wrapping, and the controller's DataStore persistence. The switch itself is
 * driven through the controller's `applyPreference(...)` — the EXACT function
 * the picker's policy lambda calls — and the caller-side recreation the
 * returned flag demands is driven through `scenario.recreate()` (the
 * documented caller role; the LIVE picker-tap → production-inline-recreate
 * journey is the connected LanguageSwitchDeviceTest's subject on the CI
 * emulator, where the real framework performs the recreation — the JVM's
 * simulated paused looper cannot host the inline recreation without an
 * idle-storm, the documented Robolectric limitation this split records).
 *
 * The journey (the test-plan's TN-13 steps, per test below):
 *
 *  - the AR → EN leg: boot (SYSTEM + en-US device → the honest English
 *    face) → establish Arabic (the controller write + recreation → Arabic
 *    texts + RTL) → a REAL session through the Home CTA with a marker
 *    message → Settings from the DEEP screen → switch to English → verify
 *    EVERY preservation contract: the restored destination, the session
 *    registry (no new row), the workspace id, the marker message EXACTLY
 *    ONCE, the English texts, the LTR direction;
 *  - the EN → AR leg: the same journey from the natural English boot;
 *  - SYSTEM: release the override → the device locale (en-US) wins;
 *  - REOPEN: a FRESH activity launch reads the persisted choice at attach.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], qualifiers = "w411dp-h891dp")
class LanguageSwitchJourneyTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    // ------------------------------------------------------------------
    // Honest locale-forced string reads — the assertion text is INDEPENDENT
    // of the test process's own locale (a configuration context forced to
    // the target locale resolves the same resource table the UI renders).
    // ------------------------------------------------------------------

    private fun labelFor(locale: Locale, resId: Int): String {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val config = Configuration()
        config.setLocale(locale)
        return appContext.createConfigurationContext(config).getString(resId)
    }

    private fun languageCategoryLabel(locale: Locale): String =
        labelFor(locale, R.string.settings_cat_language)

    // ------------------------------------------------------------------
    // Production wiring accessors (the REAL controller + runtime).
    // ------------------------------------------------------------------

    private fun app(): AiV0Application =
        ApplicationProvider.getApplicationContext() as AiV0Application

    private fun controller(): AppLanguageController = app().appLanguageController

    /** The durable session count for the ACTIVE workspace (the registry the
     *  studio persists through — a new session would add a row here). */
    private fun durableSessionCount(): Int = runBlocking {
        withTimeout(30_000) {
            val container = app().appContainer
            val wsId = container.workspaceRuntimeService.awaitActiveWorkspaceId(timeoutMs = 90_000)
                ?: error("workspace runtime never became active")
            val ws = container.workspaceRuntimeService.activeWorkspace.value
                ?: error("active workspace mirror missing")
            container.database.conversationSessionDao()
                .forWorkspaceAndProjectOnce(wsId, ws.activeProjectId.takeIf { it > 0L })
                .size
        }
    }

    private fun activeWorkspaceId(): String = runBlocking {
        withTimeout(30_000) {
            app().appContainer.workspaceRuntimeService.awaitActiveWorkspaceId(timeoutMs = 90_000)
                ?: error("workspace runtime never became active")
        }
    }

    /**
     * THE SWITCH (the compat path's exact production steps, driven from the
     * test): the controller write the picker's lambda performs (persist to
     * the app-owned policy store), followed by the caller-side recreation
     * the returned flag demands (the documented 24–32 mechanism).
     */
    private fun switchLanguage(preference: AppLanguagePreference) {
        val callerMustRecreate = runBlocking { controller().applyPreference(preference) }
        assertTrue(
            "on the compat path the controller must demand the CALLER-side recreation",
            callerMustRecreate
        )
        assertEquals(preference, runBlocking { controller().currentPreference() })
        composeRule.activityRule.scenario.recreate()
    }

    // ------------------------------------------------------------------
    // Shared journey helpers (the production UI's own affordances).
    // ------------------------------------------------------------------

    /** Drives the shell's REAL back path (the host activity's dispatcher). */
    private fun pressSystemBack() {
        composeRule.runOnIdle {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
    }

    /** Waits for the REAL app shell (AppLock init + bootstrap). */
    private fun awaitShellBoot() {
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("bootstrap_failure_gate").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            "the app must boot past the failure gate (TN-13 premise)",
            composeRule.onAllNodesWithTag("bootstrap_failure_gate").fetchSemanticsNodes().isEmpty()
        )
        // The AppLock gate composes content only after its async init; the
        // home screen tag appearing already proves UNLOCKED + initialized.
    }

    /** The deep journey: a real session through the Home CTA + the marker
     *  message (a durable turn with ASCII content — renders verbatim in
     *  both locales, the honest mixed-content state). */
    private fun openSessionWithMarkerMessage(marker: String) {
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("btn_home_new_session").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("btn_home_new_session").performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("agent_studio_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("prompt_text_field").performTextInput(marker)
        composeRule.onNodeWithTag("execute_prompt_button").performClick()
        // The atomic send: the USER message lands immediately (P0-B/P0-C).
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithText(marker).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** From the deep screen to the Settings screen (the TopBar path). */
    private fun openSettingsFromCurrentScreen() {
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("btn_open_settings").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("btn_open_settings").performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun assertEffectiveLanguage(language: String) {
        val activity = composeRule.activity
        assertEquals(
            "the activity's effective locale must be $language after the switch",
            language,
            activity.resources.configuration.locales.get(0)?.language
        )
        val expectedRtl = AppLocaleResolver.isRtl(Locale(language))
        assertEquals(
            "the layout direction must follow the effective locale",
            if (expectedRtl) android.view.View.LAYOUT_DIRECTION_RTL else android.view.View.LAYOUT_DIRECTION_LTR,
            activity.resources.configuration.layoutDirection
        )
        // And the CURRENT activity resolves the $language resource face.
        assertEquals(
            "the activity's own string resolution must render the $language face",
            languageCategoryLabel(Locale(language)),
            activity.getString(R.string.settings_cat_language)
        )
    }

    // ------------------------------------------------------------------
    // TN-13 — the AR → EN deep-screen journey (the compat path, API 24–32)
    // ------------------------------------------------------------------

    @Test
    fun `TN-13 AR to EN deep screen switch flips texts and direction and preserves the destination session workspace and messages`() {
        awaitShellBoot()
        assertEffectiveLanguage("en")

        // ---- Establish the Arabic starting state (the "open the app in
        // Arabic" premise): the controller write + the caller recreation.
        switchLanguage(AppLanguagePreference.ARABIC)
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty()
        }
        assertEffectiveLanguage("ar")

        // ---- The real working context inside the Arabic app -------------
        val marker = "TN13 marker 132"
        val sessionCountBefore = durableSessionCount()
        val workspaceIdBefore = activeWorkspaceId()
        assertTrue("the journey must start from a real session registry", sessionCountBefore >= 0)

        openSessionWithMarkerMessage(marker)
        // One session was created BY THE USER ACTION (the CTA) — record the
        // registry state the switch itself must not change.
        val sessionCountWithJourney = durableSessionCount()
        // The marker's on-screen occurrences (the user bubble + the live
        // execution's prompt echo — the honest production rendering).
        val markerCountBeforeSwitch = composeRule.onAllNodesWithText(marker)
            .fetchSemanticsNodes().size
        assertEquals(
            "the Home CTA must have created exactly one new session",
            sessionCountBefore + 1, sessionCountWithJourney
        )

        // ---- From the DEEP screen to the language settings --------------
        openSettingsFromCurrentScreen()

        // ---- THE SWITCH: Arabic → English over the compat path -----------
        switchLanguage(AppLanguagePreference.ENGLISH)

        // The recreation settles back on the SAME destination (the nav
        // back stack restores) with the ENGLISH texts rendered.
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isNotEmpty()
        }
        assertEffectiveLanguage("en")

        // ---- Preservation contracts --------------------------------------
        // (a) NO new session row: the switch must not create one.
        assertEquals(
            "the language switch must NOT create a new session",
            sessionCountWithJourney, durableSessionCount()
        )
        // (b) The workspace is the SAME runtime workspace.
        assertEquals(
            "the language switch must NOT lose or replace the workspace",
            workspaceIdBefore, activeWorkspaceId()
        )
        // (c) The destination is preserved: back from the restored settings
        // returns to the SAME deep screen (the studio with the session).
        pressSystemBack()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("agent_studio_screen").fetchSemanticsNodes().isNotEmpty()
        }
        // (d) The SAME conversation: the marker message is still there,
        // EXACTLY as many times as before the switch (no loss, no
        // duplication — the user bubble + the live-execution prompt echo).
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithText(marker).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(
            "the marker occurrences must be IDENTICAL after the switch (no duplication/loss)",
            markerCountBeforeSwitch, composeRule.onAllNodesWithText(marker).fetchSemanticsNodes().size
        )
        // (e) And the session registry is still exactly the journey's set.
        assertEquals(
            "the post-switch navigation must NOT create a new session either",
            sessionCountWithJourney, durableSessionCount()
        )
    }

    // ------------------------------------------------------------------
    // TN-13 — the reverse leg (EN → AR), from the natural English boot
    // ------------------------------------------------------------------

    @Test
    fun `TN-13 EN to AR deep screen switch flips to Arabic RTL and preserves the journey state`() {
        awaitShellBoot()
        assertEffectiveLanguage("en")

        val marker = "TN13 reverse 132"
        val sessionCountBefore = durableSessionCount()
        val workspaceIdBefore = activeWorkspaceId()

        // The deep journey in English: session + message + Settings.
        openSessionWithMarkerMessage(marker)
        val sessionCountWithJourney = durableSessionCount()
        assertEquals(sessionCountBefore + 1, sessionCountWithJourney)
        val markerCountBeforeSwitch = composeRule.onAllNodesWithText(marker)
            .fetchSemanticsNodes().size
        openSettingsFromCurrentScreen()

        // THE SWITCH: English → Arabic (the compat path).
        switchLanguage(AppLanguagePreference.ARABIC)

        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isNotEmpty()
        }
        assertEffectiveLanguage("ar")

        // The preservation contracts (the same set as the forward leg).
        assertEquals(sessionCountWithJourney, durableSessionCount())
        assertEquals(workspaceIdBefore, activeWorkspaceId())
        pressSystemBack()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("agent_studio_screen").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(
            markerCountBeforeSwitch, composeRule.onAllNodesWithText(marker).fetchSemanticsNodes().size
        )
    }

    // ------------------------------------------------------------------
    // TN-13 — SYSTEM DEFAULT: the release follows the device locale
    // ------------------------------------------------------------------

    @Test
    fun `TN-13 SYSTEM default resolves the device locale and keeps the manual-override path clear`() {
        awaitShellBoot()
        assertEffectiveLanguage("en")

        // Establish a manual override first (Arabic) — then release it to
        // SYSTEM and verify the device locale (en-US) wins again.
        switchLanguage(AppLanguagePreference.ARABIC)
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty()
        }
        assertEffectiveLanguage("ar")
        assertEquals(AppLanguagePreference.ARABIC, runBlocking { controller().currentPreference() })

        // Back to SYSTEM: the en-US device locale resolves English.
        switchLanguage(AppLanguagePreference.SYSTEM)
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty()
        }
        assertEffectiveLanguage("en")
        assertEquals(
            "the compat-path policy store must read SYSTEM after the release",
            AppLanguagePreference.SYSTEM,
            runBlocking { controller().currentPreference() }
        )
    }

    // ------------------------------------------------------------------
    // TN-13 — REOPEN AFTER THE SWITCH (the attach-time read on a fresh
    // launch — the persisted choice must drive a cold Activity)
    // ------------------------------------------------------------------

    @Test
    fun `TN-13 reopening a fresh activity after the switch keeps the persisted language`() {
        awaitShellBoot()

        // Switch to Arabic through the REAL controller write path first.
        val callerMustRecreate = runBlocking { controller().applyPreference(AppLanguagePreference.ARABIC) }
        assertTrue(callerMustRecreate)
        assertEquals(AppLanguagePreference.ARABIC, runBlocking { controller().currentPreference() })

        // A FRESH launch (a new Activity instance reading the policy at
        // attach time — the same path a cold app start takes on 24–32).
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val intent = Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val scenario = androidx.test.core.app.ActivityScenario.launch<MainActivity>(intent)
        try {
            scenario.onActivity { fresh ->
                assertEquals(
                    "a fresh activity must read the ARABIC preference at attach (the persisted choice)",
                    AppLanguagePreference.ARABIC,
                    controller().blockingCurrentPreference()
                )
                assertEquals(
                    "the fresh activity's effective locale must be Arabic (attachBaseContext wrapping)",
                    "ar",
                    fresh.resources.configuration.locales.get(0)?.language
                )
                assertEquals(
                    "the fresh activity must resolve the ARABIC resources",
                    languageCategoryLabel(Locale("ar")),
                    fresh.getString(R.string.settings_cat_language)
                )
                assertEquals(
                    "the fresh activity must be RTL",
                    android.view.View.LAYOUT_DIRECTION_RTL,
                    fresh.resources.configuration.layoutDirection
                )
            }
        } finally {
            scenario.close()
        }
    }
}
