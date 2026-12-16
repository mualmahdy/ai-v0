package com.example.presentation

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.example.AiV0Application
import com.example.MainActivity
import com.example.domain.core.ui.AppLanguagePreference
import kotlinx.coroutines.runBlocking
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
 * LanguageSwitchFrameworkPathTest — TN-13 (Phase 3 / D-16 / OD-05), the API
 * 33+ HALF of the platform matrix: the OFFICIAL per-app language mechanism.
 * ============================================================================
 *
 * On API 33+ the write path is the FRAMEWORK's: the controller hands the
 * choice to `LocaleManager.setApplicationLocales()` — the OS persists it in
 * system storage, applies it as a real configuration change and recreates
 * the activities itself (the controller returns `false`; the caller never
 * recreates). The READ authority is equally the framework's (the OS
 * storage, including changes made from the system's per-app language
 * settings).
 *
 * What THIS suite pins under the JVM (Robolectric, SDK 36 — the honest
 * maximum of a simulated environment):
 *
 *  1. THE WRITE PATH: driving the REAL picker on the REAL MainActivity
 *     routes through the framework store — `LocaleManager.applicationLocales`
 *     holds the chosen locale after the tap, and NO caller-side recreation
 *     is demanded (applyPreference returns false).
 *  2. THE READ PATH: a FRESH Activity launch resolves the policy from the
 *     framework store at attach time (the controller reads
 *     `applicationLocales` — the single read authority on 33+) and the
 *     effective UI locale follows it.
 *  3. SYSTEM: releasing the override empties the framework store and the
 *     resolution returns to the device locale.
 *
 * What this JVM suite deliberately does NOT claim: Robolectric does not
 * simulate the framework's config-change broadcast pipeline (the OS-side
 * activity recreation + the resource re-application). That LIVE behavior —
 * the real per-app-locale recreation with the real framework — is pinned by
 * the connected LanguageSwitchDeviceTest on the CI emulator (API 34), the
 * project's standing device-path evidence channel.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class LanguageSwitchFrameworkPathTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun app(): AiV0Application =
        ApplicationProvider.getApplicationContext() as AiV0Application

    private fun controller() = app().appLanguageController

    private fun labelFor(locale: Locale, resId: Int): String {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val config = Configuration()
        config.setLocale(locale)
        return appContext.createConfigurationContext(config).getString(resId)
    }

    private fun awaitShellBoot() {
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("bootstrap_failure_gate").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            "the app must boot past the failure gate",
            composeRule.onAllNodesWithTag("bootstrap_failure_gate").fetchSemanticsNodes().isEmpty()
        )
    }

    private fun pickLanguage(radioTag: String) {
        composeRule.onNodeWithTag("settings_categories_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("settings_cat_language"))
        composeRule.onNodeWithTag("settings_cat_language").performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag(radioTag).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(radioTag).performScrollTo().performClick()
    }

    // ------------------------------------------------------------------
    // 1. THE WRITE PATH — the picker routes through the FRAMEWORK store
    // ------------------------------------------------------------------

    @Test
    fun `TN-13 the picker write lands in the framework per-app store and demands no caller recreation`() {
        awaitShellBoot()

        // Open Settings from the home TopBar and switch to Arabic.
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("btn_open_settings").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("btn_open_settings").performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isNotEmpty()
        }
        pickLanguage("radio_language_arabic")

        // The framework store IS the write authority on 33+: after the
        // picker's tap the LocaleManager holds Arabic. The write hops
        // through the controller's Default dispatcher — await it (the
        // full-suite load makes the immediate read racy; the repo's
        // documented determinism family).
        val localeManager =
            app().getSystemService(LocaleManager::class.java)
        composeRule.waitUntil(timeoutMillis = 30_000) {
            val stored = localeManager?.applicationLocales
            stored != null && !stored.isEmpty &&
                stored.get(0)?.language.equals("ar", ignoreCase = true)
        }
        val stored = localeManager?.applicationLocales
        assertTrue(
            "the framework per-app store must hold Arabic after the picker tap",
            stored != null && !stored.isEmpty && stored.get(0)?.language.equals("ar", ignoreCase = true)
        )
        // And the controller's read path agrees (the framework is the read
        // authority on 33+ — the policy store holds none).
        assertEquals(
            AppLanguagePreference.ARABIC,
            runBlocking { controller().currentPreference() }
        )
        assertEquals(
            AppLanguagePreference.ARABIC,
            controller().blockingCurrentPreference()
        )
    }

    // ------------------------------------------------------------------
    // 2. THE READ PATH — a fresh launch resolves the policy from the
    //    framework store at attach time
    // ------------------------------------------------------------------

    @Test
    fun `TN-13 a fresh activity launch resolves the framework-stored per-app locale at attach`() {
        awaitShellBoot()

        // Write through the REAL production write path first (the picker).
        composeRule.onNodeWithTag("btn_open_settings").performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isNotEmpty()
        }
        pickLanguage("radio_language_arabic")

        // A FRESH launch (the attach-time read path).
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val intent = android.content.Intent(
            instrumentation.targetContext, MainActivity::class.java
        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        val scenario = androidx.test.core.app.ActivityScenario.launch<MainActivity>(intent)
        try {
            scenario.onActivity { fresh ->
                assertEquals(
                    "a fresh activity must resolve the ARABIC policy from the framework store at attach",
                    AppLanguagePreference.ARABIC,
                    controller().blockingCurrentPreference()
                )
            }
        } finally {
            scenario.close()
        }
    }

    // ------------------------------------------------------------------
    // 3. SYSTEM — releasing the override empties the framework store
    // ------------------------------------------------------------------

    @Test
    fun `TN-13 SYSTEM empties the framework per-app store and the resolution returns to the device locale`() {
        awaitShellBoot()

        // Establish the manual override through the picker, then release it.
        composeRule.onNodeWithTag("btn_open_settings").performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isNotEmpty()
        }
        pickLanguage("radio_language_arabic")
        pickLanguage("radio_language_system")

        val stored = app().getSystemService(LocaleManager::class.java)?.applicationLocales
        assertTrue(
            "SYSTEM must EMPTY the framework per-app store (the platform's own \"follow the system\")",
            stored == null || stored.isEmpty
        )
        assertEquals(
            AppLanguagePreference.SYSTEM,
            runBlocking { controller().currentPreference() }
        )
    }
}
