package com.example.application.decision

import com.example.domain.core.agent.AgentDefinition
import com.example.domain.core.decision.DecisionActionType
import com.example.domain.core.task.TaskContract
import com.example.domain.core.task.TaskIntentCategory
import com.example.domain.core.task.TaskContracts

/**
 * ============================================================================
 * REPAIR ORDER §3B — INTENT → TASK CONTRACT RESOLUTION
 * ============================================================================
 * Resolves the task intent category from the execution mode, agent binding
 * and prompt, producing the TaskContract that CONSTRAINS the action space
 * BEFORE the decision engine ranks anything.
 *
 * RCTEVD §5 (المرحلة الثانية — توحيد فهم المهمة): this is now the ONE
 * prompt classifier in the codebase. The rules:
 *  1. A short imperative request ("Build a settings screen" /
 *     "أنشئ شاشة إعدادات") is a CODING task — never CHAT merely for being
 *     short (length is the LAST heuristic, not the first).
 *  2. An explanation request ("اشرح لي …" / "explain …") is conversation —
 *     never a coding EXECUTION task (rule 4: شرح ≠ تنفيذ).
 *  3. QUICK_CHAT is generation-only for CONVERSATIONAL prompts, but must NOT
 *     bypass the requirements of an actionable task (rule 6): an imperative
 *     coding/file/search request keeps its own contract even in quick-chat
 *     mode — the mode may constrain the UX, never the task's requirements.
 *  4. The classification source is preserved on the contract's rationale
 *     (rule 8: مصدر القرار) so a classification is always explainable.
 *  5. Single-file edit requests are FILE_TASK; multi-artifact engineering
 *     requests are CODING/COMPLEX tasks (rule 5).
 */
class TaskContractResolver {

    /**
     * @param chatMode the user-facing execution mode (QUICK_CHAT vs AGENT).
     * @param agent the resolved agent definition (capability binding).
     * @param rawPrompt the task prompt (semantic hints).
     * @param isWorkflowStep true when running inside an orchestrated workflow.
     */
    fun resolve(
        chatMode: String?,
        agent: AgentDefinition?,
        rawPrompt: String,
        isWorkflowStep: Boolean = false
    ): TaskContract {
        val category = classify(chatMode, agent, rawPrompt, isWorkflowStep)
        val contract = TaskContracts.forCategory(category)
        // RCTEVD §5 rule 8 — the classification SOURCE rides the contract so
        // every downstream consumer can explain WHY the task was classified.
        return contract.copy(
            rationale = contract.rationale + " [مصدر التصنيف: ${provenance(chatMode, agent, category)}]"
        )
    }

    fun classify(
        chatMode: String?,
        agent: AgentDefinition?,
        rawPrompt: String,
        isWorkflowStep: Boolean = false
    ): TaskIntentCategory {
        // Workflow steps are contract-bound to the orchestrated plan space.
        if (isWorkflowStep) return TaskIntentCategory.WORKFLOW_TASK

        // RCTEVD §5 rule 6 — Quick Chat is generation-only for CONVERSATIONAL
        // prompts, but must NOT bypass the requirements of an actionable task:
        // an imperative coding/file/search request keeps its own contract
        // even in QUICK_CHAT mode. Only genuinely conversational prompts
        // (CHAT / GENERAL_TASK) take the generation-only quick-chat contract.
        if (chatMode.equals("QUICK_CHAT", ignoreCase = true)) {
            val byPrompt = classifyByPrompt(rawPrompt, agent)
            return if (byPrompt == TaskIntentCategory.CHAT || byPrompt == TaskIntentCategory.GENERAL_TASK) {
                TaskIntentCategory.QUICK_CHAT
            } else {
                byPrompt
            }
        }

        return classifyByPrompt(rawPrompt, agent)
    }

    /**
     * The ONE prompt classifier (RCTEVD §5 — a single source of truth; the
     * decision layer's Tier-4 requirement resolution delegates here and can
     * no longer contradict the contract).
     */
    private fun classifyByPrompt(rawPrompt: String, agent: AgentDefinition?): TaskIntentCategory {
        val prompt = rawPrompt.trim()

        // Coding agents bind coding contracts (capability binding first).
        val agentId = agent?.identity?.id?.value?.lowercase()
        if (agentId != null) {
            if (agentId.contains("coder") || agentId.contains("craftsman")) {
                return TaskIntentCategory.CODING_TASK
            }
            if (agentId.contains("researcher")) {
                return TaskIntentCategory.SEARCH_TASK
            }
        }

        // RCTEVD §5 rule 4 — a request to EXPLAIN is conversation, never an
        // execution request. Checked BEFORE the coding heuristics so
        // "اشرح لي الكود" / "explain this function" is never classified as a
        // coding EXECUTION task — unless the prompt also carries an imperative
        // verb that makes it genuinely actionable.
        if (looksLikeExplanation(prompt) && !looksLikeImperativeExecution(prompt)) {
            return TaskIntentCategory.CHAT
        }

        return when {
            looksLikeFileTask(prompt) -> TaskIntentCategory.FILE_TASK
            looksLikeSearchTask(prompt) -> TaskIntentCategory.SEARCH_TASK
            looksLikeKnowledgeTask(prompt) -> TaskIntentCategory.KNOWLEDGE_TASK
            looksLikeCodingTask(prompt) -> TaskIntentCategory.CODING_TASK
            looksLikeComplexTask(prompt, agent) -> TaskIntentCategory.COMPLEX_TASK
            looksLikeChat(prompt) -> TaskIntentCategory.CHAT
            else -> TaskIntentCategory.GENERAL_TASK
        }
    }

    // ------------------------------------------------------------------
    // Heuristics (transparent, keyword-based — documented as such; the
    // contract remains the semantic authority regardless of heuristics).
    // RCTEVD §5: imperative execution verbs and build/test phrases are
    // matched BEFORE any length-based chat heuristic.
    // ------------------------------------------------------------------

    /** Rule 4 — explanation requests (شرح، لا تنفيذ). */
    private fun looksLikeExplanation(prompt: String): Boolean {
        val lower = prompt.lowercase()
        return explanationPatterns.any { lower.startsWith(it) } ||
            explanationPhrases.any { lower.contains(it) }
    }

    /** Rule 4 — an imperative execution verb makes the prompt actionable. */
    private fun looksLikeImperativeExecution(prompt: String): Boolean {
        val lower = prompt.lowercase()
        return imperativeVerbs.any { lower.contains(it) }
    }

    private fun looksLikeChat(prompt: String): Boolean {
        // RCTEVD §5 rule 2 — length is the LAST heuristic, never the first:
        // by the time this runs, every specific category (file/search/
        // knowledge/coding/complex) has already had its say.
        if (prompt.length <= 120 && !prompt.contains('\n')) return true
        return chatStarters.any { prompt.startsWith(it, ignoreCase = true) }
    }

    private fun looksLikeFileTask(prompt: String): Boolean =
        fileKeywords.any { prompt.contains(it, ignoreCase = true) }

    private fun looksLikeSearchTask(prompt: String): Boolean =
        searchKeywords.any { prompt.contains(it, ignoreCase = true) }

    private fun looksLikeKnowledgeTask(prompt: String): Boolean =
        knowledgeKeywords.any { prompt.contains(it, ignoreCase = true) }

    private fun looksLikeCodingTask(prompt: String): Boolean =
        codingKeywords.any { prompt.contains(it, ignoreCase = true) }

    private fun looksLikeComplexTask(prompt: String, agent: AgentDefinition?): Boolean {
        val multiStep = prompt.contains('\n') || prompt.length > 400 ||
                planKeywords.any { prompt.contains(it, ignoreCase = true) }
        val complexAgent = agent?.identity?.id?.value?.lowercase()?.let {
            it.contains("architect") || it.contains("orchestrator")
        } ?: false
        return multiStep || complexAgent
    }

    /** RCTEVD §5 rule 8 — the decision source, preserved on the contract. */
    private fun provenance(
        chatMode: String?,
        agent: AgentDefinition?,
        category: TaskIntentCategory
    ): String = when {
        agent?.identity?.id?.value?.lowercase()?.let {
            it.contains("coder") || it.contains("craftsman") || it.contains("researcher")
        } == true -> "ربط الوكيل (${agent.identity.id.value}) ← $category"
        chatMode.equals("QUICK_CHAT", ignoreCase = true) ->
            "وضع المحادثة السريعة + تحليل الطلب ← $category (طلب غير محادثاتي يحتفظ بعقده)"
        else -> "تحليل الطلب (كلمات مفتاحية معلنة — أنماط أمرة قبل حد الطول) ← $category"
    }

    private companion object {
        val chatStarters = listOf(
            "مرحبا", "السلام", "أهلا", "قل لي", "ما رأيك",
            "hi", "hello", "hey", "tell me", "what do you think", "chat"
        )

        /**
         * Rule 4 — explanation OPENERS/phrases (checked before the coding
         * heuristics, and overridden by an imperative execution verb).
         */
        val explanationPatterns = listOf(
            "اشرح", "وضّح", "وضح", "عرّف", "عرّف لي", "لماذا", "ما هو", "ما هي",
            "ما معنى", "ما الفرق", "كيف يعمل", "كيف تعمل",
            "explain", "what is", "what are", "what's", "how does", "how do",
            "why ", "describe", "tell me about", "what do you think"
        )
        val explanationPhrases = listOf(
            "الفرق بين", "difference between", "meaning of", "معنى "
        )
        /** Rule 4 — imperative execution verbs make the prompt actionable. */
        val imperativeVerbs = listOf(
            "أنشئ", "انشئ", "ابنِ", "ابن", "عدّل", "عدل", "حرّر", "حرر", "اكتب",
            "أضف", "اضف", "احذف", "احفظ", "أصلح", "اصلح", "صحّح", "صحح",
            "اختبر", "شغّل", "شغل", "نفّذ", "نفذ", "افحص", "راجع", "دقّق", "دقق",
            "build", "create", "write", "implement", "fix", "run ", "run the",
            "add ", "add a", "add the", "delete", "remove", "modify", "edit",
            "refactor", "compile", "execute", "generate", "review", "inspect",
            "check", "audit", "test "
        )

        val fileKeywords = listOf(
            "أنشئ ملف", "اكتب ملف", "احفظ الملف", "اقرأ الملف", "احذف الملف", "أنشئ مجلد", "المجلد",
            "عدّل ملف", "عدل ملف", "حرّر ملف", "حرر ملف", "حدّث ملف", "حدث ملف",
            "create file", "write file", "save file", "read file", "delete file", "create folder", "the folder",
            "edit file", "edit the file", "modify file", "update file", "change file", "rename file"
        )
        val searchKeywords = listOf(
            "ابحث", "بحث عن", "ابحث لي", "ما هي أخبار", "المعلومات الحديثة", "مصادر", "ويب",
            "search for", "look up", "find information", "latest news", "sources", "research", "internet"
        )
        val knowledgeKeywords = listOf(
            "أضف إلى المعرفة", "فهرس", "قاعدة المعرفة", "الوثائق", "الذاكرة", "rag", "memory",
            "add to knowledge", "index this", "knowledge base", "ingest", "remember this"
        )
        val codingKeywords = listOf(
            "كود", "برمج", "دالة", "صنف", "خطأ برمجي", "حرر الكود", "اختبر", " compilation",
            // RCTEVD §5 rule 1 — imperative engineering phrases (العربية):
            "أنشئ شاشة", "أنشئ واجهة", "أنشئ ميزة", "أضف ميزة", "أضف شاشة", "شاشة إعدادات",
            "واجهة إعدادات", "أصلح", "صحّح", "شغّل الاختبارات", "افحص المشروع",
            "حدد مشكلات", "مشكلات البناء", "بناء المشروع", "راجع المشروع", "راجع المعمارية",
            // RCTEVD §5 rule 1 — imperative engineering phrases (English):
            "build a", "build the", "implement", "create a screen", "create the screen",
            "settings screen", "add a screen", "add the screen", "fix the", "fix failing",
            "fix failures", "fix the tests", "run the tests", "run tests", "run the test",
            "code review", "review this", "review the project", "review the architecture",
            "unit test", "code", "function", "class", "debug", "refactor", "compile"
        )
        val planKeywords = listOf(
            "خطط", "خطة", "قسّم المهمة", "عدة خطوات", "سير عمل",
            "plan", "steps", "workflow", "break down", "multi-step", "roadmap"
        )
    }
}

/**
 * Action types that require the agent to declare TOOL_EXECUTION capability.
 *
 * CLOSURE P1-2 (audit §5 item 5): the canonical home is now
 * [com.example.domain.core.decision.StandardActionSpace.TOOL_FAMILY_ACTIONS]
 * (consolidated with the other admissibility family sets); this top-level
 * val remains as a compatibility re-export so existing references keep
 * compiling against one shared definition.
 */
val TOOL_FAMILY_ACTIONS: Set<DecisionActionType>
    get() = com.example.domain.core.decision.StandardActionSpace.TOOL_FAMILY_ACTIONS
