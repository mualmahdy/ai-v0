package com.example.presentation

import android.content.Context
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.AiV0Application
import com.example.MainActivity
import com.example.domain.core.ui.AppLanguagePreference
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * ============================================================================
 * LanguagePickerDriveMechanicsTest — the PERMANENT regression pins for the
 * language picker's test-drive mechanics (TN-13, Phase 3 / D-16 / OD-05).
 * ============================================================================
 *
 * THE INCIDENT THESE PINS CLOSE (the e2e red cycle 301/302/303 — the two
 * failing LanguageSwitchDeviceTest tests, both ComposeTimeoutException):
 * the device suite's picker drive clicked the language category CARD at
 * its CENTER and waited for the radio rows. Three measured properties of
 * the REAL settings list made that blind drive non-functional on the CI
 * emulator's screen shape (all three measured on the REAL MainActivity
 * over the REAL production wiring — the diagnosis session's evidence):
 *
 *  1. THE EXPANDED CARD'S CENTER IS INSIDE A RADIO ROW — a center click
 *     on an open section silently SELECTS a language (measured: the
 *     center lands on radio_language_system) instead of toggling.
 *  2. THE COLLAPSED CARD SITS IN THE SHELL'S ERROR-SNACKBAR BAND when the
 *     section is low in the viewport: the execution-error snackbar (no LLM
 *     provider on the CI emulator) occupies the bottom band and CONSUMES
 *     the center click — the section never opens (measured: the snackbar
 *     at 597-632dp over the card center at 604dp).
 *  3. THE RADIO ROWS SIT BELOW THE COMPOSED FOLD when the section opens
 *     at the bottom of the viewport — a passive wait without a LIST
 *     scroll can never compose them.
 *
 * The fixed drive (the one LanguageSwitchDeviceTest now uses) reads the
 * section state from the LIVE tree, opens through the CATEGORY TITLE
 * TEXT's own node (the unmerged text composes inside the clickable
 * header row in both states — clear of the bottom overlay band) and
 * brings the target radio into the composed region through the LIST's
 * own scroll-to-node. THIS suite pins each property the fix relies on,
 * over the same real journey that failed on CI.
 *
 * SDK 36 (the LanguageSwitchFrameworkPathTest precedent): the picker's
 * write lands in the framework's per-app store with NO caller-side
 * recreation — the drive mechanics (the clicks, the state reads, the
 * scrolls, the overlay) are exercised exactly, without the compat path's
 * inline-recreate idle-storm (the documented Robolectric limitation that
 * forced the JVM/device split in the first place). The compat-path
 * flip + the restored-scroll title check live in
 * LanguageSwitchRestoredScrollCheckTest (SDK 32).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h731dp")
class LanguagePickerDriveMechanicsTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun app(): AiV0Application =
        ApplicationProvider.getApplicationContext<Context>() as AiV0Application

    private fun controller() = app().appLanguageController

    private val languageRadioTags = listOf(
        "radio_language_system", "radio_language_arabic", "radio_language_english"
    )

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

    private fun openSettingsFromCurrentScreen() {
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("btn_open_settings").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("btn_open_settings").performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isNotEmpty()
        }
    }

    /**
     * THE FIXED PICKER DRIVE — the exact mechanics
     * LanguageSwitchDeviceTest.pickLanguage now uses (the state read, the
     * unmerged-title open click, the list scrolls). Any change here must be
     * mirrored there (and vice versa) — this suite is the JVM pin of the
     * device suite's own harness mechanics.
     */
    private fun pickLanguage(radioTag: String) {
        composeRule.onNodeWithTag("settings_categories_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("settings_cat_language"))
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("settings_cat_language")
                .fetchSemanticsNodes().size == 1
        }
        val categoryAlreadyOpen = languageRadioTags.any { tag ->
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
        if (!categoryAlreadyOpen) {
            // THE FIXED DRIVE'S OPEN MECHANISM (mirrored in
            // LanguageSwitchDeviceTest.pickLanguage): a performClick on the
            // UNMERGED category TITLE text node. MEASURED FACTS (this fix's
            // diagnosis session, over the real screen geometry in both
            // locales): (1) Compose's performClick is a REAL TOUCH at the
            // target node's center — on the CARD it lands at the card's
            // center, which the shell's error-snackbar band CONSUMES when
            // the card sits at the viewport fold (the band 597-632dp over
            // the collapsed card 557-651dp; a card-center click did not
            // toggle — the pre-a372d39 drive's 301/302/303 timeouts, and
            // the strip point falls to the TALLER Arabic band — the
            // recorded AR→EN device failure); (2) the UNMERGED title text
            // node sits inside the clickable header row BY CONSTRUCTION at
            // the row's top text line (center ≈ top+29.5dp in BOTH locales
            // — clear of the band) — PROVEN to open the section under both
            // the English and the Arabic error snackbars.
            composeRule.onAllNodesWithText(
                "Language & accessibility",
                useUnmergedTree = true
            )[0].performClick()
        }
        composeRule.onNodeWithTag("settings_categories_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag(radioTag))
        composeRule.onNodeWithTag("settings_categories_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("settings_cat_chat_ai"))
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag(radioTag).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(radioTag).performScrollTo().performClick()
    }

    private fun anyRadioComposed(): Boolean =
        languageRadioTags.any { tag ->
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }

    /**
     * THE DETERMINISM FAMILY (the LanguageSwitchFrameworkPathTest precedent,
     * its own documented comment: "the write hops through the controller's
     * Default dispatcher — await it (the full-suite load makes the immediate
     * read racy)"). The radio's onClick hands the write to
     * lifecycleScope.launch { applyPreference(...) } — applyPreference hops
     * to Dispatchers.Default BEFORE the framework store write lands, so an
     * IMMEDIATE read races it: under the CI full-suite load (run 50293478532
     * — 1,948 tests) the read won exactly once and reported SYSTEM where
     * ARABIC had been picked (the recorded unit failure this suite closes).
     * Settle through the store itself, BOUNDED: a radio click that never
     * lands its write FAILS here — this is the assertion's own determinism
     * repair, not a weakened wait (the exact-value assert still follows).
     */
    private fun awaitPreferenceHolds(preference: AppLanguagePreference) {
        composeRule.waitUntil(timeoutMillis = 30_000) {
            runBlocking { controller().currentPreference() } == preference
        }
    }

    // ------------------------------------------------------------------
    // PIN 1 — THE INCIDENT ITSELF: the deep visit (a real session + a
    // failed execution's error snackbar over the settings list) must not
    // break the picker drive. This is the exact state in which the CI
    // device runs timed out at the radio wait (:182) and at the
    // post-switch wait (:272) — the old center clicks were consumed by
    // the overlay band.
    // ------------------------------------------------------------------

    @Test
    fun `the picker drive works through the error-snackbar overlay on the deep visit`() {
        awaitShellBoot()

        // The deep journey: a real session through the Home CTA + a marker
        // execution that FAILS (no LLM provider) — the shell shows the
        // execution-error snackbar, the exact overlay band that consumed
        // the old center clicks on CI.
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("btn_home_new_session").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("btn_home_new_session").performClick()
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("agent_studio_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("prompt_text_field").performTextInput("DRIVE mechanics marker 132")
        composeRule.onNodeWithTag("execute_prompt_button").performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithText("DRIVE mechanics marker 132").fetchSemanticsNodes().isNotEmpty()
        }

        openSettingsFromCurrentScreen()

        // The section is CLOSED here (a fresh settings entry) — the drive
        // must open it through the overlay and reach the radio rows.
        assertFalse("a fresh settings entry must start with the section closed", anyRadioComposed())

        pickLanguage("radio_language_arabic")

        // The drive reached and clicked the REAL radio: the production
        // write landed in the framework per-app store (the read authority
        // on 33+ — the exact lambda the radio's onClick invokes). The
        // settle (see awaitPreferenceHolds) removes the full-suite-load
        // race the CI failure recorded; the exact-value assert follows.
        awaitPreferenceHolds(AppLanguagePreference.ARABIC)
        assertEquals(
            "the picker drive must land the ARABIC write through the real radio",
            AppLanguagePreference.ARABIC,
            runBlocking { controller().currentPreference() }
        )
        // And the section is open with the radios composed.
        assertTrue("the section must be open after the drive", anyRadioComposed())
    }

    // ------------------------------------------------------------------
    // PIN 2 — THE ALREADY-OPEN SECTION: after an activity recreation the
    // section survives EXPANDED (rememberSaveable) — the drive must NOT
    // click the card at all in that state (the old center click selected
    // a radio — defect 1) and must still reach the target radio.
    // ------------------------------------------------------------------

    @Test
    fun `the picker drive skips the category click when the section is already open`() {
        awaitShellBoot()
        openSettingsFromCurrentScreen()

        // Open the section and pick Arabic through the fixed drive.
        pickLanguage("radio_language_arabic")
        awaitPreferenceHolds(AppLanguagePreference.ARABIC)
        assertEquals(
            AppLanguagePreference.ARABIC,
            runBlocking { controller().currentPreference() }
        )

        // Recreate the activity — the restored settings screen keeps the
        // section EXPANDED (rememberSaveable), the exact post-switch state
        // the device suite drives through after every live recreation.
        composeRule.activityRule.scenario.recreate()
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            "the restored settings screen must keep the section open (rememberSaveable)",
            anyRadioComposed()
        )

        // The drive on the ALREADY-OPEN section: no category click, the
        // target radio clicked directly. The old center-click behavior
        // would have selected radio_language_SYSTEM here (the measured
        // defect) — pin that the preference after the drive is exactly the
        // TARGET (English), never an intermediate silent write.
        pickLanguage("radio_language_english")
        awaitPreferenceHolds(AppLanguagePreference.ENGLISH)
        assertEquals(
            "the drive on an open section must pick the TARGET radio (and must not toggle " +
                "the section or silently select a neighboring radio)",
            AppLanguagePreference.ENGLISH,
            runBlocking { controller().currentPreference() }
        )
        assertTrue("the section must still be open after the drive", anyRadioComposed())
    }

    // ------------------------------------------------------------------
    // PIN 3 — THE STRUCTURAL + GEOMETRY DOCUMENTATION: (a) the collapsed
    // card's semantics subtree carries exactly ONE OnClick (the header
    // toggle) — the structural precondition of the drive's unmerged-title
    // open-click; (b) the expanded section card's CENTER lands inside a
    // radio row on the real screen shape — the measured reason the drive
    // NEVER clicks the card's center. If either property ever flips,
    // this pin flags the drive's mechanism for re-review.
    // ------------------------------------------------------------------

    @Test
    fun `structural and geometry pins - one open click when collapsed, center lands in a radio row when expanded`() {
        awaitShellBoot()
        openSettingsFromCurrentScreen()

        // Bring the (collapsed) language category into view through the
        // LIST's scroll-to-node — the fixed drive's own first step.
        composeRule.onNodeWithTag("settings_categories_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("settings_cat_language"))
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("settings_cat_language")
                .fetchSemanticsNodes().size == 1
        }

        // (a) THE OPEN MECHANISM'S STRUCTURAL PRECONDITION: with the section
        // CLOSED, the card's semantics subtree carries exactly ONE OnClick —
        // the header row's toggle. That row is what the drive's
        // unmerged-title performClick targets (the title text composes
        // inside it, so the click's real touch lands on the row and toggles
        // the section). If the settings layout ever composes additional
        // clickables inside the collapsed card, this pin flags the drive's
        // open mechanism for re-review.
        fun countOnClicks(node: androidx.compose.ui.semantics.SemanticsNode): Int {
            val own = if (node.config.contains(
                    androidx.compose.ui.semantics.SemanticsActions.OnClick
                )
            ) 1 else 0
            return own + node.children.sumOf { countOnClicks(it) }
        }
        val collapsedCardNode = composeRule.onAllNodesWithTag("settings_cat_language")
            .fetchSemanticsNodes().first()
        val collapsedOnClickCount = countOnClicks(collapsedCardNode)
        assertTrue(
            "the collapsed card must carry exactly ONE OnClick (the header toggle) — " +
                "the unmerged-title open-click's structural precondition (found $collapsedOnClickCount)",
            collapsedOnClickCount == 1
        )

        // Open the section through the drive's own mechanism (the
        // unmerged-title performClick — no geometric strip anywhere).
        composeRule.onAllNodesWithText(
            "Language & accessibility",
            useUnmergedTree = true
        )[0].performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) { anyRadioComposed() }

        // Scroll the section toward the middle of the list so the
        // expanded card is composed, then measure the CENTER.
        composeRule.onNodeWithTag("settings_categories_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("settings_cat_chat_ai"))
        composeRule.waitUntil(timeoutMillis = 30_000) { anyRadioComposed() }

        val card = composeRule.onAllNodesWithTag("settings_cat_language")
            .fetchSemanticsNodes().first()
        val cb = card.boundsInRoot
        val center = androidx.compose.ui.geometry.Offset(
            (cb.left + cb.right) / 2f,
            (cb.top + cb.bottom) / 2f
        )
        val hitRadio = languageRadioTags.firstOrNull { tag ->
            val nodes = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes()
            nodes.isNotEmpty() && run {
                val rb = nodes[0].boundsInRoot
                center.x >= rb.left && center.x <= rb.right &&
                    center.y >= rb.top && center.y <= rb.bottom
            }
        }
        assertTrue(
            "the expanded card's center must land INSIDE a radio row (the measured defect that " +
                "forbids center clicks on the section card — WHICH radio varies with the scroll " +
                "position: system in one measured position, english in another — that " +
                "position-dependence is exactly why the blind center click silently selects a " +
                "language; re-review the drive's geometry if the settings layout ever changes " +
                "so the center lands on the header again)",
            hitRadio != null
        )
    }
}
