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
 *
 * RCTEVD corrective round (§4.1/§4.2/§4.3):
 *  - intent FIRST — the agent's specialization never overrides the user's
 *    explicit intent (it only refines genuinely ambiguous requests);
 *  - an explanation-framed question about NEWS/CURRENT EVENTS is an
 *    information (SEARCH) request, never CHAT — while a mere "news" word in
 *    an imperative context is NOT a search request;
 *  - composite explain+act requests keep their execution part;
 *  - QUICK_CHAT keeps every actionable request's contract (coding/file/
 *    search) while staying generation-only for conversation.
 */
class TaskContractResolverMatrixTest {

    private val resolver = TaskContractResolver()

    private fun agent(id: String): com.example.domain.core.agent.AgentDefinition =
        com.example.domain.core.agent.AgentDefinition(
            identity = com.example.domain.core.agent.AgentIdentity(
                id = com.example.domain.core.agent.AgentId(id),
                name = id,
                role = com.example.domain.core.agent.AgentRole.GENERAL_ASSISTANT,
                description = "matrix test agent",
                systemPrompt = "test"
            ),
            allowedCapabilities = setOf(
                com.example.domain.core.capability.CapabilityType.LLM_GENERATION,
                com.example.domain.core.capability.CapabilityType.TOOL_EXECUTION
            ),
            budget = com.example.domain.core.agent.AgentBudget()
        )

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
    // RCTEVD corrective round §4.2 — explanation vs SEARCH conflict:
    // an explanation-framed question about NEWS/current events is an
    // INFORMATION request (SEARCH_TASK), never CHAT; a pure explanation is
    // CHAT; and the news rule never leaks into imperative contexts.
    // ------------------------------------------------------------------

    @Test
    fun `explanation-framed news questions are search tasks - never chat`() {
        assertEquals(
            TaskIntentCategory.SEARCH_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "ما هي أخبار السودان؟")
        )
        assertEquals(
            TaskIntentCategory.SEARCH_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "ما هي أخبار الذكاء الاصطناعي اليوم؟")
        )
        assertEquals(
            TaskIntentCategory.SEARCH_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "What is the latest news?")
        )
    }

    @Test
    fun `pure explanation questions stay chat - including with agents bound`() {
        assertEquals(
            TaskIntentCategory.CHAT,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "What is dependency injection?")
        )
        assertEquals(
            TaskIntentCategory.CHAT,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "اشرح لي معنى Dependency Injection")
        )
        assertEquals(
            TaskIntentCategory.CHAT,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "Explain how Kotlin coroutines work")
        )
    }

    @Test
    fun `imperative search requests are search tasks`() {
        assertEquals(
            TaskIntentCategory.SEARCH_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "ابحث عن أفضل مصادر تعلم Kotlin")
        )
        assertEquals(
            TaskIntentCategory.SEARCH_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "Search for the latest Kotlin release notes")
        )
    }

    @Test
    fun `a mere news word in an imperative context is NOT a search request`() {
        // The news rule lives ONLY inside the explanation frame — imperative
        // requests mentioning "news" keep their own intent.
        assertEquals(
            TaskIntentCategory.CODING_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "أنشئ شاشة عرض الأخبار")
        )
        assertEquals(
            TaskIntentCategory.CODING_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "Build a news reader screen")
        )
    }

    // ------------------------------------------------------------------
    // RCTEVD corrective round §4.1 — the user's intent outranks the agent's
    // specialization: a coder asked to EXPLAIN gets CHAT; a researcher asked
    // to EXPLAIN gets CHAT; a coder asked to edit a FILE gets FILE_TASK.
    // ------------------------------------------------------------------

    @Test
    fun `coder agent cannot override an explanation request`() {
        assertEquals(
            TaskIntentCategory.CHAT,
            resolver.classify(chatMode = "AGENT", agent = agent("agent_coder"), rawPrompt = "اشرح لي Dependency Injection")
        )
    }

    @Test
    fun `researcher agent cannot override an explanation request`() {
        assertEquals(
            TaskIntentCategory.CHAT,
            resolver.classify(chatMode = "AGENT", agent = agent("agent_researcher"), rawPrompt = "اشرح لي الفرق بين REST وGraphQL")
        )
    }

    @Test
    fun `coder agent keeps a genuine coding request coding`() {
        assertEquals(
            TaskIntentCategory.CODING_TASK,
            resolver.classify(chatMode = "AGENT", agent = agent("agent_coder"), rawPrompt = "أنشئ شاشة إعدادات")
        )
    }

    @Test
    fun `researcher agent keeps a genuine search request search`() {
        assertEquals(
            TaskIntentCategory.SEARCH_TASK,
            resolver.classify(chatMode = "AGENT", agent = agent("agent_researcher"), rawPrompt = "ابحث عن أحدث إصدارات Kotlin")
        )
    }

    @Test
    fun `coder agent cannot override a file edit request into coding`() {
        assertEquals(
            TaskIntentCategory.FILE_TASK,
            resolver.classify(chatMode = "AGENT", agent = agent("agent_coder"), rawPrompt = "عدّل ملف SettingsViewModel")
        )
    }

    @Test
    fun `the agent specialization only refines genuinely ambiguous requests`() {
        // A keyword-less prompt LONGER than the chat length heuristic (>120
        // chars, no intent keyword, no chat starter) is genuinely ambiguous:
        // the specialist's reading is the honest tiebreaker (documented in
        // the provenance). Short keyword-less prompts stay ordinary CHAT —
        // length remains the LAST heuristic and the tiebreaker never runs
        // for it (the explicit CHAT category already returned).
        val ambiguous = "أرجو منك المساعدة في هذا الأمر المحدد الذي يشغلني منذ فترة طويلة جداً " +
            "لأنني لم أجد حلاً واضحاً حتى الآن على الرغم من المحاولات المتعددة السابقة الفاشلة"
        assertTrue("test fixture: the ambiguous prompt must exceed the length heuristic", ambiguous.length > 120)
        assertEquals(
            TaskIntentCategory.CODING_TASK,
            resolver.classify(chatMode = "AGENT", agent = agent("agent_coder"), rawPrompt = ambiguous)
        )
        assertEquals(
            TaskIntentCategory.SEARCH_TASK,
            resolver.classify(chatMode = "AGENT", agent = agent("agent_researcher"), rawPrompt = ambiguous)
        )
        // And without an agent the same prompt stays generic.
        assertEquals(
            TaskIntentCategory.GENERAL_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = ambiguous)
        )
        // A SHORT keyword-less prompt stays ordinary CHAT for every agent —
        // the tiebreaker never overrides the length heuristic's CHAT.
        assertEquals(
            TaskIntentCategory.CHAT,
            resolver.classify(chatMode = "AGENT", agent = agent("agent_coder"), rawPrompt = "ساعدني في هذا الأمر")
        )
    }

    // ------------------------------------------------------------------
    // RCTEVD corrective round §4.2 — composite requests: an explain+act
    // request keeps its execution part (the imperative verb wins over the
    // explanation frame; the explain part never drops the act part).
    // ------------------------------------------------------------------

    @Test
    fun `composite explain-then-fix request keeps its execution part`() {
        // Resolution rule (documented in classifyByPrompt): an imperative
        // execution verb present → the explanation frame is bypassed and the
        // specific category is resolved by the action chain (file > search >
        // knowledge > coding > complex) — the explain part never removes the
        // act part.
        assertEquals(
            TaskIntentCategory.CODING_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "اشرح لي الاختبار ثم أصلح الاختبار الفاشل")
        )
        assertEquals(
            TaskIntentCategory.CODING_TASK,
            resolver.classify(chatMode = "AGENT", agent = agent("agent_researcher"), rawPrompt = "اشرح لي الاختبار ثم أصلح الاختبار الفاشل")
        )
    }

    @Test
    fun `composite explain-then-edit-file request keeps its file part`() {
        assertEquals(
            TaskIntentCategory.FILE_TASK,
            resolver.classify(chatMode = "AGENT", agent = null, rawPrompt = "اشرح لي البنية ثم عدّل ملف SettingsViewModel")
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
    // RCTEVD corrective round §4.3 — QUICK_CHAT mode never bypasses an
    // actionable request's requirements, and never converts an explanation
    // into an execution.
    // ------------------------------------------------------------------

    @Test
    fun `QUICK_CHAT keeps an explanation request generation-only - never an execution`() {
        assertEquals(
            TaskIntentCategory.QUICK_CHAT,
            resolver.classify(chatMode = "QUICK_CHAT", agent = null, rawPrompt = "اشرح لي معنى Dependency Injection")
        )
        assertEquals(
            TaskIntentCategory.QUICK_CHAT,
            resolver.classify(chatMode = "QUICK_CHAT", agent = agent("agent_coder"), rawPrompt = "اشرح لي Dependency Injection")
        )
    }

    @Test
    fun `QUICK_CHAT keeps a coding request's CODING contract`() {
        assertEquals(
            TaskIntentCategory.CODING_TASK,
            resolver.classify(chatMode = "QUICK_CHAT", agent = agent("agent_coder"), rawPrompt = "أنشئ شاشة إعدادات")
        )
    }

    @Test
    fun `QUICK_CHAT keeps a search request's SEARCH contract`() {
        assertEquals(
            TaskIntentCategory.SEARCH_TASK,
            resolver.classify(chatMode = "QUICK_CHAT", agent = null, rawPrompt = "ابحث عن أحدث إصدارات Kotlin")
        )
        assertEquals(
            TaskIntentCategory.SEARCH_TASK,
            resolver.classify(chatMode = "QUICK_CHAT", agent = null, rawPrompt = "ما هي أخبار السودان؟")
        )
    }

    @Test
    fun `QUICK_CHAT greeting stays QUICK_CHAT - even with a specialized agent`() {
        assertEquals(
            TaskIntentCategory.QUICK_CHAT,
            resolver.classify(chatMode = "QUICK_CHAT", agent = agent("agent_coder"), rawPrompt = "مرحبا، كيف حالك؟")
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
    // Rule 8 — the classification source is preserved on the contract,
    // CONSISTENT with the category and its requirements.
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

    @Test
    fun `the provenance is consistent with the resolved category - contract and capabilities`() {
        // News question → SEARCH_TASK, SEARCH capability required, news
        // provenance named.
        val news = resolver.resolve(
            chatMode = "AGENT",
            agent = null,
            rawPrompt = "ما هي أخبار السودان؟"
        )
        assertEquals(TaskIntentCategory.SEARCH_TASK, news.category)
        assertTrue(news.rationale.contains("مصدر التصنيف"))
        assertTrue(
            "the news provenance must be named on the contract",
            news.rationale.contains("مستجدات") || news.rationale.contains("أخبار")
        )
        assertTrue(
            "the search contract requires the SEARCH capability",
            news.requiredCapabilities.contains(com.example.domain.core.capability.CapabilityType.SEARCH)
        )

        // Agent tiebreaker (ambiguous request) → the provenance names the
        // agent's specialization as the source.
        val ambiguous = "أرجو منك المساعدة في هذا الأمر المحدد الذي يشغلني منذ فترة طويلة جداً " +
            "لأنني لم أجد حلاً واضحاً حتى الآن على الرغم من المحاولات المتعددة السابقة الفاشلة"
        val tiebreak = resolver.resolve(
            chatMode = "AGENT",
            agent = agent("agent_coder"),
            rawPrompt = ambiguous
        )
        assertEquals(TaskIntentCategory.CODING_TASK, tiebreak.category)
        assertTrue(tiebreak.rationale.contains("تخصص الوكيل"))
        assertTrue(
            "the agent-refined coding contract still requires the engineering capabilities",
            tiebreak.requiredCapabilities.contains(com.example.domain.core.capability.CapabilityType.CODE_ENGINEERING)
        )

        // Explanation request → CHAT contract, explanation provenance named.
        val explanation = resolver.resolve(
            chatMode = "AGENT",
            agent = agent("agent_coder"),
            rawPrompt = "اشرح لي معنى Dependency Injection"
        )
        assertEquals(TaskIntentCategory.CHAT, explanation.category)
        assertTrue(explanation.rationale.contains("طلب شرح"))
    }
}
