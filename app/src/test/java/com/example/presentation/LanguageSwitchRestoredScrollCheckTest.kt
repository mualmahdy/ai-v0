package com.example.presentation

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.AiV0Application
import com.example.MainActivity
import com.example.R
import com.example.domain.core.ui.AppLanguagePreference
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * ============================================================================
 * LanguageSwitchRestoredScrollCheckTest — the restored-scroll half of the
 * e2e failure-diagnosis regression pins (TN-13, Phase 3 / D-16 / OD-05).
 * ============================================================================
 *
 * THE PROPERTY THIS PINS: after a language switch, the device suite
 * verifies the restored Settings screen by looking up the language
 * category's TITLE TEXT — but the restored list position can sit
 * ANYWHERE in the list (the LazyListState is saved and restored with the
 * screen), and the settings list only composes the viewport's items (the
 * repo's own SettingsCategoriesTest documents the tail categories being
 * out of the composed viewport). A text check against an arbitrary
 * restored scroll position is therefore fold-fragile — exactly the class
 * of fragility the picker-drive diagnosis measured.
 *
 * The fixed wait (LanguageSwitchDeviceTest.awaitRestoredSettingsIn)
 * scrolls the language category back into the composed region BEFORE
 * checking the title. THIS suite pins that mechanics on the compat path
 * (SDK 32 — the JVM channel whose recreation actually re-resolves the
 * Arabic resources), with the list pre-scrolled to the WORST case: the
 * bottom of the list, the language category fully out of the composed
 * region.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], qualifiers = "w411dp-h731dp")
class LanguageSwitchRestoredScrollCheckTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun app(): AiV0Application =
        ApplicationProvider.getApplicationContext<Context>() as AiV0Application

    private fun controller() = app().appLanguageController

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

    private fun labelFor(locale: Locale, resId: Int): String {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val config = Configuration()
        config.setLocale(locale)
        return appContext.createConfigurationContext(config).getString(resId)
    }

    @Test
    fun `the restored settings title check survives a list scrolled away from the language category`() {
        awaitShellBoot()

        // Switch to Arabic through the controller write + the caller-side
        // recreation (the compat path — the UI really renders Arabic).
        val mustRecreate = runBlocking { controller().applyPreference(AppLanguagePreference.ARABIC) }
        assertTrue("on the compat path the controller must demand the caller-side recreation", mustRecreate)
        composeRule.activityRule.scenario.recreate()
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty()
        }

        // Open Settings and pre-scroll the list to the BOTTOM category —
        // the restored-position worst case: the language category is
        // fully out of the composed region.
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("btn_open_settings").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("btn_open_settings").performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("settings_categories_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("settings_cat_about"))
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("settings_cat_about").fetchSemanticsNodes().isNotEmpty()
        }
        // The worst case is real: the language category is NOT composed.
        assertTrue(
            "the pre-condition must hold — the language category is out of the composed region",
            composeRule.onAllNodesWithTag("settings_cat_language").fetchSemanticsNodes().isEmpty()
        )

        // THE awaitRestoredSettingsIn MECHANICS (verbatim): wait for the
        // screen, scroll the language category back into the composed
        // region, THEN check the Arabic title.
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("settings_categories_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("settings_cat_language"))
        val arabicTitle = labelFor(Locale("ar"), R.string.settings_cat_language)
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithText(arabicTitle).fetchSemanticsNodes().isNotEmpty()
        }

        // And the title REALLY rendered — the Arabic face of the settings
        // category, not a stale English node.
        assertTrue(
            "the language category must be composed again after the scroll",
            composeRule.onAllNodesWithTag("settings_cat_language").fetchSemanticsNodes().isNotEmpty()
        )
    }
}
