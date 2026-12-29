package com.example.e2e

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.presentation.ui.components.RenameWorkspaceDialog
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * PHASE 5 (Contract V1.2 §4.4.C / §8 — P5-F4): the ASSEMBLED, STATELESS
 * Workspace rename dialog on a real device. The JVM pins the draft rules and
 * the popup-free field (RenameWorkspaceDraftTest, ContextSwitchDialogsUiTest)
 * and the ViewModel's ownership of the draft (SettingsViewModelTest); a Compose
 * text field inside an AlertDialog never settles under Robolectric (upstream
 * issuetracker.google.com/issues/503993979), so the dialog itself — Save
 * gating, the inline reason, the handed draft, and the draft surviving an
 * Activity recreation — is adjudicated here on the CI emulator.
 *
 * The draft is hoisted exactly as in production (SettingsViewModel owns it):
 * the dialog renders what it is handed, so an Activity recreation that
 * re-creates the activity's content finds the draft where the owner kept it.
 */
@RunWith(AndroidJUnit4::class)
class RenameWorkspaceDialogDeviceTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var delivered: String? = null
    private var dismissed = 0

    /** The owner-held draft (production: SettingsViewModel.renameDraft). */
    private var draft by mutableStateOf("Old name")

    /** The owner-held rejection key (production: SettingsViewModel.renameRejection). */
    private var rejection by mutableStateOf<String?>(null)

    private fun content(): @Composable () -> Unit = {
        MyApplicationTheme {
            RenameWorkspaceDialog(
                initialName = "Old name",
                draft = draft,
                rejectionKey = rejection,
                onDraftChange = { draft = it },
                onConfirm = { delivered = it },
                onDismiss = { dismissed++ }
            )
        }
    }

    /** Sets the activity's content the way an Activity's onCreate does (and again after a recreation). */
    private fun show() {
        composeRule.activityRule.scenario.onActivity { it.setContent(content = content()) }
        composeRule.waitForIdle()
    }

    /** A dialog window settles asynchronously on a device — wait for the node, then pin it is displayed. */
    private fun awaitDisplayed(tag: String) {
        composeRule.waitUntil(10_000) {
            runCatching { composeRule.onNodeWithTag(tag).assertIsDisplayed() }.isSuccess
        }
        composeRule.onNodeWithTag(tag).assertIsDisplayed()
    }

    @Test
    fun saveIsEnabledOnlyForAnAcceptableChange_andHandsTheTypedDraft() {
        show()
        awaitDisplayed("ws_rename_field")
        val field = composeRule.onNodeWithTag("ws_rename_field")
        val save = composeRule.onNodeWithTag("btn_confirm_workspace_rename")
        save.assertIsDisplayed().assertHeightIsAtLeast(48.dp)

        // Unchanged → nothing to save.
        composeRule.onNodeWithText("Old name").assertIsDisplayed()
        save.assertIsNotEnabled()
        composeRule.onNodeWithTag("ws_rename_reason").assertDoesNotExist()

        // Blank → the reason, Save stays disabled.
        field.performTextReplacement("")
        composeRule.onNodeWithText("A blank name is not accepted.").assertIsDisplayed()
        save.assertIsNotEnabled()

        // Over the limit → its own reason, Save stays disabled.
        field.performTextReplacement("x".repeat(81))
        composeRule.onNodeWithText("The name is longer than the allowed limit (80 characters).").assertIsDisplayed()
        save.assertIsNotEnabled()

        // A real change → enabled; the typed draft is handed over as typed.
        field.performTextReplacement("  New name  ")
        composeRule.onNodeWithTag("ws_rename_reason").assertDoesNotExist()
        save.assertIsEnabled()
        save.performClick()
        composeRule.waitForIdle()
        assertEquals("  New name  ", delivered)
        assertEquals(0, dismissed)
    }

    @Test
    fun aServiceRejectionIsShownWithItsReason() {
        // (a) The production sequence: the user pressed Save and the service rejected
        //     the rename — the reason arrives by recomposition and is shown inline.
        rejection = null
        show()
        awaitDisplayed("ws_rename_field")
        rejection = "set_vm_rename_failed"
        composeRule.waitForIdle()
        composeRule.onNodeWithText("The new name could not be saved.").assertIsDisplayed()

        // (b) The rejection is also shown when the dialog is composed with it already
        //     present (e.g. after an Activity recreation while it is displayed).
        rejection = "set_vm_rename_failed"
        show()
        awaitDisplayed("ws_rename_reason")
        composeRule.onNodeWithText("The new name could not be saved.").assertIsDisplayed()

        composeRule.onNodeWithTag("btn_cancel_workspace_rename").assertHeightIsAtLeast(48.dp).performClick()
        composeRule.waitForIdle()
        assertEquals(1, dismissed)
        assertNull(delivered)
    }

    @Test
    fun theDraftSurvivesActivityRecreation() {
        show()
        awaitDisplayed("ws_rename_field")
        composeRule.onNodeWithTag("ws_rename_field").performTextReplacement("Kept draft")
        composeRule.onNodeWithText("Kept draft").assertIsDisplayed()

        // The Activity is re-created and (as MainActivity does in onCreate) sets its
        // content again; the owner-held draft is what the stateless dialog renders.
        composeRule.activityRule.scenario.recreate()
        composeRule.activityRule.scenario.onActivity { it.setContent(content = content()) }
        composeRule.waitForIdle()

        awaitDisplayed("ws_rename_field")
        composeRule.onNodeWithText("Kept draft").assertIsDisplayed()
        composeRule.onNodeWithText("Old name").assertDoesNotExist()
        composeRule.onNodeWithTag("btn_confirm_workspace_rename").performClick()
        composeRule.waitForIdle()
        assertEquals("Kept draft", delivered)
    }
}
