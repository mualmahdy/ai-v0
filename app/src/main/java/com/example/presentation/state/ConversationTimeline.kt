package com.example.presentation.state

import com.example.domain.core.events.ExecutionEvent

/**
 * ============================================================================
 * ConversationTimeline — the CONVERSATION-FIRST presentation model (Chat
 * Workspace redesign, Task 1)
 * ============================================================================
 *
 * The Studio screen moved from "execution console with a transcript" to a
 * conversation-first Chat Workspace: the timeline of messages IS the core
 * surface, and the execution lifecycle is part of the message stream — not a
 * separate telemetry card stacked above it.
 *
 * This file owns three PURE presentation pieces (no ViewModel logic, no
 * Compose dependencies — all unit-testable on the JVM):
 *
 *  1. [ChatEntry] — the message-stream entries the timeline renders
 *     (user message / assistant result), projected from the DURABLE
 *     [StudioTurn] truth by StudioViewModel;
 *  2. [LiveExecutionState] + [ExecutionLifecycleProjection] — the honest
 *     lifecycle projection of the REAL [ExecutionEvent]s the governed kernel
 *     already emits (no invented stages);
 *  3. [ChatAutoScrollPolicy] — the follow/hold scrolling contract for a
 *     streaming conversation list.
 */
sealed interface ChatEntry {

    /** Stable identity for LazyColumn keys (unique within one screen life). */
    val id: String

    /**
     * One USER message. Appended to the timeline IMMEDIATELY when a send is
     * accepted (P0-C: the user's message never waits for the execution to
 *     * complete — it must not look like it vanished while the engine thinks).
     *
     * CHAT CAPABILITIES (Task 2 §5): a user message can carry ATTACHMENT
     * references (picked through SAF, imported through the real transfer
     * path, persisted with the durable turn — §16).
     */
    data class User(
        override val id: String,
        val text: String,
        val attachments: List<ChatEntryAttachment> = emptyList()
    ) : ChatEntry

    /**
     * One ASSISTANT result — the SINGLE display path of a finished (or
     * failed) execution's text (P0-D: the final answer appears exactly once;
     * the live-stream block is cleared when this entry lands).
     * The footer fields (tokens / duration / events) are the execution
     * summary the old standalone "LiveExecutionCard" used to duplicate.
     *
     * CHAT CAPABILITIES (Task 2 §11): when the execution used search, the
     * entry carries the REAL citation chains collected from the kernel's
     * ActionCompleted observations — rendered as a collapsible sources block.
     *
     * FRONTIER REASONING: [reasoning] carries the model's OWN streamed
     * thinking when the provider reported one — runtime-only (the durable
     * turn stores the answer; a restored session honestly shows no thinking).
     */
    data class Assistant(
        override val id: String,
        val text: String,
        /** The agent's display name (data). Blank ⇒ the display renders the
         * localized default assistant name (PHASE 3: the default follows the
         * display locale, real names never leave the data path). */
        val agentName: String,
        val agentRole: String,
        val isSuccessful: Boolean,
        val modelResourceId: String? = null,
        val tokensConsumed: Int = 0,
        val durationMs: Long = 0L,
        val eventCount: Int = 0,
        val isDegraded: Boolean = false,
        val sources: List<ChatSourceRef> = emptyList(),
        val artifacts: List<ChatArtifactRef> = emptyList(),
        val reasoning: String = ""
    ) : ChatEntry

    /**
     * CHAT CAPABILITIES (Task 2 §9–§12): one STRUCTURED capability result
     * block in the message stream — the outcome of a user-invoked tool,
     * skill, MCP tool, search-intelligence run, or knowledge retrieval. The
     * conversation stays a conversation (§15: visually distinct, never a
     * dashboard) — this is the block the user reads instead of raw
     * orchestration output.
     *
     * FUNCTIONAL CLOSURE (Phase 1 §22): the block's lifecycle starts as
     * PENDING ([isPending]) the moment the user runs the capability (the
     * sheet closes, the conversation keeps the trace), then resolves with
     * the real outcome. PENDING is runtime-only — only the RESOLVED outcome
     * is durable conversation history.
     */
    data class CapabilityResult(
        override val id: String,
        val kind: CapabilityKind,
        /** The concrete thing that ran (tool/skill/server name, or the query) —
         * PHASE 3: resource-keyed [UiText] (the durable columns store the
         * codec envelope — see UiTextCodec). */
        val title: UiText,
        /** One-line human outcome ("تم"، "فشل: …"، ...) — [UiText]. */
        val summary: UiText,
        /** Optional longer content (tool output, ranked results…) — markdown. */
        val detail: String? = null,
        val sources: List<ChatSourceRef> = emptyList(),
        val artifacts: List<ChatArtifactRef> = emptyList(),
        val isSuccessful: Boolean = true,
        val isDegraded: Boolean = false,
        val degradedMessage: String? = null,
        val timestampMs: Long = 0L,
        /** FUNCTIONAL CLOSURE (§22): true while the invocation is running. */
        val isPending: Boolean = false
    ) : ChatEntry

    /**
     * CHAT CAPABILITIES (Task 2 §13 — MANDATORY): the INLINE human-approval
     * block tied to the execution that needs consent. The approval itself is
     * the REAL HumanApprovalGate backend (the same authority the governance
     * screen uses); this entry only mirrors its state into the conversation
     * — with the real description, the requested action, and the decision
     * buttons while PENDING. No bypass: Approve/Reject go through the gate.
     */
    data class ApprovalBlock(
        override val id: String,
        val approvalId: String,
        val executionId: String,
        val toolName: String,
        val riskLevel: String,
        val description: String,
        /** PHASE 3: the requested action is resource-keyed [UiText] (the
         * durable title column stores the codec envelope). */
        val requestedAction: UiText,
        val justification: String,
        val state: ApprovalBlockState = ApprovalBlockState.PENDING
    ) : ChatEntry
}

/** The capability families a [ChatEntry.CapabilityResult] can come from. */
enum class CapabilityKind {
    TOOL,
    SKILL,
    MCP,
    SEARCH,
    KNOWLEDGE_RETRIEVAL
}

/** The user-facing lifecycle of one inline approval block. */
enum class ApprovalBlockState {
    PENDING,
    APPROVED,
    REJECTED,
    EXPIRED
}

/**
 * One attachment reference on a user message (the presentation twin of the
 * durable domain [com.example.domain.core.session.TurnAttachment] — kept
 * separate so presentation models never leak into persistence).
 */
data class ChatEntryAttachment(
    val id: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val storageUri: String,
    val artifactId: String? = null
)

/** One citation/source reference (search intelligence, knowledge retrieval). */
data class ChatSourceRef(
    val title: String,
    val url: String? = null,
    val providerId: String? = null,
    val confidenceScore: Float? = null
)

/** One artifact card reference rendered inside the conversation (§15). */
data class ChatArtifactRef(
    val artifactId: String,
    val name: String,
    val type: String,
    val mimeType: String,
    val sizeBytes: Long,
    val storageUri: String
)

/**
 * ARTIFACT CANVAS (§10): the ONE textual-preview read policy — a pure
 * function of the reference's own metadata, shared by the ViewModel (the
 * read decision) and the canvas (the honest "no preview path" message).
 * A single definition on purpose: the duplicated-markdown-parsers defect
 * (unified in the frontier series) started exactly as two "similar"
 * policies drifting apart. Binary/unknown artifacts stay explicitly
 * unpreviewed — never decoded, never represented as fabricated content
 * (honest degradation).
 */
fun ChatArtifactRef.isTextuallyPreviewable(): Boolean {
    val mime = mimeType.substringBefore(';').trim().lowercase()
    if (mime.startsWith("text/")) return true
    if (mime in setOf(
            "application/json", "application/xml", "application/javascript",
            "text/javascript", "application/x-yaml", "text/yaml"
        )
    ) return true
    val extension = name.substringAfterLast('.', "").lowercase()
    return extension in setOf(
        "md", "markdown", "txt", "csv", "json", "xml", "yaml", "yml",
        "js", "mjs", "ts", "tsx", "jsx", "kt", "kts", "java", "py", "go",
        "rs", "c", "h", "cpp", "hpp", "sql", "gradle", "toml", "properties"
    )
}

/**
 * ARTIFACT CANVAS (§10) + PHASE 3 (E — formatting migration): honest human
 * size for artifact cards now flows through the CENTRALIZED formatting layer
 * — `displayFileSize(bytes)` at the Compose sites (number + localized unit
 * from AppDisplayFormat). The old local Arabic-unit formatter was removed;
 * its boundary contract is pinned by Phase3FormatTest.
 */

/**
 * The user-facing execution lifecycle phases, projected STRICTLY from the
 * real [ExecutionEvent]s the governed kernel emits. Every phase below maps to
 * at least one real event type — nothing invented, no chain-of-thought.
 */
enum class ExecutionPhase {
    /** Accepted by the send, not yet observed by the kernel. */
    QUEUED,

    /** A CBR-MDP decision is being made / a replan happened. */
    PLANNING,

    /** The kernel started the task / is running actions or tools. */
    EXECUTING,

    /** The economic gate requires a human approval. */
    AWAITING_APPROVAL,

    /**
     * FRONTIER REASONING: the model is streaming its thinking tokens
     * (ReasoningChunk events) — a REAL provider-reported phase, distinct
     * from answer streaming.
     */
    THINKING,

    /** Answer tokens are streaming. */
    STREAMING,

    /** Terminal: the execution finished (collapsed into the assistant entry). */
    COMPLETED,

    /** Terminal: the execution failed (collapsed into the failed assistant entry). */
    FAILED,

    /** Terminal: cancelled by the user or system (kept as a visible strip). */
    CANCELLED
}

/**
 * UI POLISH §10: one REAL execution step in the live block's expandable
 * details — a short honest label (the action/tool/verdict the kernel
 * actually reported) + its timestamp. Steps are APPEND-ONLY facts from
 * the [ExecutionEvent] stream — never chain-of-thought, never invented.
 */
data class ExecutionStep(
    /** The step's label — PHASE 3: resource-keyed [UiText] (prefix + the
     * kernel's real content as the format argument). */
    val label: UiText,
    val timestampMs: Long
)

/**
 * The LIVE execution state attached to the user message that STARTED it
 * (FUNCTIONAL CLOSURE §8/§11: [originUserEntryId] anchors the block to its
 * originating user entry — the timeline renders it EXACTLY there instead
 * of always at the end, so capability results that land during/after the
 * execution keep their true chronology). Present from send until the
 * terminal event lands; a CANCELLED execution stays visible (with its
 * partial stream) until the next send/session action.
 */
data class LiveExecutionState(
    /** The ExecutionHost task key this block belongs to (internal guard). */
    val executionId: String,
    val phase: ExecutionPhase = ExecutionPhase.QUEUED,
    /** Short honest detail of the current step (tool name, verdict, reason) —
     * PHASE 3: [UiText] (raw domain strings verbatim; static labels keyed). */
    val phaseDetail: UiText? = null,
    val startedAtMs: Long = 0L,
    val actionCount: Int = 0,
    val toolCount: Int = 0,
    /** UI POLISH §10: the REAL step history for the expandable details. */
    val steps: List<ExecutionStep> = emptyList(),
    val isDegraded: Boolean = false,
    val degradedMessage: String? = null,
    /** FUNCTIONAL CLOSURE (§8/§11): the user entry this execution answers. */
    val originUserEntryId: String? = null
)

/**
 * PURE projection: real [ExecutionEvent] → [LiveExecutionState] updates.
 * Terminal COMPLETED/FAILED updates are returned as well (the ViewModel
 * decides to collapse the block into the assistant entry), so the whole
 * lifecycle contract is testable in isolation from coroutines.
 */
object ExecutionLifecycleProjection {

    /** The verdict of [ExecutionEvent.BudgetGateDecision] that awaits a human. */
    private const val APPROVAL_DECISION = "APPROVAL_REQUIRED"

    /** UI POLISH §10: the step-history cap (the LAST steps stay visible). */
    private const val STEP_HISTORY_LIMIT = 14

    /**
     * UI POLISH §10: appends one REAL step to the history (capped). A blank
     * CONTENT is dropped — a step the kernel did not actually describe is
     * noise, not a detail (the label never invents content).
     *
     * CHAT FINAL CLOSURE (§15): the step timestamp comes from the caller-
     * supplied [nowMs] (defaulting to the wall clock) so the projection is
     * DETERMINISTICALLY testable — a small, architecture-compatible seam,
     * not a refactor.
     *
     * PHASE 3 (D-16): the label is a resource-keyed [UiText] — the prefix
     * ("تم:"/"فشل:"/…) is a stable key and the kernel's real content rides
     * as the format argument; a prefix-only step (rate limit) is fully
     * static. Content from the kernel (tool names, reasons, summaries) is
     * domain data rendered verbatim.
     */
    private fun LiveExecutionState.withStep(
        prefixKey: String?,
        content: String?,
        nowMs: Long
    ): LiveExecutionState {
        val clean = content?.take(60)?.trim().orEmpty()
        val label: UiText = when {
            clean.isNotBlank() && prefixKey != null ->
                UiText.Res(prefixKey, listOf(clean))
            clean.isNotBlank() -> UiText.Raw(clean)
            // content==null (the explicit static step, e.g. the rate-limit
            // label) is the ONLY prefix-only shape; a BLANK content string is
            // dropped exactly as before — a step the kernel did not describe
            // is noise, not a detail.
            content == null && prefixKey != null -> UiText.Res(prefixKey)
            else -> return this
        }
        return copy(
            steps = (steps + ExecutionStep(label, nowMs))
                .takeLast(STEP_HISTORY_LIMIT)
        )
    }

    /**
     * Applies one event to [current]. ContentChunk text accumulation and
     * terminal collapse are the ViewModel's job — this projection only owns
     * the lifecycle shape.
     *
     * CHAT FINAL CLOSURE (§15): [nowMs] parameterizes the projection's clock
     * (default: the wall clock) — tests pass a fixed value for deterministic
     * step timestamps; production callers are unchanged.
     */
    fun apply(
        current: LiveExecutionState,
        event: ExecutionEvent,
        nowMs: Long = System.currentTimeMillis()
    ): LiveExecutionState {
        var next = current
        when (event) {
            is ExecutionEvent.Started -> next = current.copy(
                phase = ExecutionPhase.EXECUTING,
                phaseDetail = null
            )

            is ExecutionEvent.DecisionMade -> next = current.copy(
                phase = ExecutionPhase.PLANNING,
                phaseDetail = UiText.Raw(event.decision.chosenAction.type.displayName)
            ).withStep(prefixKey = null, content = event.decision.chosenAction.type.displayName, nowMs = nowMs)

            is ExecutionEvent.Replanned -> next = current.copy(
                phase = ExecutionPhase.PLANNING,
                phaseDetail = UiText.Raw(event.reason.take(48))
            ).withStep(prefixKey = "chat_tl_step_replanned", content = event.reason, nowMs = nowMs)

            is ExecutionEvent.ActionStarted -> next = current.copy(
                phase = ExecutionPhase.EXECUTING,
                // CHAT CAPABILITIES (Task 2 §14): the label comes from the
                // REAL decision action the kernel started ("استعلام شبكي
                // موثوق", "تنفيذ أداة برمجية مباشرة", "استرجاع المعرفة
                // والوثائق (RAG)"…) — actual events, no chain-of-thought.
                phaseDetail = UiText.Raw(event.action.type.displayName.take(48))
            ).withStep(prefixKey = null, content = event.action.type.displayName, nowMs = nowMs)

            is ExecutionEvent.ActionCompleted -> next = current.copy(
                phase = ExecutionPhase.EXECUTING,
                actionCount = current.actionCount + 1,
                phaseDetail = UiText.Raw(event.outputSummary.take(48))
            ).withStep(prefixKey = "chat_tl_step_done", content = event.outputSummary, nowMs = nowMs)

            is ExecutionEvent.ActionFailed -> next = current.copy(
                phase = ExecutionPhase.EXECUTING,
                actionCount = current.actionCount + 1,
                phaseDetail = UiText.Raw(event.errorDescription.take(48))
            ).withStep(prefixKey = "chat_tl_step_action_failed", content = event.errorDescription, nowMs = nowMs)

            is ExecutionEvent.ToolRequested -> next = current.copy(
                phase = ExecutionPhase.EXECUTING,
                toolCount = current.toolCount + 1,
                phaseDetail = UiText.Raw(event.toolName)
            ).withStep(prefixKey = "chat_tl_step_tool", content = event.toolName, nowMs = nowMs)

            is ExecutionEvent.ToolResult -> next = current.copy(
                phase = ExecutionPhase.EXECUTING,
                phaseDetail = UiText.Raw(event.toolName)
            ).withStep(prefixKey = "chat_tl_step_tool_result", content = event.toolName, nowMs = nowMs)

            is ExecutionEvent.ContentChunk -> next = current.copy(
                phase = ExecutionPhase.STREAMING,
                phaseDetail = null
            )

            // FRONTIER REASONING: thinking tokens are a real, distinct phase —
            // the model works BEFORE it answers. No step-history entry (the
            // thinking text gets its own collapsible surface in the live
            // block, never chain-of-thought soup in the steps list).
            is ExecutionEvent.ReasoningChunk -> next = current.copy(
                phase = ExecutionPhase.THINKING,
                phaseDetail = null
            )

            is ExecutionEvent.BudgetGateDecision ->
                next = if (event.decision == APPROVAL_DECISION) {
                    current.copy(phase = ExecutionPhase.AWAITING_APPROVAL, phaseDetail = null)
                } else {
                    current.copy(phaseDetail = UiText.Raw(event.decision))
                }

            is ExecutionEvent.RateLimitEncountered -> next = current.copy(
                phaseDetail = UiText.Res("chat_tl_rate_limit")
            ).withStep(prefixKey = "chat_tl_rate_limit", content = null, nowMs = nowMs)

            is ExecutionEvent.Degraded -> next = current.copy(
                isDegraded = true,
                degradedMessage = event.message
            ).withStep(prefixKey = "chat_tl_step_degraded", content = event.message, nowMs = nowMs)

            // D-11 ALIGNMENT: only a FATAL error is a failed phase. A
            // non-fatal error (the kernel's replan/retry verdict —
            // ExecutionService emits isFatal=false for step errors inside
            // the retry budget) keeps the CURRENT phase and lands as an
            // honest step: the run is still going, "فشل" would be a lie.
            is ExecutionEvent.Error -> next = if (event.isFatal) {
                current.copy(
                    phase = ExecutionPhase.FAILED,
                    phaseDetail = UiText.Raw(event.message.take(48))
                ).withStep(prefixKey = "chat_tl_step_failed", content = event.message, nowMs = nowMs)
            } else {
                current.withStep(prefixKey = "chat_tl_step_nonfatal", content = event.message, nowMs = nowMs)
            }

            is ExecutionEvent.Completed -> next = current.copy(
                phase = ExecutionPhase.COMPLETED
            )

            is ExecutionEvent.Cancelled -> next = current.copy(
                phase = ExecutionPhase.CANCELLED,
                phaseDetail = UiText.Raw(event.reason.take(48))
            )

            // Pure telemetry — deliberately NO lifecycle effect (the token
            // gauges own these numbers; the user never sees raw telemetry).
            is ExecutionEvent.UsageBudgetUpdate,
            is ExecutionEvent.CostRecorded,
            is ExecutionEvent.ObservationRecorded -> Unit
        }
        return next
    }
}

/**
 * PURE auto-scroll contract for a streaming conversation timeline (Task 1
 * §9): follow the conversation while the user is at the bottom; never yank a
 * reading user; expose an unread affordance; an explicit user send always
 * scrolls intentionally.
 */
object ChatAutoScrollPolicy {

    /**
     * TRUE when the list is considered "at the bottom": the last visible item
     * is within [threshold] positions of the end (or the list is empty).
     */
    fun isNearBottom(lastVisibleIndex: Int, totalItems: Int, threshold: Int = 2): Boolean {
        if (totalItems <= 0) return true
        return lastVisibleIndex >= totalItems - 1 - threshold
    }

    /**
     * EMERGENCY HOTFIX R2 (the unreachable buttons): the TALL-ITEM-aware
     * overload. Index proximity alone lies when the LAST item is taller than
     * the viewport — a big streamed table marks the list "at the bottom"
     * while the item's bottom edge (and the Copy/Regenerate/Retry actions
     * riding it) sit far below the fold, and every follow-scroll then
     * re-pinned the item's TOP, cancelling the user's drag mid-gesture
     * ("the buttons become untouchable"). Near-bottom now additionally
     * requires the last item's bottom EDGE to be inside the viewport.
     *
     * @param lastItemOffset the last item's [androidx.compose.foundation
     * .lazy.LazyListItemInfo.offset] (pass 0 when unknown).
     * @param lastItemSize the last item's size (pass 0 when unknown — the
     * edge check is skipped, degrading to the index-only verdict).
     * @param viewportEndOffset the layout's viewport end offset.
     */
    fun isNearBottom(
        lastVisibleIndex: Int,
        totalItems: Int,
        lastItemOffset: Int,
        lastItemSize: Int,
        viewportEndOffset: Int,
        threshold: Int = 2
    ): Boolean {
        if (totalItems <= 0) return true
        if (lastVisibleIndex < totalItems - 1 - threshold) return false
        if (lastVisibleIndex >= totalItems - 1 && lastItemSize > 0) {
            return lastItemOffset + lastItemSize <= viewportEndOffset
        }
        return true
    }

    /**
     * EMERGENCY HOTFIX R2: the scroll offset that pins the LAST item's BOTTOM
     * edge to the viewport's bottom — what "following the stream" honestly
     * means when the last item is taller than the viewport (its top-alignment
     * left the newest content and the message actions permanently below the
     * fold). Returns 0 for ordinary (short) items — identical to the legacy
     * behavior.
     */
    fun followScrollOffset(lastItemSize: Int, lastItemOffset: Int, viewportSize: Int): Int =
        (lastItemSize + lastItemOffset - viewportSize).coerceAtLeast(0)

    /**
     * Whether a content update should follow (scroll to bottom):
     * following users keep following; a just-sent message forces it.
     */
    fun shouldFollow(following: Boolean, afterUserSend: Boolean): Boolean =
        following || afterUserSend

    /** Whether the "new messages" affordance should be visible. */
    fun shouldShowUnreadAffordance(following: Boolean, hasNewContent: Boolean): Boolean =
        !following && hasNewContent
}

/**
 * FRONTIER CONTEXT WINDOW: the pure contract of the conversation's context
 * gauge — how full the task's token budget is, as an honest compact
 * fraction. UNKNOWN budgets (no measured usage yet, or the governance
 * layer could not resolve a remaining figure) render NOTHING — never a
 * fabricated 0%, never a fake bar.
 */
object ContextWindowGauge {

    /** True when a REAL gauge can be drawn (measured usage + real budget). */
    fun isKnown(usedTokens: Int, remainingTokens: Int): Boolean =
        usedTokens >= 0 && remainingTokens >= 0 && (usedTokens + remainingTokens) > 0

    /** The used fraction in [0,1]; 0f when unknown. */
    fun fraction(usedTokens: Int, remainingTokens: Int): Float {
        if (!isKnown(usedTokens, remainingTokens)) return 0f
        return (usedTokens.toFloat() / (usedTokens + remainingTokens)).coerceIn(0f, 1f)
    }

    /** Compact human label: «4.2k / 30k توكن» — PHASE 3: resource-keyed
     * [UiText] (the compact numbers ride as format arguments; the unit
     * follows the display locale). */
    fun label(usedTokens: Int, remainingTokens: Int): UiText? {
        if (!isKnown(usedTokens, remainingTokens)) return null
        val budget = usedTokens + remainingTokens
        return UiText.Res("chat_tl_token_label", listOf(compact(usedTokens), compact(budget)))
    }

    private fun compact(v: Int): String = when {
        v >= 1_000_000 -> "%.1fM".format(v / 1_000_000.0)
        v >= 1_000 -> "%.1fk".format(v / 1_000.0)
        else -> v.toString()
    }

    /** The severity lane: NORMAL / NEAR_FULL / CRITICAL — honest thresholds. */
    enum class Severity { NORMAL, NEAR_FULL, CRITICAL }

    fun severity(usedTokens: Int, remainingTokens: Int): Severity {
        val f = fraction(usedTokens, remainingTokens)
        return when {
            f >= 0.9f -> Severity.CRITICAL
            f >= 0.7f -> Severity.NEAR_FULL
            else -> Severity.NORMAL
        }
    }
}
