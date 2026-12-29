package com.example.e2e

import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.example.MainActivity
import java.io.FileInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * ============================================================================
 * StudioKeyboardImeE2ETest — PHASE 6 (§8 / §12.4): the REAL soft-IME
 * behavior matrix on a device, the P6-3 gate evidence.
 * ============================================================================
 *
 * The window is deliberately `adjustNothing` (the engineered, documented
 * state — see AndroidManifest's IME comment; a no-op on API 35+, it removes
 * the window-resize contributor on API 24–34) and the COMPOSER owns the
 * single imePadding of the studio. This suite proves, on the emulator:
 *
 *  1. SOFT IME: with the CI emulator's hardware keyboard, Android still
 *     shows the soft IME when `show_ime_with_hard_keyboard` is set — the
 *     composer STAYS COMPOSED and the DRAFT SURVIVES the open→close round
 *     trip (no blank strip, no state loss — §5.7/§8.4).
 *  2. HARDWARE KEYS: hardware Enter inserts a NEWLINE in the multi-line
 *     field (the documented no-accidental-send split; Ctrl+Enter sends).
 *  3. P6-R03's closure: the UNIFIED STUDIO HEADER carries the workspace
 *     switcher and the session actions, and the shell's own top bar is NOT
 *     composed on the studio route (no two stacked bars).
 *
 * Runs in the e2e-device workflow's Stage B (connectedDebugAndroidTest).
 * Shell access follows the suite family's established
 * `uiAutomation.executeShellCommand` helper (no extra dependency).
 */
class StudioKeyboardImeE2ETest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val instrumentation
        get() = InstrumentationRegistry.getInstrumentation()

    /** Runs a shell command as the instrumentation (shell) user and drains its output. */
    private fun shell(command: String): String {
        val parcel = instrumentation.uiAutomation.executeShellCommand(command)
        return parcel.use { pfd ->
            FileInputStream(pfd.fileDescriptor).use { it.readBytes() }.toString(Charsets.UTF_8)
        }
    }

    private fun imeShown(): Boolean =
        shell("dumpsys input_method").contains("mInputShown=true")

    private fun openStudio() {
        composeRule.onNodeWithTag("nav_tab_chat").performClick()
        composeRule.waitUntil(30_000) {
            composeRule.onAllNodesWithTag("agent_studio_screen")
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun composerDraftText(): String = composeRule
        .onNodeWithTag("prompt_text_field")
        .fetchSemanticsNode()
        .config[SemanticsProperties.EditableText]
        .toString()

    @Test
    fun softImeRoundTripKeepsTheComposerComposedAndTheDraftIntact() {
        // The CI emulator attaches a hardware keyboard, which suppresses the
        // soft IME by default — the documented CI seam for SOFT-IME testing
        // is this secure setting (a TEST-ENVIRONMENT control; the product
        // reads real insets either way).
        shell("settings put secure show_ime_with_hard_keyboard 1")

        openStudio()

        // Focus the composer and type — the soft IME must OPEN.
        composeRule.onNodeWithTag("prompt_text_field").performClick()
        composeRule.onNodeWithTag("prompt_text_field").performTextInput("مسودة قبل لوحة المفاتيح")
        composeRule.waitUntil(20_000) { imeShown() }

        // §8.4 (IME open): the composer is STILL COMPOSED — no blank strip
        // eats it (the composer owns the single imePadding of this screen).
        assertTrue(
            "the composer must stay composed while the soft IME is open",
            composeRule.onAllNodesWithTag("chat_composer")
                .fetchSemanticsNodes().isNotEmpty()
        )
        assertEquals(
            "the draft stays intact while the IME is open",
            "مسودة قبل لوحة المفاتيح",
            composerDraftText()
        )

        // Close the IME (the back key's first consumer is the IME itself).
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        composeRule.waitUntil(20_000) { !imeShown() }

        // §8.4 (IME closed): the draft SURVIVED the round trip, and the
        // composer is still the action surface.
        composeRule.onNodeWithTag("chat_composer").assertExists()
        assertEquals(
            "the draft must survive the IME open→close round trip",
            "مسودة قبل لوحة المفاتيح",
            composerDraftText()
        )
    }

    @Test
    fun hardwareEnterInsertsANewlineAndNeverSendsAccidentally() {
        openStudio()

        composeRule.onNodeWithTag("prompt_text_field").performClick()
        composeRule.onNodeWithTag("prompt_text_field").performTextInput("سطر أول")

        // §5.7: hardware Enter = a NEWLINE (never an accidental send —
        // Ctrl+Enter is the send shortcut; the soft IME's action key is the
        // other send path).
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)

        composeRule.waitForIdle()
        assertEquals(
            "hardware Enter inserts a newline in the multi-line field",
            "سطر أول\n",
            composerDraftText()
        )
    }

    @Test
    fun theUnifiedStudioHeaderCarriesIdentityAndTheShellTopBarIsAbsent() {
        // §5.3 (P6-R03's closure): ONE header — the workspace switcher and
        // the session actions live IN the unified header; the shell's own
        // top bar is NOT composed on the studio route.
        openStudio()
        composeRule.waitUntil(15_000) {
            composeRule.onAllNodesWithTag("workspace_switcher")
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            "the shell top bar must NOT compose on the studio route",
            composeRule.onAllNodesWithTag("main_top_bar")
                .fetchSemanticsNodes().isEmpty()
        )
        composeRule.onNodeWithTag("chat_header").assertExists()
        composeRule.onNodeWithTag("btn_new_session").assertExists()
    }
}
