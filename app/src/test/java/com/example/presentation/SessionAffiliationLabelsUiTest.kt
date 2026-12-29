package com.example.presentation

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import com.example.domain.core.session.ChatMode
import com.example.domain.core.session.ConversationSession
import com.example.domain.core.session.ConversationSessionId
import com.example.presentation.ui.screens.studio.LocalSessionBrowserScope
import com.example.presentation.ui.screens.studio.SessionAffiliationLabels
import com.example.presentation.ui.screens.studio.SessionBrowserScope
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * PHASE 5 (Contract V1.2 §4.2 "بيانات الصف" / §14.7 — P5-F2): the session
 * row's affiliation labels — scope badge (shared in workspace / private to
 * the active project, NAMED only when the browser's scope owns that project)
 * and the mode from the REAL enum (an AGENT session with NO agentId is still
 * "Agent" — the mode is never inferred from agentId). Arabic RTL and
 * English LTR.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SessionAffiliationLabelsUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun session(projectId: Long?, mode: ChatMode, agentId: String? = null) = ConversationSession(
        id = ConversationSessionId("s1"),
        workspaceId = "ws",
        title = "جلسة",
        mode = mode,
        agentId = agentId,
        projectId = projectId
    )

    private fun render(session: ConversationSession, scope: SessionBrowserScope, direction: LayoutDirection) {
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(
                    LocalLayoutDirection provides direction,
                    LocalSessionBrowserScope provides scope
                ) {
                    Column(Modifier) { SessionAffiliationLabels(session = session) }
                }
            }
        }
    }

    private fun label(tag: String): String =
        composeTestRule.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].first().text

    @Test
    @Config(qualifiers = "ar-" + "w360dp-h800dp-xhdpi")
    fun `Arabic RTL - shared session, quick chat`() {
        render(session(null, ChatMode.QUICK_CHAT), SessionBrowserScope(7L, "مشروع ألف"), LayoutDirection.Rtl)
        assertEquals("مشتركة في مساحة العمل", label("session_scope_label_s1"))
        assertEquals("محادثة سريعة", label("session_mode_label_s1"))
    }

    @Test
    @Config(qualifiers = "ar-" + "w360dp-h800dp-xhdpi")
    fun `Arabic RTL - active project session named after the REAL active project, agent mode without agentId`() {
        render(session(7L, ChatMode.AGENT, agentId = null), SessionBrowserScope(7L, "مشروع ألف"), LayoutDirection.Rtl)
        assertEquals("خاصة بمشروع: مشروع ألف", label("session_scope_label_s1"))
        assertEquals("وكيل", label("session_mode_label_s1"))
    }

    @Test
    @Config(qualifiers = "ar-" + "w360dp-h800dp-xhdpi")
    fun `Arabic RTL - a row outside the scope's project never borrows the active project's name`() {
        render(session(9L, ChatMode.QUICK_CHAT), SessionBrowserScope(7L, "مشروع ألف"), LayoutDirection.Rtl)
        assertEquals("خاصة بمشروع", label("session_scope_label_s1"))
    }

    @Test
    @Config(qualifiers = "en-" + "w360dp-h800dp-xhdpi")
    fun `English LTR - shared and project labels`() {
        render(session(null, ChatMode.QUICK_CHAT), SessionBrowserScope(7L, "Project A"), LayoutDirection.Ltr)
        assertEquals("Shared in workspace", label("session_scope_label_s1"))
        assertEquals("Quick chat", label("session_mode_label_s1"))
    }

    @Test
    @Config(qualifiers = "en-" + "w360dp-h800dp-xhdpi")
    fun `English LTR - project session with the real name, agent mode`() {
        render(session(7L, ChatMode.AGENT), SessionBrowserScope(7L, "Project A"), LayoutDirection.Ltr)
        assertEquals("Project: Project A", label("session_scope_label_s1"))
        assertEquals("Agent", label("session_mode_label_s1"))
    }

    @Test
    @Config(qualifiers = "en-" + "w360dp-h800dp-xhdpi")
    fun `English LTR - unresolved project name is not fabricated`() {
        render(session(7L, ChatMode.QUICK_CHAT), SessionBrowserScope(7L, null), LayoutDirection.Ltr)
        assertEquals("Project session", label("session_scope_label_s1"))
    }
}
