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
     * RCTEVD corrective round §4.4 — the classification and its SOURCE are
     * produced by ONE decision (a dedicated structure — the task permits
     * "بنية مخصصة إذا كان ذلك أنسب معمارياً"), so the category and its
     * provenance can never disagree (the previous implementation re-derived
     * the provenance with a second keyword pass that could diverge from the
     * classifier's actual path).
     */
    private data class PromptClassification(
        val category: TaskIntentCategory,
        val source: String
    )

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
        val classification = classifyWithSource(chatMode, agent, rawPrompt, isWorkflowStep)
        val contract = TaskContracts.forCategory(classification.category)
        // RCTEVD §5 rule 8 — the classification SOURCE rides the contract so
        // every downstream consumer can explain WHY the task was classified.
        return contract.copy(
            rationale = contract.rationale + " [مصدر التصنيف: ${classification.source}]"
        )
    }

    fun classify(
        chatMode: String?,
        agent: AgentDefinition?,
        rawPrompt: String,
        isWorkflowStep: Boolean = false
    ): TaskIntentCategory = classifyWithSource(chatMode, agent, rawPrompt, isWorkflowStep).category

    private fun classifyWithSource(
        chatMode: String?,
        agent: AgentDefinition?,
        rawPrompt: String,
        isWorkflowStep: Boolean = false
    ): PromptClassification {
        // Workflow steps are contract-bound to the orchestrated plan space.
        if (isWorkflowStep) {
            return PromptClassification(
                TaskIntentCategory.WORKFLOW_TASK,
                "خطوة داخل سير عمل منسّق ← عقد سير العمل"
            )
        }

        val byPrompt = classifyByPrompt(rawPrompt, agent)

        // RCTEVD §5 rule 6 — Quick Chat is generation-only for CONVERSATIONAL
        // prompts, but must NOT bypass the requirements of an actionable task:
        // an imperative coding/file/search request keeps its own contract
        // even in QUICK_CHAT mode. Only genuinely conversational prompts
        // (CHAT / GENERAL_TASK) take the generation-only quick-chat contract.
        if (chatMode.equals("QUICK_CHAT", ignoreCase = true)) {
            return if (byPrompt.category == TaskIntentCategory.CHAT ||
                byPrompt.category == TaskIntentCategory.GENERAL_TASK
            ) {
                PromptClassification(
                    TaskIntentCategory.QUICK_CHAT,
                    "وضع المحادثة السريعة + ${byPrompt.source} ← طلب محادثاتي (توليد فقط)"
                )
            } else {
                PromptClassification(
                    byPrompt.category,
                    "وضع المحادثة السريعة + ${byPrompt.source} ← طلب قابل للتنفيذ يحتفظ بعقده (لا تجاوز للمتطلبات)"
                )
            }
        }

        return byPrompt
    }

    /**
     * The ONE prompt classifier (RCTEVD §5 — a single source of truth; the
     * decision layer's Tier-4 requirement resolution delegates here and can
     * no longer contradict the contract).
     *
     * RCTEVD corrective round §4.1 — INTENT FIRST: the explicit intent in
     * the user's text classifies the request; the AGENT'S SPECIALIZATION is
     * only a tiebreaker for genuinely ambiguous prompts (it may refine an
     * otherwise-unclassifiable request, NEVER override an explicit intent:
     * a coder asked to EXPLAIN gets CHAT; a researcher asked to EXPLAIN gets
     * CHAT; a coder asked to edit a file gets FILE_TASK).
     *
     * Rule ordering (documented, deterministic):
     *  1. Explanation frame + news/recency subject (and NO imperative
     *     execution verb) → SEARCH_TASK — "ما هي أخبار السودان؟" /
     *     "What is the latest news?" are INFORMATION requests, not
     *     conversation. The news rule applies ONLY inside the explanation
     *     frame: a mere "news"/"search" word in an imperative context
     *     ("add news feature") is NOT a search request.
     *  2. An imperative EXECUTION verb present → the composite explain+act
     *     request keeps its execution part ("اشرح لي الاختبار ثم أصلح
     *     الاختبار الفاشل" → CODING_TASK); the specific category is then
     *     resolved by the when-chain below (file > search > knowledge >
     *     coding > complex).
     *  3. Pure explanation frame (no imperative verb, no news subject) →
     *     CHAT — explanation ≠ execution (rule 4).
     *  4. Non-imperative specific intents (file / search / knowledge /
     *     coding / complex), then the chat heuristics (length LAST).
     *  5. Ambiguous (no signal at all) → the agent specialization refines
     *     (coder → CODING_TASK, researcher → SEARCH_TASK); without an
     *     agent, GENERAL_TASK.
     */
    private fun classifyByPrompt(rawPrompt: String, agent: AgentDefinition?): PromptClassification {
        val prompt = stripAttachmentEvidence(rawPrompt).trim()

        // RCTEVD corrective round §4.2 — an explanation-framed question about
        // news / current events is an INFORMATION request → SEARCH_TASK,
        // never CHAT. Checked inside the explanation frame only (rule 1).
        if (looksLikeExplanation(prompt) && !looksLikeImperativeExecution(prompt) &&
            isNewsRecencyQuery(prompt)
        ) {
            return PromptClassification(
                TaskIntentCategory.SEARCH_TASK,
                "سؤال شرح عن مستجدات/أخبار ← طلب معلومات (مهمة بحث)، ليس محادثة"
            )
        }

        // RCTEVD §5 rule 4 — a request to EXPLAIN is conversation, never an
        // execution request — UNLESS the prompt also carries an imperative
        // verb that makes it genuinely actionable (composite requests keep
        // their execution part: "اشرح لي الاختبار ثم أصلح الاختبار الفاشل").
        if (looksLikeExplanation(prompt) && !looksLikeImperativeExecution(prompt)) {
            return PromptClassification(
                TaskIntentCategory.CHAT,
                "طلب شرح ← محادثة، لا تنفيذ"
            )
        }

        val byPrompt = when {
            looksLikeFileTask(prompt) -> TaskIntentCategory.FILE_TASK
            looksLikeSearchTask(prompt) -> TaskIntentCategory.SEARCH_TASK
            looksLikeKnowledgeTask(prompt) -> TaskIntentCategory.KNOWLEDGE_TASK
            looksLikeCodingTask(prompt) -> TaskIntentCategory.CODING_TASK
            looksLikeComplexTask(prompt, agent) -> TaskIntentCategory.COMPLEX_TASK
            looksLikeChat(prompt) -> TaskIntentCategory.CHAT
            else -> null // genuinely ambiguous — agent tiebreaker below
        }
        if (byPrompt != null) {
            return PromptClassification(
                byPrompt,
                "تحليل الطلب (كلمات مفتاحية معلنة — النية الصريحة أولاً، أنماط أمرة قبل حد الطول)"
            )
        }

        // RCTEVD corrective round §4.1 — the agent's specialization refines
        // ONLY an ambiguous request (no explicit intent signals above); it
        // can never override an explicit intent, because every explicit
        // category has already returned.
        val byAgent = agentSpecializationOf(agent)
        if (byAgent != null) {
            return PromptClassification(
                byAgent,
                "طلب غامض + تخصص الوكيل (${agent?.identity?.id?.value}) ← " +
                    "التخصص يعايِر الطلب الغامض فقط ولا يغيّر نية صريحة"
            )
        }
        return PromptClassification(
            TaskIntentCategory.GENERAL_TASK,
            "لا إشارة نية صريحة ولا تخصص وكيل ← مهمة عامة"
        )
    }

    // ------------------------------------------------------------------
    // Heuristics (transparent, keyword-based — documented as such; the
    // contract remains the semantic authority regardless of heuristics).
    // RCTEVD §5: imperative execution verbs and build/test phrases are
    // matched BEFORE any length-based chat heuristic.
    // ------------------------------------------------------------------

    /**
     * RCTEVD corrective round (P5 regression fix) — classify the USER'S
     * REQUEST: the app-generated attachment-evidence digest (the documented
     * `<user_attachment>`/`<user_folder>` markup ChatAttachmentCoordinator
     * appends to the LLM-side prompt) is EVIDENCE for the model step, never
     * intent. Everything from the FIRST evidence tag on is stripped before
     * the heuristics: the digest's newlines (and its size — up to 24k chars)
     * used to promote a short "لخص الملف المرفق" to the COMPLEX contract,
     * whose REASONING requirement the strict capability gate then enforced
     * against LLM resources that do not declare REASONING (the ALL-gate) —
     * the send ended with "لا يوجد مورد LLM متاح" and ZERO LLM calls
     * (StudioGroundingScopePinningTest P5). The digest still reaches the
     * LLM user message verbatim (it lives in rawPrompt); only the
     * CLASSIFICATION ignores it.
     */
    private fun stripAttachmentEvidence(rawPrompt: String): String {
        val firstEvidenceTag = evidenceMarkupStart.find(rawPrompt)?.range?.first
            ?: return rawPrompt
        return rawPrompt.substring(0, firstEvidenceTag)
    }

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

    /**
     * RCTEVD corrective round §4.2 — a NEWS/RECENCY subject inside an
     * explanation-framed question ("ما هي أخبار…؟" / "What is the latest
     * news?") is an information request, not conversation. Deliberately
     * NARROW: it is only consulted inside the explanation frame (see
     * [classifyByPrompt]) — the mere presence of "news"/"search" in an
     * imperative context ("add news feature", "write a news summary") is
     * NOT a search request.
     */
    private fun isNewsRecencyQuery(prompt: String): Boolean {
        val lower = prompt.lowercase()
        return newsRecencyPhrases.any { lower.contains(it) }
    }

    /**
     * RCTEVD corrective round §4.1 — the agent specialization TIEBREAKER:
     * applies only to genuinely ambiguous prompts (no explicit intent
     * signal matched). The agent's specialty refines what the request would
     * benefit from; it NEVER overrides an explicit user intent.
     */
    private fun agentSpecializationOf(agent: AgentDefinition?): TaskIntentCategory? {
        val agentId = agent?.identity?.id?.value?.lowercase() ?: return null
        return when {
            agentId.contains("architect") || agentId.contains("orchestrator") ->
                TaskIntentCategory.COMPLEX_TASK
            agentId.contains("coder") || agentId.contains("craftsman") ->
                TaskIntentCategory.CODING_TASK
            agentId.contains("researcher") -> TaskIntentCategory.SEARCH_TASK
            else -> null
        }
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

    /**
     * RCTEVD §5 rule 8 — the classification source is now produced by the
     * SAME decision that produces the category (see [classifyByPrompt] /
     * [PromptClassification]), so no separate provenance re-derivation
     * exists that could disagree with the classifier's actual path.
     */

    private companion object {
        /** RCTEVD corrective round — where the app-generated evidence digest starts. */
        val evidenceMarkupStart = Regex("""<user_attachment\b|<user_folder\b""")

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
        /**
         * RCTEVD corrective round §4.2 — news/recency subjects, consulted ONLY
         * inside the explanation frame: an explanation-framed question about
         * these subjects is an information (SEARCH) request, not a chat.
         * NOT a general search rule: an imperative prompt mentioning "news"
         * ("add news feature") never matches, because the news check runs
         * only in the explanation branch of [classifyByPrompt].
         */
        val newsRecencyPhrases = listOf(
            "أخبار", "النشرات", "آخر المستجدات", "المستجدات",
            "latest news", "the news", "today's news", "current news", "news today"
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
