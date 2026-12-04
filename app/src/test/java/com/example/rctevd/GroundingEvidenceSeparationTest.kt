package com.example.rctevd

import com.example.application.decision.TaskContractResolver
import com.example.domain.core.task.TaskIntentCategory
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * ============================================================================
 * RCTEVD corrective round — فصل أدلة المرفقات عن تصنيف النية (انحدار P5)
 * ============================================================================
 *
 * The attachment grounding digest is APP-GENERATED EVIDENCE for the LLM step
 * (the documented `<user_attachment>`/`<user_folder>` markup
 * ChatAttachmentCoordinator appends to the LLM-side prompt). The ONE
 * classifier strips it before the heuristics: the TASK CONTRACT classifies
 * the USER'S clean request only — the digest still reaches the LLM user
 * message verbatim (it lives in rawPrompt), but its newlines/size must never
 * reclassify the request.
 *
 * The regression this pins: the digest's newlines (and its size for large
 * attachments — up to 24k chars) promoted a short "لخص الملف المرفق" to the
 * COMPLEX contract, whose REASONING requirement the strict capability gate
 * enforced against LLM resources that do not declare REASONING (admission
 * is an ALL-gate) — the send ended with "لا يوجد مورد LLM متاح" and NO LLM
 * request at all (StudioGroundingScopePinningTest P5; its end-to-end
 * assertion — the request's last message carries the pinned project's
 * attachment content — proves the digest still reaches the LLM).
 */
class GroundingEvidenceSeparationTest {

    private val resolver = TaskContractResolver()

    private val digest = """
        <user_attachment name="ملاحظات.txt" type="text/plain" size_bytes="36" truncated="false">
        محتوى ملف الاختبار للتأريض المثبت — سطر أول
        محتوى ملف الاختبار للتأريض المثبت — سطر ثانٍ
        محتوى ملف الاختبار للتأريض المثبت — سطر ثالث
        </user_attachment>
    """.trimIndent().repeat(10) // deliberately LARGE and multi-line

    @Test
    fun `a short request carrying a large evidence digest classifies as its clean self`() {
        val digestLaden = "لخص الملف المرفق\n\n$digest"
        // Without the stripping this prompt is multi-line and >400 chars —
        // the complexity heuristic would fire and the COMPLEX contract
        // (REASONING required) would gate the LLM resource out.
        assertEquals(
            "the digest must never reclassify the user's clean conversational request",
            TaskIntentCategory.CHAT,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = digestLaden)
        )
        assertEquals(
            "quick-chat mode keeps the generation-only contract for the clean request",
            TaskIntentCategory.QUICK_CHAT,
            resolver.classify(chatMode = "QUICK_CHAT", agent = null, rawPrompt = digestLaden)
        )
    }

    @Test
    fun `an actionable request carrying an evidence digest keeps its actionable contract`() {
        // The user's request is imperative coding — the digest (folder form
        // too) must not dilute it, and a bound coder agent must not override
        // it (intent first).
        val withAttachmentDigest = "أصلح الاختبارات الفاشلة\n\n$digest"
        assertEquals(
            TaskIntentCategory.CODING_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = withAttachmentDigest)
        )
        assertEquals(
            TaskIntentCategory.CODING_TASK,
            resolver.classify(chatMode = "QUICK_CHAT", agent = null, rawPrompt = withAttachmentDigest)
        )

        val withFolderDigest = "عدّل ملف SettingsViewModel\n\n<user_folder name=\"src\" files_read=\"3\" files_total=\"5\"/>\nSome file content\n<user_folder_file path=\"a.kt\"/>More content"
        assertEquals(
            "a folder digest must never turn a file request into something else",
            TaskIntentCategory.FILE_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = withFolderDigest)
        )
    }

    @Test
    fun `an evidence digest never makes an explanation request an execution`() {
        val explainWithDigest = "اشرح لي معنى Dependency Injection\n\n$digest"
        assertEquals(
            TaskIntentCategory.CHAT,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = explainWithDigest)
        )
        assertEquals(
            TaskIntentCategory.QUICK_CHAT,
            resolver.classify(chatMode = "QUICK_CHAT", agent = null, rawPrompt = explainWithDigest)
        )
    }
}
