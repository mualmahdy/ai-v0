package com.example.e2e

import androidx.activity.ComponentActivity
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
 * PHASE 5 (Contract V1.2 §4.4.C / §8 — P5-F4): the ASSEMBLED Workspace rename
 * dialog on a real device. The JVM pins the draft rules and the popup-free
 * field (RenameWorkspaceDraftTest, ContextSwitchDialogsUiTest); a Compose text
 * field inside an AlertDialog never settles under Robolectric (upstream
 * issuetracker.google.com/issues/503993979), so the dialog itself — Save
 * gating, the inline reason, the handed draft, and the draft surviving an
 * Activity recreation — is adjudicated here on the CI emulator.
 */
@RunWith(AndroidJUnit4::class)
class RenameWorkspaceDialogDeviceTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var delivered: String? = null
    private var dismissed: Int = 0

    private fun showDialog(initialName: String = "Old name", rejectionKey: String? = null) {
        composeRule.setContent {
            MyApplicationTheme {
                RenameWorkspaceDialog(
                    initialName = initialName,
                    rejectionKey = rejectionKey,
                    onConfirm = { delivered = it },
                    onDismiss = { dismissed++ }
                )
            }
        }
    }

    @Test
    fun saveIsEnabledOnlyForAnAcceptableChange_andHandsTheTypedDraft() {
        showDialog()
        val field = composeRule.onNodeWithTag("ws_rename_field")
        val save = composeRule.onNodeWithTag("btn_confirm_workspace_rename")
        field.assertIsDisplayed()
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
        showDialog(rejectionKey = "set_vm_rename_failed")
        composeRule.onNodeWithTag("ws_rename_reason").assertIsDisplayed()
        composeRule.onNodeWithText("The new name could not be saved.").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_cancel_workspace_rename").assertHeightIsAtLeast(48.dp).performClick()
        composeRule.waitForIdle()
        assertEquals(1, dismissed)
        assertNull(delivered)
    }

    @Test
    fun theDraftSurvivesActivityRecreation() {
        showDialog()
        composeRule.onNodeWithTag("ws_rename_field").performTextReplacement("Kept draft")
        composeRule.onNodeWithText("Kept draft").assertIsDisplayed()

        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("ws_rename_field").assertIsDisplayed()
        composeRule.onNodeWithText("Kept draft").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_confirm_workspace_rename").performClick()
        composeRule.waitForIdle()
        assertEquals("Kept draft", delivered)
    }
}
