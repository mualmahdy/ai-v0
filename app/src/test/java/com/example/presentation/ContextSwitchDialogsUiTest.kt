package com.example.presentation

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.presentation.state.UnsavedWork
import com.example.presentation.ui.components.ProjectSwitchConfirmDialog
import com.example.presentation.state.RenameWorkspaceDraft
import com.example.presentation.ui.components.RenameWorkspaceField
import com.example.presentation.ui.components.WorkspaceSwitchConfirmDialog
import com.example.presentation.ui.components.WorkspaceSwitcherOptionLabel
import com.example.presentation.viewmodel.ProjectsViewModel
import com.example.presentation.viewmodel.SettingsViewModel
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * ============================================================================
 * PHASE 5 (Contract V1.2 §4.4.B / §4.4.C / §8 — P5-F4): the context-switch
 * confirmations and the Workspace rename dialog — RTL/LTR, honest content,
 * semantics, touch targets
 * ============================================================================
 *
 * The dialogs render ONLY the facts handed to them by the owning
 * ViewModels: the live executions counted in the CURRENT workspace, the
 * real unsaved-work items, the action's real target. The buttons are ≥48dp
 * and call back exactly once; nothing is fabricated when there is nothing
 * to report. The rename draft is validated inline (reason shown, Save
 * disabled) and survives recreation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ContextSwitchDialogsUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun setContent(direction: LayoutDirection, content: @androidx.compose.runtime.Composable () -> Unit) {
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    content()
                }
            }
        }
    }

    private fun textOf(tag: String): String =
        composeTestRule.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString(" ") { it.text }

    // ------------------------------------------------------------------
    // §4.4.B — Workspace switch confirmation
    // ------------------------------------------------------------------

    private fun workspaceSwitchFlow(direction: LayoutDirection, composerLine: String, canvasLine: String, discardLine: String) {
        var confirmed = 0
        var cancelled = 0
        val pending = SettingsViewModel.PendingWorkspaceSwitch(
            targetWorkspaceId = "ws-2",
            targetWorkspaceName = "target-ws-name",
            activeExecutionCount = 2,
            unsavedWork = UnsavedWork(composerDraft = true, attachmentDrafts = 0, importingAttachment = false, artifactCanvasEdits = true)
        )
        setContent(direction) {
            WorkspaceSwitchConfirmDialog(
                pending = pending,
                currentWorkspaceName = "current-ws-name",
                onConfirm = { confirmed++ },
                onCancel = { cancelled++ }
            )
        }
        composeTestRule.waitForIdle()

        // The target is named.
        composeTestRule.onNodeWithText("target-ws-name", substring = true).assertIsDisplayed()
        // The execution reason: present, tagged, names the CURRENT workspace only.
        val executionLine = composeTestRule.onNodeWithTag("ws_switch_reason_execution")
        executionLine.assertIsDisplayed()
        val executionText = textOf("ws_switch_reason_execution")
        assertTrue("execution line must name the current workspace, was: $executionText", executionText.contains("current-ws-name"))
        assertTrue("execution line must not name the target workspace, was: $executionText", !executionText.contains("target-ws-name"))
        // The pinned-context statement (what is proven; no follow promise).
        composeTestRule.onNodeWithText(directionStatement(direction), substring = true).assertIsDisplayed()
        // The unsaved items: exactly the two that exist, each spelled out.
        composeTestRule.onNodeWithTag("unsaved_work_lines").assertIsDisplayed()
        composeTestRule.onNodeWithText(composerLine).assertIsDisplayed()
        composeTestRule.onNodeWithText(canvasLine).assertIsDisplayed()
        composeTestRule.onNodeWithText(discardLine).assertIsDisplayed()

        val confirm = composeTestRule.onNodeWithTag("btn_confirm_workspace_switch")
        val stay = composeTestRule.onNodeWithTag("btn_cancel_workspace_switch")
        confirm.assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        stay.assertIsDisplayed().assertHeightIsAtLeast(48.dp)

        stay.performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, confirmed)
        assertEquals(1, cancelled)
        confirm.performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, confirmed)
        assertEquals(1, cancelled)
    }

    private fun directionStatement(direction: LayoutDirection): String =
        if (direction == LayoutDirection.Rtl) "لا يُعاد ربطه بالمساحة الجديدة" else "is not re-bound to the new workspace"

    @Test
    @Config(qualifiers = "ar-" + "w360dp-h800dp-xhdpi")
    fun `workspace switch confirmation under Arabic RTL states only the proven facts`() {
        workspaceSwitchFlow(
            LayoutDirection.Rtl,
            composerLine = "نص غير مرسل في حقل الكتابة.",
            canvasLine = "تعديلات غير محفوظة في لوحة المخرج.",
            discardLine = "سيُفقد العمل غير المحفوظ المذكور أعلاه إن واصلت."
        )
    }

    @Test
    @Config(qualifiers = "en-" + "w360dp-h800dp-xhdpi")
    fun `workspace switch confirmation under English LTR states only the proven facts`() {
        workspaceSwitchFlow(
            LayoutDirection.Ltr,
            composerLine = "Unsent text in the composer.",
            canvasLine = "Unsaved edits in the artifact canvas.",
            discardLine = "The unsaved work listed above will be lost if you continue."
        )
    }

    @Test
    @Config(qualifiers = "en-" + "w360dp-h800dp-xhdpi")
    fun `a held switch with only unsaved work shows no execution line and no per-workspace indicator`() {
        setContent(LayoutDirection.Ltr) {
            WorkspaceSwitchConfirmDialog(
                pending = SettingsViewModel.PendingWorkspaceSwitch(
                    targetWorkspaceId = "ws-2",
                    targetWorkspaceName = "Other",
                    activeExecutionCount = 0,
                    unsavedWork = UnsavedWork(composerDraft = true, attachmentDrafts = 0, importingAttachment = false, artifactCanvasEdits = false)
                ),
                currentWorkspaceName = "Here",
                onConfirm = {},
                onCancel = {}
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("ws_switch_reason_execution").assertDoesNotExist()
        composeTestRule.onNodeWithText("is not re-bound to the new workspace", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Unsent text in the composer.").assertIsDisplayed()
        composeTestRule.onNodeWithText("Unsaved edits in the artifact canvas.").assertDoesNotExist()
        composeTestRule.onNodeWithText("Unsent text in the composer.").assertIsDisplayed()
        composeTestRule.onAllNodes(hasText("Here", substring = true)).assertCountEquals(0)
    }

    // ------------------------------------------------------------------
    // §8 — Project switch confirmation
    // ------------------------------------------------------------------

    private fun projectSwitchFlow(
        direction: LayoutDirection,
        pending: ProjectsViewModel.PendingProjectSwitch,
        expectedActionLine: String
    ) {
        var confirmed = 0
        var cancelled = 0
        setContent(direction) {
            ProjectSwitchConfirmDialog(pending = pending, projectName = "the-project", onConfirm = { confirmed++ }, onCancel = { cancelled++ })
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(expectedActionLine).assertIsDisplayed()
        composeTestRule.onNodeWithText("Unsent text in the composer.").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_confirm_project_switch").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("btn_cancel_project_switch").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("btn_confirm_project_switch").performClick()
        composeTestRule.onNodeWithTag("btn_cancel_project_switch").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, confirmed)
        assertEquals(1, cancelled)
    }

    private val draft = UnsavedWork(composerDraft = true, attachmentDrafts = 0, importingAttachment = false, artifactCanvasEdits = false)

    @Test
    @Config(qualifiers = "en-" + "w360dp-h800dp-xhdpi")
    fun `project switch confirmation names the OPEN target`() {
        projectSwitchFlow(
            LayoutDirection.Ltr,
            ProjectsViewModel.PendingProjectSwitch(ProjectsViewModel.PendingProjectSwitch.PendingAction.OPEN, 7L, draft),
            "\"the-project\" will become the active project."
        )
    }

    @Test
    @Config(qualifiers = "en-" + "w360dp-h800dp-xhdpi")
    fun `project switch confirmation names the CREATE target from the held typed name`() {
        projectSwitchFlow(
            LayoutDirection.Ltr,
            ProjectsViewModel.PendingProjectSwitch(ProjectsViewModel.PendingProjectSwitch.PendingAction.CREATE, 0L, draft, targetName = "typed-name", targetDescription = ""),
            "\"typed-name\" will be created and become the active project."
        )
    }

    @Test
    @Config(qualifiers = "ar-" + "w360dp-h800dp-xhdpi")
    fun `project switch confirmation under Arabic RTL names the ARCHIVE of the current project`() {
        var cancelled = 0
        setContent(LayoutDirection.Rtl) {
            ProjectSwitchConfirmDialog(
                pending = ProjectsViewModel.PendingProjectSwitch(ProjectsViewModel.PendingProjectSwitch.PendingAction.ARCHIVE, 7L, draft),
                projectName = "المشروع-الحالي",
                onConfirm = {},
                onCancel = { cancelled++ }
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("ستُؤرشف «المشروع-الحالي» وهو المشروع النشط الحالي.").assertIsDisplayed()
        composeTestRule.onNodeWithText("نص غير مرسل في حقل الكتابة.").assertIsDisplayed()
        composeTestRule.onNodeWithText("سيُفقد العمل غير المحفوظ المذكور أعلاه إن واصلت.").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_cancel_project_switch").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, cancelled)
    }

    // ------------------------------------------------------------------
    // §4.4.C — Workspace rename dialog
    // ------------------------------------------------------------------

    /**
     * The rename FIELD (popup-free — a text field inside AlertDialog/Dialog never
     * idles under Robolectric, see RenameWorkspaceField) under both directions:
     * the inline reason follows the draft's real problem; the input cap refuses
     * over-long typing instead of truncating silently.
     */
    private fun renameFieldFlow(direction: LayoutDirection, blankReason: String, longReason: String, failedReason: String, label: String) {
        var draft by mutableStateOf("Old name")
        var rejected by mutableStateOf(false)
        var lastTyped: String? = null
        setContent(direction) {
            RenameWorkspaceField(
                draft = draft,
                onDraftChange = { lastTyped = it; draft = it },
                problem = RenameWorkspaceDraft.problemOf(draft, rejected)
            )
        }
        composeTestRule.waitForIdle()
        val field = composeTestRule.onNodeWithTag("ws_rename_field")
        field.assertIsDisplayed()
        composeTestRule.onNodeWithText(label).assertIsDisplayed()
        composeTestRule.onNodeWithTag("ws_rename_reason", useUnmergedTree = true).assertDoesNotExist()

        // Blank → its reason.
        field.performTextReplacement("")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(blankReason).assertIsDisplayed()
        // The tag lives inside the field's merged semantics; this proves the negative checks can see it.
        composeTestRule.onNodeWithTag("ws_rename_reason", useUnmergedTree = true).assertExists()

        // Longer than the limit → its own reason (the draft itself is kept, never truncated).
        field.performTextReplacement("x".repeat(81))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(longReason).assertIsDisplayed()
        assertEquals(81, lastTyped!!.length)

        // Within the limit again, but rejected by the service → the rejection reason.
        field.performTextReplacement("New name")
        rejected = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(failedReason).assertIsDisplayed()
        composeTestRule.onNodeWithText(longReason).assertDoesNotExist()

        // Resolved → no reason left.
        rejected = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("ws_rename_reason", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "ar-" + "w360dp-h800dp-xhdpi")
    fun `rename field under Arabic RTL shows the reason of the real problem`() {
        renameFieldFlow(
            LayoutDirection.Rtl,
            blankReason = "لا يقبل اسم فارغ.",
            longReason = "الاسم أطول من الحد المسموح (80 حرفاً).",
            failedReason = "تعذّر حفظ الاسم الجديد.",
            label = "الاسم الجديد"
        )
    }

    @Test
    @Config(qualifiers = "en-" + "w360dp-h800dp-xhdpi")
    fun `rename field under English LTR shows the reason of the real problem`() {
        renameFieldFlow(
            LayoutDirection.Ltr,
            blankReason = "A blank name is not accepted.",
            longReason = "The name is longer than the allowed limit (80 characters).",
            failedReason = "The new name could not be saved.",
            label = "New name"
        )
    }

    // ------------------------------------------------------------------
    // §4.4.A — the switcher row: text + glyph, selection exposed, no execution indicator
    // ------------------------------------------------------------------

    private fun switcherRowFlow(direction: LayoutDirection, selectedLabel: String) {
        setContent(direction) {
            Column {
                WorkspaceSwitcherOptionLabel(name = "First", selected = true, selectedLabel = selectedLabel, modifier = Modifier.testTag("opt_first"))
                WorkspaceSwitcherOptionLabel(name = "Second", selected = false, selectedLabel = selectedLabel, modifier = Modifier.testTag("opt_second"))
            }
        }
        composeTestRule.waitForIdle()
        val first = composeTestRule.onNodeWithTag("opt_first")
        val second = composeTestRule.onNodeWithTag("opt_second")
        first.assertIsDisplayed()
        second.assertIsDisplayed()
        assertEquals(true, first.fetchSemanticsNode().config[SemanticsProperties.Selected])
        assertEquals(false, second.fetchSemanticsNode().config[SemanticsProperties.Selected])
        // The accessible name of the active row carries the "active" label; the other row is just its name.
        assertEquals("First, $selectedLabel", first.fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString())
        assertEquals("Second", second.fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString())
        // The label appears exactly once (on the selected row) and as real text, never colour alone.
        composeTestRule.onAllNodes(hasText(selectedLabel)).assertCountEquals(1)
        composeTestRule.onNodeWithText("First").assertIsDisplayed()
        composeTestRule.onNodeWithText("Second").assertIsDisplayed()
        // No per-workspace execution marker of any kind.
        val tags = composeTestRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.TestTag))
            .fetchSemanticsNodes().map { node -> node.config[SemanticsProperties.TestTag] }
        assertEquals(listOf("opt_first", "opt_second"), tags)
    }

    @Test
    @Config(qualifiers = "ar-" + "w360dp-h800dp-xhdpi")
    fun `switcher row under Arabic RTL marks the active workspace by text and selection`() {
        switcherRowFlow(LayoutDirection.Rtl, selectedLabel = "نشطة")
    }

    @Test
    @Config(qualifiers = "en-" + "w360dp-h800dp-xhdpi")
    fun `switcher row under English LTR marks the active workspace by text and selection`() {
        switcherRowFlow(LayoutDirection.Ltr, selectedLabel = "Active")
    }
}
