package com.example.rctevd

import com.example.application.decision.TaskContractResolver
import com.example.domain.core.task.TaskIntentCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ============================================================================
 * RCTEVD المرحلة الثانية (§11.3) — مصفوفة تصنيف النية
 * ============================================================================
 *
 * The ONE unified classifier's matrix — short imperative requests are
 * EXECUTION tasks (never CHAT merely for being short), explanation requests
 * are CONVERSATION (never execution), and QUICK_CHAT never bypasses the
 * requirements of an actionable task.
 */
class TaskContractResolverMatrixTest {

    private val resolver = TaskContractResolver()

    // ------------------------------------------------------------------
    // §11.3 phrase matrix — Arabic and English, short and long
    // ------------------------------------------------------------------

    @Test
    fun `explanation requests are conversation - never coding execution`() {
        assertEquals(
            TaskIntentCategory.CHAT,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "اشرح لي معنى Dependency Injection")
        )
        assertEquals(
            TaskIntentCategory.CHAT,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "what is dependency injection?")
        )
    }

    @Test
    fun `short imperative coding requests are coding tasks - never chat`() {
        assertEquals(
            TaskIntentCategory.CODING_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "أنشئ شاشة إعدادات")
        )
        assertEquals(
            TaskIntentCategory.CODING_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "Build a settings screen")
        )
    }

    @Test
    fun `single-file edit requests are file tasks`() {
        assertEquals(
            TaskIntentCategory.FILE_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "عدّل ملف SettingsViewModel")
        )
        assertEquals(
            TaskIntentCategory.FILE_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "edit file notes.txt and add a line")
        )
    }

    @Test
    fun `project inspection and repair requests are coding tasks`() {
        assertEquals(
            TaskIntentCategory.CODING_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "افحص المشروع وحدد مشكلات البناء")
        )
        assertEquals(
            TaskIntentCategory.CODING_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "أصلح الاختبارات الفاشلة")
        )
        assertEquals(
            TaskIntentCategory.CODING_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "Review this project architecture")
        )
        assertEquals(
            TaskIntentCategory.CODING_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "Run the tests and fix failures")
        )
    }

    // ------------------------------------------------------------------
    // QUICK_CHAT (rule 6) — no requirement bypass for actionable requests
    // ------------------------------------------------------------------

    @Test
    fun `QUICK_CHAT keeps conversational prompts generation-only`() {
        assertEquals(
            TaskIntentCategory.QUICK_CHAT,
            resolver.classify(chatMode = "QUICK_CHAT", agent = null, rawPrompt = "مرحبا، كيف حالك؟")
        )
        assertEquals(
            TaskIntentCategory.QUICK_CHAT,
            resolver.classify(chatMode = "QUICK_CHAT", agent = null, rawPrompt = "hello, how are you?")
        )
    }

    @Test
    fun `QUICK_CHAT does not bypass the requirements of a coding task`() {
        assertEquals(
            "a coding request in quick-chat mode keeps its CODING contract",
            TaskIntentCategory.CODING_TASK,
            resolver.classify(chatMode = "QUICK_CHAT", agent = null, rawPrompt = "أنشئ شاشة إعدادات")
        )
        assertEquals(
            TaskIntentCategory.CODING_TASK,
            resolver.classify(chatMode = "QUICK_CHAT", agent = null, rawPrompt = "Build a settings screen")
        )
        assertEquals(
            TaskIntentCategory.FILE_TASK,
            resolver.classify(chatMode = "QUICK_CHAT", agent = null, rawPrompt = "عدّل ملف SettingsViewModel")
        )
    }

    // ------------------------------------------------------------------
    // Workflow steps & conversational defaults (preserved behavior)
    // ------------------------------------------------------------------

    @Test
    fun `workflow steps bind the workflow contract`() {
        assertEquals(
            TaskIntentCategory.WORKFLOW_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "anything", isWorkflowStep = true)
        )
    }

    @Test
    fun `plain conversational prompts stay chat`() {
        assertEquals(
            TaskIntentCategory.CHAT,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "hello, how are you?")
        )
    }

    // ------------------------------------------------------------------
    // Rule 8 — the classification source is preserved on the contract
    // ------------------------------------------------------------------

    @Test
    fun `resolve carries the classification provenance on the contract`() {
        val coding = resolver.resolve(
            chatMode = "AGENT",
            agent = null,
            rawPrompt = "Build a settings screen"
        )
        assertEquals(TaskIntentCategory.CODING_TASK, coding.category)
        assertTrue(
            "the contract rationale must carry the classification source",
            coding.rationale.contains("مصدر التصنيف")
        )
        assertTrue(
            "the coding contract requires the engineering capabilities",
            coding.requiredCapabilities.contains(com.example.domain.core.capability.CapabilityType.CODE_ENGINEERING)
        )

        val quick = resolver.resolve(
            chatMode = "QUICK_CHAT",
            agent = null,
            rawPrompt = "مرحبا، كيف حالك؟"
        )
        assertEquals(TaskIntentCategory.QUICK_CHAT, quick.category)
        assertTrue(quick.rationale.contains("مصدر التصنيف"))
    }
}
