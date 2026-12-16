package com.example.presentation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import com.example.domain.core.session.ChatMode
import com.example.domain.core.session.ConversationSession
import com.example.domain.core.session.ConversationSessionId
import com.example.presentation.ui.screens.home.HomeScreen
import com.example.ui.theme.MyApplicationTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * ============================================================================
 * HomeRoborazziMatrixTest — the TL-09 matrix pass for the HOME work center
 * ============================================================================
 *
 * The Home surface's two language faces over the SAME honest loaded state
 * (a real workspace, a bound project, and a recent-sessions list with two
 * durable rows):
 *
 *  - `home_loaded_ar` — the AR/RTL face (the AR qualifier + the RTL wrapper
 *    MainActivity derives for an Arabic effective locale);
 *  - `home_loaded_en` — the EN/LTR face (the EN qualifier + the LTR wrapper).
 *
 * Baseline-record reason (rule 18.9): first captures for this surface in
 * both faces — the screen renders through resources (waves 1–4), so the
 * captures pin the production rendering per locale. The seeded session
 * TITLES stay their seeded Arabic (user content renders verbatim per
 * D-16 — the honest mixed-content state).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class HomeRoborazziMatrixTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sessions(): List<ConversationSession> = listOf(
        ConversationSession(
            id = ConversationSessionId("sess_home_1"),
            workspaceId = "ws_shot",
            title = "جلسة تحليل البيانات",
            mode = ChatMode.QUICK_CHAT,
            agentName = "المحادثة السريعة",
            turnCount = 12,
            totalTokensConsumed = 18_400,
            lastActiveAtEpochMs = 1_700_000_000_000L
        ),
        ConversationSession(
            id = ConversationSessionId("sess_home_2"),
            workspaceId = "ws_shot",
            title = "خطة الإصدار الأسبوعية",
            mode = ChatMode.QUICK_CHAT,
            agentName = "المحادثة السريعة",
            turnCount = 4,
            totalTokensConsumed = 5_120,
            lastActiveAtEpochMs = 1_699_999_000_000L
        )
    )

    private fun captureHome(dir: String, direction: LayoutDirection) {
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    HomeScreen(
                        workspaceName = "مساحة اللقطة",
                        currentProjectName = "مشروع مساحة العمل الافتراضية",
                        recentSessions = sessions(),
                        onNewSession = {},
                        onOpenSession = {},
                        onNavigate = {},
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage(filePath = "$dir/home_loaded.png")
    }

    @Test
    @Config(qualifiers = "ar-" + RobolectricDeviceQualifiers.Pixel8)
    fun home_loaded_ar_rtl() {
        captureHome("src/test/screenshots/home", LayoutDirection.Rtl)
    }

    @Test
    @Config(qualifiers = "en-" + RobolectricDeviceQualifiers.Pixel8)
    fun home_loaded_en_ltr() {
        captureHome("src/test/screenshots/home_en", LayoutDirection.Ltr)
    }
}
