package com.example.presentation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import com.example.presentation.state.ApprovalBlockState
import com.example.presentation.state.CapabilityKind
import com.example.presentation.state.ChatArtifactRef
import com.example.presentation.state.ChatEntry
import com.example.presentation.state.ChatEntryAttachment
import com.example.presentation.state.ChatSourceRef
import com.example.presentation.state.ExecutionPhase
import com.example.presentation.state.ExecutionStep
import com.example.presentation.state.UiText
import com.example.presentation.state.LiveExecutionState
import com.example.presentation.ui.screens.studio.ConversationTimeline
import com.example.presentation.ui.screens.studio.ExecutionLifecycleView
import com.example.presentation.ui.screens.studio.SmartArtifactCanvas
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
 * ChatSurfaceRoborazziEnMatrixTest — the TL-09 EN/LTR matrix pass for the
 * CHAT surface
 * ============================================================================
 *
 * The scheduled EN/LTR half of the chat matrix: the SAME honest states the
 * AR matrix pins (ChatSurfaceRoborazziMatrixTest), composed under the EN
 * qualifier with the LTR wrapper (the direction an English display locale
 * derives at the app level). The screens render through resources now
 * (wave-2 chat_* keys, both faces), so this pass captures the production
 * English rendering of the conversation surfaces:
 *
 *  1. the RICH conversation (user + markdown answer + sources + reasoning
 *     + capability result + pending approval block);
 *  2. the live STREAMING phase with the real step history;
 *  3. the ARTIFACT CANVAS over a deterministic markdown artifact.
 *
 * The seeded conversation CONTENT stays its seeded Arabic (user/model
 * content renders verbatim per D-16 — the honest mixed-content state, the
 * exact TL-03 scenario: RTL-run content inside an LTR layout). All chrome
 * (status pills, action labels, lifecycle headers, canvas actions)
 * resolves through values-en.
 *
 * Determinism contract: the AR matrix's fixed-timestamp rule applies
 * identically (startedAtMs = 0; fixed step timestamps).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-" + RobolectricDeviceQualifiers.Pixel8, sdk = [36])
class ChatSurfaceRoborazziEnMatrixTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val screenshotDir = "src/test/screenshots/chat_en"

    private fun ltr(content: @androidx.compose.runtime.Composable () -> Unit) {
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    content()
                }
            }
        }
    }

    private val markdownAnswer = """
        **الخلاصة**: المحلّل الجديد يعالج **الغامق** و*المائل* و`المفرّد`.

        ```kotlin
        // توثيق الجلسة
        @Composable
        fun SessionCard(title: String, count: Int = 0) {
            val label = if (count > 0) "دورة ${'$'}count" else "فارغة"
            Text(text = label)
        }
        ```

        | المرحلة | الحالة |
        |---------|--------|
        | التحليل | مكتملة |
        | التنفيذ | جارية |
    """.trimIndent()

    private fun richAssistantEntry(id: String) = ChatEntry.Assistant(
        id = id,
        text = markdownAnswer,
        agentName = "المحلل التقني",
        agentRole = "تحليل الأنظمة",
        isSuccessful = true,
        modelResourceId = "model-x",
        tokensConsumed = 1_240,
        durationMs = 8_400L,
        eventCount = 12,
        sources = listOf(
            ChatSourceRef(title = "توثيق Compose — القوائم", url = "https://example.com/docs", providerId = "search", confidenceScore = 0.9f),
            ChatSourceRef(title = "دليل Kotlin للأنماط", url = null, providerId = "knowledge", confidenceScore = null)
        ),
        artifacts = listOf(
            ChatArtifactRef(
                artifactId = "art_1", name = "تقرير-الجلسة.md", type = "DOCUMENT",
                mimeType = "text/markdown", sizeBytes = 2_048, storageUri = "file://sandbox/art1"
            )
        ),
        reasoning = "أراجع أولاً بنية القوائم في Compose، ثم أقارن أنماط إدارة الحالة، وأخلص إلى أن الحل الأبسط يخدم الحالة المطلوبة هنا دون تعقيد إضافي."
    )

    private val thinkingReasoning =
        "المستخدم يسأل عن مقارنة معمارية؛ سأبدأ بجمع الحقائق من الاستعلام الشبكي, " +
            "ثم أرتّب أوجه المقارنة في جدول، وأختم بتوصية عملية مرتبطة بحجم مشروعه."

    // ------------------------------------------------------------------
    // 1. The rich conversation (EN chrome over the seeded AR content)
    // ------------------------------------------------------------------

    @Test
    fun chat_timeline_rich_conversation_en() {
        val timeline = listOf(
            ChatEntry.User(
                id = "u1",
                text = "لخّص لي حالة القوائم في Compose مع مثال كود.",
                attachments = listOf(
                    ChatEntryAttachment(
                        id = "att1", name = "ملاحظات-المراجعة.md", mimeType = "text/markdown",
                        sizeBytes = 3_072, storageUri = "file://sandbox/att1", artifactId = "art_1"
                    )
                )
            ),
            richAssistantEntry("a1"),
            ChatEntry.CapabilityResult(
                id = "cap1",
                kind = CapabilityKind.SEARCH,
                title = UiText.Raw("بحث ويبي موثوق"),
                summary = UiText.Raw("تم — 5 نتائج ذات صلة عالية"),
                detail = null,
                sources = listOf(ChatSourceRef(title = "مرجع أول", url = "https://example.com/1", providerId = "search", confidenceScore = 0.8f)),
                isPending = false
            ),
            ChatEntry.ApprovalBlock(
                id = "apr1",
                approvalId = "apr_x",
                executionId = "exec_x",
                toolName = "حذف ملفات مؤقتة",
                riskLevel = "HIGH",
                description = "حذف 12 ملفاً مؤقتاً من مساحة العمل",
                requestedAction = UiText.Raw("تنفيذ الحذف"),
                justification = "سياسة الحوكمة تتطلب موافقة صريحة للعمليات عالية الخطورة",
                state = ApprovalBlockState.PENDING
            )
        )
        ltr {
            ConversationTimeline(
                timeline = timeline,
                liveExecution = null,
                streamText = "",
                sendSignal = 0,
                conversationKey = "shot-rich-en",
                emptyContent = {},
                onCopy = {}, onEdit = {}, onRegenerate = {}, onRetry = {},
                onApprove = {}, onReject = {}, onRetryAfterApproval = {}, onGrantAlways = {},
                modifier = Modifier.fillMaxSize()
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage(filePath = "$screenshotDir/timeline_rich_conversation.png")
    }

    // ------------------------------------------------------------------
    // 2. The live STREAMING phase (EN chrome, markdown as it arrives)
    // ------------------------------------------------------------------

    @Test
    fun chat_live_streaming_markdown_en() {
        val streamingText = """
            **مقدمة الجواب** تصل تدريجياً وتُنسّق فوراً:

            ```kotlin
            val summary = sessions.sumOf { it.turnCount }
            println("الدورات: ${'$'}summary")
            ```

            وجدول الجزء الواصل حتى الآن:
        """.trimIndent()
        val live = LiveExecutionState(
            executionId = "exec_stream_en",
            phase = ExecutionPhase.STREAMING,
            startedAtMs = 0L,
            actionCount = 2,
            toolCount = 1,
            steps = listOf(
                ExecutionStep(label = UiText.Raw("تنفيذ أداة برمجية مباشرة"), timestampMs = 1_200L),
                ExecutionStep(label = UiText.Raw("تم: اكتمل الحساب"), timestampMs = 2_400L)
            ),
            originUserEntryId = "u4"
        )
        ltr {
            ExecutionLifecycleView(
                live = live,
                streamText = streamingText,
                reasoningText = thinkingReasoning,
                onCopyStream = {}
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage(filePath = "$screenshotDir/live_streaming_markdown.png")
    }

    // ------------------------------------------------------------------
    // 3. The ARTIFACT CANVAS (EN chrome over the deterministic artifact)
    // ------------------------------------------------------------------

    @Test
    fun chat_artifact_canvas_markdown_en() {
        val artifact = ChatArtifactRef(
            artifactId = "art_canvas_en",
            name = "تقرير-المراجعة-الفنية.md",
            type = "DOCUMENT",
            mimeType = "text/markdown",
            sizeBytes = 18_432,
            storageUri = "file://sandbox/art_canvas_en"
        )
        val content = """
            **الخلاصة التنفيذية**: الأثر يُعاين عبر مسار القراءة الحقيقي بالنطاق.

            - البند الأول مع **تأكيد**
            - البند الثاني مع *تفصيل*

            ```kotlin
            // مقتطف من الأثر
            fun render(artifact: String): String = "معاينة: ${'$'}artifact"
            ```
        """.trimIndent()
        ltr {
            SmartArtifactCanvas(
                artifact = artifact,
                content = content,
                isLoading = false,
                error = null,
                onEdit = {},
                onClose = {},
                modifier = Modifier
                    .fillMaxSize()
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage(filePath = "$screenshotDir/artifact_canvas_markdown.png")
    }
}
