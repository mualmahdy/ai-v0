package com.example.presentation.state

import com.example.domain.core.capability.CapabilityType
import com.example.domain.core.radar.OperationalCapabilityState
import com.example.domain.core.radar.RadarCapabilityCheck

/**
 * ============================================================================
 * ChatCapabilityPolicy — the CHAT capability hub's availability contract
 * (CHAT CAPABILITIES Task 2 §3/§4; CHAT WORKSPACE PROFESSIONAL POLISH §3/§4)
 * ============================================================================
 *
 * "Conversation first + Capability on demand + Progressive disclosure": the
 * composer's entry point opens a CATEGORIZED hub (never a giant list), and
 * EVERY entry carries an honest availability state.
 *
 * UNAVAILABLE ≠ HIDDEN (§3 — the platform-wide rule): a capability that is
 * KNOWN to the architecture but has no runtime execution path in this
 * version is NEVER removed from the surface — it is shown disabled (faded,
 * non-clickable) with the REAL short reason. When the reason is not
 * knowable from code, the honest generic label is "غير متاح في هذا الإصدار"
 * — never an invented reason, never a vague "قريباً" (PLANNED is reserved for
 * capabilities the radar genuinely declares planned, e.g. Vision).
 *
 * The hub's four groups (§4):
 *   الملفات والسياق:  إرفاق ملف / إرفاق مجلد / استرجاع قاعدة المعرفة (RAG)
 *   البحث والذكاء:    بحث ذكي / وكيل / خطط الوكلاء / مهارات / أدوات / خوادم MCP
 *   الوسائط:          تحليل صورة (Vision) / توليد الصور / الصوت / الكاميرا / مشاركة الشاشة
 *   الإنشاء:          مستند / شيفرة / حفظ النتيجة كأثر
 *
 * THIS IS A PURE POLICY over facts that the caller collects from the REAL
 * sources of truth (no second availability system is built):
 *  - the active-project binding (the storage layer is project-scoped);
 *  - the CapabilityRadarService's checks (THE authority for capability-level
 *    states — VISION is PLANNED there, for instance);
 *  - the live extension/tool registries (skills, MCP servers, tools);
 *  - the knowledge corpus count;
 *  - the wired search provider + the session network policy;
 *  - the LLM connection state (the conversation generation path).
 */
enum class ChatCapabilityStatus {
    /** Clickable, normal visual treatment. */
    AVAILABLE,
    /** Visible but faded + non-clickable + the real reason. */
    UNAVAILABLE,
    /** Faded + "قريباً" — ONLY for capabilities that are genuinely planned. */
    PLANNED
}

/** The capability hub entries (keys are stable identities, not display text). */
enum class ChatCapabilityKey {
    // ---- Files & Context ----
    ATTACH_FILE,
    ATTACH_FOLDER,
    KNOWLEDGE_RETRIEVAL,
    // ---- Search & Intelligence ----
    SEARCH_INTELLIGENCE,
    AGENT,
    WORKFLOW,
    SKILLS,
    TOOLS,
    MCP_SERVERS,
    // ---- Media ----
    VISION_ANALYSIS,
    IMAGE_GENERATION,
    SPEECH,
    CAMERA,
    SCREEN_SHARE,
    // ---- Creation ----
    DOCUMENT_CREATION,
    CODE_CREATION,
    RESULT_TO_ARTIFACT
}

/** The hub's four groups (§4) — ordered as the sheet renders them.
 * PHASE 3 (D-16, Wave 2): the group title is a resource-keyed [UiText] —
 * the sheet resolves it at display (see ChatCapabilityMenu). */
enum class ChatCapabilityCategory(val titleKey: UiText) {
    FILES_AND_CONTEXT(UiText.Res("chat_cap_cat_files")),
    SEARCH_AND_INTELLIGENCE(UiText.Res("chat_cap_cat_search")),
    MEDIA(UiText.Res("chat_cap_cat_media")),
    CREATION(UiText.Res("chat_cap_cat_creation"))
}

/** One hub row: capability + its honest availability right now.
 * PHASE 3 (D-16, Wave 2): title/subtitle/reason are resource-keyed
 * [UiText] values resolved at display; the only raw [UiText.Raw] reasons
 * are the radar's live rationale lines (domain data, shown verbatim). */
data class ChatCapabilityItem(
    val key: ChatCapabilityKey,
    val category: ChatCapabilityCategory,
    val title: UiText,
    val subtitle: UiText,
    val status: ChatCapabilityStatus,
    val reason: UiText? = null,
    /** True when the capability runs but degraded (shown as a hint, still clickable). */
    val isDegraded: Boolean = false
)

/**
 * Composer prefill templates for the CREATION entries that reach the
 * conversation's real generation path (§4/§18: the draft is FILLED, never
 * auto-sent — exactly the ChatEmptyState starter contract).
 */
object ChatCapabilityTemplates {
    /** PHASE 3 (D-16): the prefill template is resource-keyed [UiText]; the
     * caller (ChatWorkspace) resolves it into the EDITABLE composer text at
     * display time, so the draft follows the effective display locale. */
    val DOCUMENT: UiText = UiText.Res("chat_cap_template_document")
    val CODE: UiText = UiText.Res("chat_cap_template_code")
}

/**
 * Honest reason constants for the version-level UNAVAILABLE entries — the
 * reasons were verified against the REAL runtime (not invented):
 *  - IMAGE_GENERATION / SPEECH: the provider architecture KNOWS these
 *    service types, but they map to ResourceType.INTEGRATION with NO
 *    registered validator/execution path (ResourceValidation's own comment:
 *    "validation fails explicitly rather than pretending").
 *  - CAMERA / SCREEN_SHARE: no capture/projection path exists at all.
 *  - RESULT_TO_ARTIFACT: the chat-side save-result-as-artifact action IS
 *    wired (FIW Stage 1 closed the gap between the existing save path and
 *    this row); it requires an ACTIVE PROJECT (outputs are project-scoped).
 */
object ChatCapabilityReasons {
    /** PHASE 3 (D-16, Wave 2): every honest reason is a resource key — the
     * hub sheet resolves the text at display. Same constants, same values,
     * localized presentation. */
    val IMAGE_GENERATION: UiText = UiText.Res("chat_cap_reason_image_gen")
    val SPEECH: UiText = UiText.Res("chat_cap_reason_speech")
    val CAMERA: UiText = UiText.Res("chat_cap_reason_camera")
    val SCREEN_SHARE: UiText = UiText.Res("chat_cap_reason_screen_share")
    // FIW Stage 1: the save path IS wired now — the only honest blocker is
    // scope (outputs are project-scoped, so an unbound workspace cannot
    // save). The old "غير مربوط بعد" text contradicted the real action.
    val RESULT_TO_ARTIFACT: UiText = UiText.Res("chat_cap_reason_result_to_artifact")
    val NO_ACTIVE_LLM: UiText = UiText.Res("chat_cap_reason_no_active_llm")
}

/** The real-world facts the policy decides on (collected from live sources). */
data class ChatCapabilityFacts(
    /** The storage layer is project-scoped — attachments need an active project. */
    val activeProjectId: Long? = null,
    /**
     * EMERGENCY HOTFIX R2 (the attach dead-end): TRUE when a workspace is
     * active. Attach no longer hard-requires a PRE-BOUND project: the
     * import path now REPAIRS an unbound workspace first (resolve-or-create
     * through WorkspaceRuntimeService.ensureActiveProjectBinding), so the
     * rows stay AVAILABLE whenever a workspace exists. Default false keeps
     * the legacy JVM-test semantics (facts built without the fact → the old
     * project-gated verdict).
     */
    val hasActiveWorkspace: Boolean = false,
    /** Folder attach needs the SAF tree→zip serializer (wired in production). */
    val folderAttachSupported: Boolean = true,
    /** The radar's checks (THE capability-level authority — e.g. VISION). */
    val radarChecks: Map<CapabilityType, RadarCapabilityCheck> = emptyMap(),
    /** Indexed knowledge documents (RAG retrieval is pointless on an empty corpus). */
    val knowledgeDocumentCount: Int = 0,
    /** The semantic engine's readiness (affects the knowledge hint only). */
    val semanticKnowledgeReady: Boolean? = null,
    /** Search pipeline provider wired (production: always — local fallback). */
    val searchProviderWired: Boolean = true,
    /** Current session network policy (drives the degraded hint). */
    val isNetworkAvailable: Boolean = true,
    /** The conversation generation path is LIVE (an operational LLM resource). */
    val hasActiveLlm: Boolean = false,
    /**
     * FUNCTIONAL CLOSURE (§20): OPERATIONAL skills — ENABLED manifests that
     * are ACTUALLY REGISTERED as runnable tool ports. A manifest whose tool
     * never registered is not invocable through the governed path, so it does
     * not count toward availability.
     */
    val enabledSkillCount: Int = 0,
    /**
     * Tools registered in the runtime registry — the registry IS the
     * operational truth for tools (admission/consent are per-invocation
     * policy, not availability).
     */
    val registeredToolCount: Int = 0,
    /**
     * FUNCTIONAL CLOSURE (§20): ENABLED MCP servers only (a disabled server is
     * not connectable — its existence says nothing about availability).
     */
    val mcpServerCount: Int = 0,
    /**
     * FUNCTIONAL CLOSURE (§20): of the ENABLED servers, how many are HEALTHY
     * (handshake-complete, tools registered). A healthy server is plainly
     * available; an enabled-but-unhealthy one is reachable only through the
     * browser's ping (shown as a degraded hint — the recovery path, not a
     * silent "available").
     */
    val healthyMcpServerCount: Int = 0
)

object ChatCapabilityPolicy {

    /** The honest default for VISION when no radar check is available. */
    private val VISION_PLANNED_REASON: UiText =
        UiText.Res("chat_cap_reason_vision_planned")

    /**
     * CHAT FINAL CLOSURE (§8 capability truthfulness): the presentation
     * state of a RADAR-TRACKED capability is DERIVED from the radar's REAL
     * operational state — the radar is the declared authority, so an
     * AVAILABLE/DEGRADED capability shows as available (degraded hinted),
     * and BLOCKED/FAILED/DISABLED/PARTIAL/DEPRECATED/UNKNOWN show as
     * honestly unavailable with the radar's rationale. PLANNED is reserved
     * for the radar's genuine PLANNED declarations (or the honest default
     * when no radar exists in the composition). No fake availability is
     * ever created — and a real state is never masked as "قريباً".
     */
    private fun radarCapabilityStatus(
        facts: ChatCapabilityFacts,
        type: CapabilityType
    ): ChatCapabilityStatus {
        val check = facts.radarChecks[type] ?: return ChatCapabilityStatus.PLANNED
        return when (check.state) {
            OperationalCapabilityState.AVAILABLE -> ChatCapabilityStatus.AVAILABLE
            // Executable with fallback (the radar's own isExecutable rule) —
            // degraded hint, still clickable (the SEARCH row's convention).
            OperationalCapabilityState.DEGRADED -> ChatCapabilityStatus.AVAILABLE
            // The radar's GENUINE planned declaration (its current VISION
            // declaration table: implemented=false).
            OperationalCapabilityState.PLANNED -> ChatCapabilityStatus.PLANNED
            // UNKNOWN / PARTIAL / BLOCKED / FAILED / DISABLED / DEPRECATED:
            // not executable right now — honestly unavailable with the
            // radar's rationale (never masked as "قريباً").
            else -> ChatCapabilityStatus.UNAVAILABLE
        }
    }

    /** The degraded hint of a radar-tracked capability (§8). */
    private fun radarCapabilityDegraded(
        facts: ChatCapabilityFacts,
        type: CapabilityType
    ): Boolean {
        val check = facts.radarChecks[type] ?: return false
        return check.state == OperationalCapabilityState.DEGRADED
    }

    /**
     * The radar's rationale surfaced for ANY non-default state (§8 — the
     * REAL reason the radar derived, never an invented one). PHASE 3: the
     * live rationale is raw domain data ([UiText.Raw], shown verbatim); the
     * fallback is the resource-keyed default.
     */
    private fun radarStateReason(
        facts: ChatCapabilityFacts,
        type: CapabilityType,
        fallback: UiText
    ): UiText? {
        val check = facts.radarChecks[type] ?: return fallback
        return when (check.state) {
            OperationalCapabilityState.PLANNED,
            OperationalCapabilityState.UNKNOWN ->
                check.rationale.ifBlank { null }?.let { UiText.Raw(it) } ?: fallback
            else -> check.rationale.ifBlank { null }?.let { UiText.Raw(it) } ?: fallback
        }
    }

    fun resolve(facts: ChatCapabilityFacts): List<ChatCapabilityItem> = listOf(
        // ---------------- Files & Context ----------------
        ChatCapabilityItem(
            key = ChatCapabilityKey.ATTACH_FILE,
            category = ChatCapabilityCategory.FILES_AND_CONTEXT,
            title = UiText.Res("chat_cap_title_attach_file"),
            subtitle = UiText.Res("chat_cap_subtitle_attach_file"),
            // HOTFIX R2 (the attach dead-end): AVAILABLE whenever a workspace
            // exists — the import path repairs an unbound project binding
            // (resolve-or-create) instead of leaving the row dead.
            status = if (facts.activeProjectId != null || facts.hasActiveWorkspace) {
                ChatCapabilityStatus.AVAILABLE
            } else {
                ChatCapabilityStatus.UNAVAILABLE
            },
            reason = if (facts.activeProjectId == null && !facts.hasActiveWorkspace) {
                UiText.Res("chat_cap_reason_attach_no_project")
            } else null
        ),
        ChatCapabilityItem(
            key = ChatCapabilityKey.ATTACH_FOLDER,
            category = ChatCapabilityCategory.FILES_AND_CONTEXT,
            title = UiText.Res("chat_cap_title_attach_folder"),
            subtitle = UiText.Res("chat_cap_subtitle_attach_folder"),
            status = when {
                facts.activeProjectId == null && !facts.hasActiveWorkspace ->
                    ChatCapabilityStatus.UNAVAILABLE
                !facts.folderAttachSupported -> ChatCapabilityStatus.UNAVAILABLE
                else -> ChatCapabilityStatus.AVAILABLE
            },
            reason = when {
                facts.activeProjectId == null && !facts.hasActiveWorkspace ->
                    UiText.Res("chat_cap_reason_attach_no_project")
                !facts.folderAttachSupported ->
                    UiText.Res("chat_cap_reason_folder_import_missing")
                else -> null
            }
        ),
        ChatCapabilityItem(
            key = ChatCapabilityKey.KNOWLEDGE_RETRIEVAL,
            category = ChatCapabilityCategory.FILES_AND_CONTEXT,
            title = UiText.Res("chat_cap_title_knowledge_retrieval"),
            subtitle = UiText.Res("chat_cap_subtitle_knowledge_retrieval"),
            status = if (facts.knowledgeDocumentCount > 0) {
                ChatCapabilityStatus.AVAILABLE
            } else {
                ChatCapabilityStatus.UNAVAILABLE
            },
            reason = if (facts.knowledgeDocumentCount == 0) {
                UiText.Res("chat_cap_reason_knowledge_empty")
            } else null,
            isDegraded = facts.knowledgeDocumentCount > 0 &&
                facts.semanticKnowledgeReady == false
        ),

        // ---------------- Search & Intelligence ----------------
        ChatCapabilityItem(
            key = ChatCapabilityKey.SEARCH_INTELLIGENCE,
            category = ChatCapabilityCategory.SEARCH_AND_INTELLIGENCE,
            title = UiText.Res("chat_cap_title_search_intelligence"),
            // CHAT FINAL CLOSURE (§9 Deep Research truthfulness): this is the
            // SEARCH INTELLIGENCE pipeline (analyze → decompose → fan-out →
            // dedup → rank → citations) — NOT an independent Deep Research
            // workflow (none exists in this version). The copy names exactly
            // what runs; it never borrows a bigger feature's name.
            subtitle = UiText.Res("chat_cap_subtitle_search_intelligence"),
            status = if (facts.searchProviderWired) {
                ChatCapabilityStatus.AVAILABLE
            } else {
                ChatCapabilityStatus.UNAVAILABLE
            },
            reason = if (facts.searchProviderWired) null else {
                UiText.Res("chat_cap_reason_search_no_provider")
            },
            // The pipeline's honest local-only fallback when offline.
            isDegraded = facts.searchProviderWired && !facts.isNetworkAvailable
        ),
        ChatCapabilityItem(
            key = ChatCapabilityKey.AGENT,
            category = ChatCapabilityCategory.SEARCH_AND_INTELLIGENCE,
            title = UiText.Res("chat_cap_title_agent"),
            subtitle = UiText.Res("chat_cap_subtitle_agent"),
            status = ChatCapabilityStatus.AVAILABLE
        ),
        ChatCapabilityItem(
            key = ChatCapabilityKey.WORKFLOW,
            category = ChatCapabilityCategory.SEARCH_AND_INTELLIGENCE,
            title = UiText.Res("chat_cap_title_workflow"),
            subtitle = UiText.Res("chat_cap_subtitle_workflow"),
            status = ChatCapabilityStatus.AVAILABLE
        ),
        ChatCapabilityItem(
            key = ChatCapabilityKey.SKILLS,
            category = ChatCapabilityCategory.SEARCH_AND_INTELLIGENCE,
            title = UiText.Res("chat_cap_title_skills"),
            subtitle = UiText.Res("chat_cap_subtitle_skills"),
            // FUNCTIONAL CLOSURE (§20): the fact is the OPERATIONAL count —
            // ENABLED manifests actually registered as runnable tool ports
            // (the caller computes it from the real registry).
            status = if (facts.enabledSkillCount > 0) {
                ChatCapabilityStatus.AVAILABLE
            } else {
                ChatCapabilityStatus.UNAVAILABLE
            },
            reason = if (facts.enabledSkillCount == 0) {
                UiText.Res("chat_cap_reason_skills_none")
            } else null
        ),
        ChatCapabilityItem(
            key = ChatCapabilityKey.TOOLS,
            category = ChatCapabilityCategory.SEARCH_AND_INTELLIGENCE,
            title = UiText.Res("chat_cap_title_tools"),
            subtitle = UiText.Res("chat_cap_subtitle_tools"),
            status = if (facts.registeredToolCount > 0) {
                ChatCapabilityStatus.AVAILABLE
            } else {
                ChatCapabilityStatus.UNAVAILABLE
            },
            reason = if (facts.registeredToolCount == 0) {
                UiText.Res("chat_cap_reason_tools_none")
            } else null
        ),
        ChatCapabilityItem(
            key = ChatCapabilityKey.MCP_SERVERS,
            category = ChatCapabilityCategory.SEARCH_AND_INTELLIGENCE,
            title = UiText.Res("chat_cap_title_mcp_servers"),
            subtitle = UiText.Res("chat_cap_subtitle_mcp_servers"),
            // FUNCTIONAL CLOSURE (§20): operational truth — the existence of
            // servers says NOTHING about availability. ONLY a healthy+enabled
            // server (handshake-complete, tools registered) makes the entry
            // available; anything less is UNAVAILABLE with the REAL reason.
            // (The handshake/recovery path lives on the EXTENSIONS screen —
            // never blocked by this entry being honestly unavailable.)
            status = if (facts.healthyMcpServerCount > 0) {
                ChatCapabilityStatus.AVAILABLE
            } else {
                ChatCapabilityStatus.UNAVAILABLE
            },
            reason = when {
                facts.mcpServerCount == 0 ->
                    UiText.Res("chat_cap_reason_mcp_none")
                facts.healthyMcpServerCount == 0 ->
                    UiText.Res("chat_cap_reason_mcp_unhealthy")
                else -> null
            }
        ),

        // ---------------- Media ----------------
        ChatCapabilityItem(
            key = ChatCapabilityKey.VISION_ANALYSIS,
            category = ChatCapabilityCategory.MEDIA,
            title = UiText.Res("chat_cap_title_vision"),
            subtitle = UiText.Res("chat_cap_subtitle_vision"),
            // CHAT FINAL CLOSURE (§8): the status is DERIVED from the radar's
            // real operational state (see [radarCapabilityStatus]) — PLANNED
            // only when the radar genuinely declares it planned (its current
            // declaration table: implemented=false) or when no radar exists.
            // A future radar AVAILABLE/DEGRADED state is reflected truthfully;
            // BLOCKED/FAILED/DISABLED show the real reason. Never a fake
            // availability, never a masked real state.
            status = radarCapabilityStatus(facts, CapabilityType.VISION),
            reason = radarStateReason(facts, CapabilityType.VISION, VISION_PLANNED_REASON),
            isDegraded = radarCapabilityDegraded(facts, CapabilityType.VISION)
        ),
        ChatCapabilityItem(
            key = ChatCapabilityKey.IMAGE_GENERATION,
            category = ChatCapabilityCategory.MEDIA,
            title = UiText.Res("chat_cap_title_image_generation"),
            subtitle = UiText.Res("chat_cap_subtitle_image_generation"),
            // §3 UNAVAILABLE ≠ HIDDEN: the service type EXISTS in the provider
            // architecture, but there is NO runtime execution path (it maps
            // to INTEGRATION which fails validation explicitly) — shown
            // disabled with the real reason, never hidden.
            status = ChatCapabilityStatus.UNAVAILABLE,
            reason = ChatCapabilityReasons.IMAGE_GENERATION
        ),
        ChatCapabilityItem(
            key = ChatCapabilityKey.SPEECH,
            category = ChatCapabilityCategory.MEDIA,
            title = UiText.Res("chat_cap_title_speech"),
            subtitle = UiText.Res("chat_cap_subtitle_speech"),
            // §3: same verified situation as image generation — the provider
            // architecture knows the SPEECH service type; no execution path.
            status = ChatCapabilityStatus.UNAVAILABLE,
            reason = ChatCapabilityReasons.SPEECH
        ),
        ChatCapabilityItem(
            key = ChatCapabilityKey.CAMERA,
            category = ChatCapabilityCategory.MEDIA,
            title = UiText.Res("chat_cap_title_camera"),
            subtitle = UiText.Res("chat_cap_subtitle_camera"),
            // §3: no capture path exists in this version at all.
            status = ChatCapabilityStatus.UNAVAILABLE,
            reason = ChatCapabilityReasons.CAMERA
        ),
        ChatCapabilityItem(
            key = ChatCapabilityKey.SCREEN_SHARE,
            category = ChatCapabilityCategory.MEDIA,
            title = UiText.Res("chat_cap_title_screen_share"),
            subtitle = UiText.Res("chat_cap_subtitle_screen_share"),
            // §3: no projection path exists in this version at all.
            status = ChatCapabilityStatus.UNAVAILABLE,
            reason = ChatCapabilityReasons.SCREEN_SHARE
        ),

        // ---------------- Creation ----------------
        ChatCapabilityItem(
            key = ChatCapabilityKey.DOCUMENT_CREATION,
            category = ChatCapabilityCategory.CREATION,
            title = UiText.Res("chat_cap_title_document_creation"),
            subtitle = UiText.Res("chat_cap_subtitle_document_creation"),
            // The REAL path is the conversation's LLM generation; the entry
            // only PREFILLS the draft (§18 — never auto-sends).
            status = if (facts.hasActiveLlm) {
                ChatCapabilityStatus.AVAILABLE
            } else {
                ChatCapabilityStatus.UNAVAILABLE
            },
            reason = if (!facts.hasActiveLlm) ChatCapabilityReasons.NO_ACTIVE_LLM else null
        ),
        ChatCapabilityItem(
            key = ChatCapabilityKey.CODE_CREATION,
            category = ChatCapabilityCategory.CREATION,
            title = UiText.Res("chat_cap_title_code_creation"),
            subtitle = UiText.Res("chat_cap_subtitle_code_creation"),
            status = if (facts.hasActiveLlm) {
                ChatCapabilityStatus.AVAILABLE
            } else {
                ChatCapabilityStatus.UNAVAILABLE
            },
            reason = if (!facts.hasActiveLlm) ChatCapabilityReasons.NO_ACTIVE_LLM else null
        ),
        ChatCapabilityItem(
            key = ChatCapabilityKey.RESULT_TO_ARTIFACT,
            category = ChatCapabilityCategory.CREATION,
            title = UiText.Res("chat_cap_title_result_to_artifact"),
            subtitle = UiText.Res("chat_cap_subtitle_result_to_artifact"),
            // FIW Stage 1: the save-result path is WIRED (naming dialog →
            // versioned project artifact → conversation card → survives
            // reopen). The one real condition is the project scope — the
            // same one attachments obey. The row's availability now tells
            // the truth about the implementation (it used to claim the
            // action was not wired at all).
            status = if (facts.activeProjectId != null) {
                ChatCapabilityStatus.AVAILABLE
            } else {
                ChatCapabilityStatus.UNAVAILABLE
            },
            reason = if (facts.activeProjectId == null) ChatCapabilityReasons.RESULT_TO_ARTIFACT else null
        )
    )

    /** Whether a hub row is clickable (ONLY Available rows are). */
    fun isClickable(item: ChatCapabilityItem): Boolean =
        item.status == ChatCapabilityStatus.AVAILABLE
}

/**
 * CHAT CAPABILITIES (Task 2 §19): the ADAPTIVE CHAT layout contract — a PURE
 * function of the width class, so the pane topology is unit-testable and the
 * composable shell is just its renderer. The same control is never duplicated
 * across panes: the sessions surface is EITHER a pane (medium+) OR a sheet
 * (compact); the context/execution pane exists ONLY at expanded width.
 */
object ChatAdaptiveLayout {

    /** The visible conversation surfaces for one width class. */
    data class ChatPanes(
        /** True when the sessions list is a permanent side pane. */
        val sessionsPane: Boolean,
        /** True when the sessions browser opens as a bottom sheet instead. */
        val sessionsSheet: Boolean,
        /** True when the context/execution pane is shown beside the chat. */
        val contextPane: Boolean,
        /** True when the header shows the browse-sessions button. */
        val headerSessionsButton: Boolean,
        /** True when an active artifact gets a dedicated permanent pane. */
        val artifactPane: Boolean = false,
        /** True when an active artifact falls back to a sheet. */
        val artifactSheet: Boolean = false
    )

    fun panesFor(
        widthClass: com.example.presentation.ui.navigation.NavWidthClass
    ): ChatPanes = when (widthClass) {
        com.example.presentation.ui.navigation.NavWidthClass.COMPACT -> ChatPanes(
            sessionsPane = false,
            sessionsSheet = true,
            contextPane = false,
            headerSessionsButton = true
        )
        com.example.presentation.ui.navigation.NavWidthClass.MEDIUM -> ChatPanes(
            sessionsPane = true,
            sessionsSheet = false,
            contextPane = false,
            headerSessionsButton = false
        )
        com.example.presentation.ui.navigation.NavWidthClass.EXPANDED -> ChatPanes(
            sessionsPane = true,
            sessionsSheet = false,
            contextPane = true,
            headerSessionsButton = false
        )
    }

    // ------------------------------------------------------------------
    // CHAT FINAL CLOSURE (§10 responsive topology): the EFFECTIVE pane
    // policy for the ACTUAL available width — a PURE function, unit-testable
    // without composition. The class topology (compact = chat + sheet,
    // medium = sessions + chat, expanded = sessions + chat + context) is the
    // BASELINE; fixed pane widths are replaced by proportional shares with
    // clamps, and a pane that cannot coexist with a USABLE chat column
    // (≥ [CHAT_MIN_WIDTH_DP]) is honestly downgraded: the context pane drops
    // first (its content stays reachable through the header's context sheet),
    // then the sessions pane falls back to the bottom-sheet surface (its
    // compact-equivalent). The chat column itself is NEVER squeezed to an
    // unusable strip by sibling panes.
    // ------------------------------------------------------------------

    /**
     * The minimum USABLE chat column — the CHAT-FINAL-CLOSURE §7 contract:
     * "a guaranteed usable chat column (≥ CHAT_MIN_WIDTH_DP = 420dp)".
     *
     * PHASE 6 (P6-D01): the constant had drifted to 360dp (commit 3adc861)
     * below its documented contract; Phase 6 restores the 420dp guard — the
     * side panes may only coexist with a chat column that keeps 420dp, and
     * the sessions pane falls back to its compact sheet below that
     * (a 600dp-class device after the rail shows the sessions sheet instead
     * of a ~380dp strip; a 700dp-class device keeps the pane).
     */
    const val CHAT_MIN_WIDTH_DP = 420

    private const val SESSIONS_PANE_MIN_DP = 220
    private const val SESSIONS_PANE_MAX_DP = 300
    private const val SESSIONS_PANE_FRACTION = 0.30f

    // ------------------------------------------------------------------
    // PHASE 6 (§8.3 / §5.3): the unified studio header's height policy —
    // a PURE function so the compact-focus decision is unit-testable and
    // the header composable is just its renderer. FOCUS collapses the
    // header to ONE line (short breadcrumb + context/policy icon buttons
    // + the live execution indicator); FULL restores the two-line form.
    // The inputs are the REAL geometry sources (§8.2): the animated IME
    // inset (a hardware keyboard contributes NO ime inset — panes never
    // collapse for it) and the chat column's measured height (short
    // windows/landscape enter focus even with no keyboard).
    // ------------------------------------------------------------------

    /** The unified studio header's display mode. */
    enum class StudioHeaderMode { FULL, FOCUS }

    /**
     * The measured height below which the header enters FOCUS on its own
     * (short windows, landscape, split-screen) — below this the two-line
     * header plus composer starve the timeline of a usable reading area.
     * Derived from the measured composition (header FULL ≈ 88dp, composer
     * ≥ 56dp, timeline needs ≥ ~250dp to be worth staying full); verified
     * on the device matrix and documented in the P6-3 evidence.
     */
    const val STUDIO_HEADER_FOCUS_HEIGHT_DP = 480

    /** Resolves the header mode for the REAL IME inset + measured height. */
    fun studioHeaderModeFor(imeBottomPx: Int, chatColumnHeightDp: Int): StudioHeaderMode =
        if (imeBottomPx > 0 || chatColumnHeightDp < STUDIO_HEADER_FOCUS_HEIGHT_DP) {
            StudioHeaderMode.FOCUS
        } else {
            StudioHeaderMode.FULL
        }

    private const val CONTEXT_PANE_MIN_DP = 240
    private const val CONTEXT_PANE_MAX_DP = 280
    private const val CONTEXT_PANE_FRACTION = 0.22f

    private const val ARTIFACT_PANE_MIN_DP = 280
    private const val ARTIFACT_PANE_MAX_DP = 320
    private const val ARTIFACT_PANE_FRACTION = 0.26f

    /** The effective topology + concrete pane widths for an available width. */
    data class ChatPanePolicy(
        val panes: ChatPanes,
        /** 0 when the sessions pane is not shown. */
        val sessionsPaneWidthDp: Int,
        /** 0 when the context pane is not shown. */
        val contextPaneWidthDp: Int,
        /** 0 when the artifact is not rendered as a permanent pane. */
        val artifactPaneWidthDp: Int = 0
    )

    /**
     * Resolves the effective pane policy for [widthClass] at the ACTUAL
     * [availableWidthDp] (the width the chat shell measured, already net of
     * the navigation rail and shell paddings).
     *
     * ARTIFACT CANVAS (§10): [artifactActive] promotes the artifact preview
     * to a DEDICATED pane — but with the LOWEST pane priority (sessions
     * first, context second, artifact third): the artifact pane is added
     * only when the existing expanded topology already fits AND the
     * artifact's minimum still leaves the chat its usable column. Any other
     * topology honestly downgrades the artifact to the sheet surface.
     */
    fun panePolicyFor(
        widthClass: com.example.presentation.ui.navigation.NavWidthClass,
        availableWidthDp: Int,
        artifactActive: Boolean = false
    ): ChatPanePolicy {
        val available = availableWidthDp.coerceAtLeast(0)
        val compactPanes = panesFor(com.example.presentation.ui.navigation.NavWidthClass.COMPACT)
        val compactWithArtifact = compactPanes.copy(artifactSheet = artifactActive)
        return when (widthClass) {
            com.example.presentation.ui.navigation.NavWidthClass.COMPACT ->
                ChatPanePolicy(compactWithArtifact, sessionsPaneWidthDp = 0, contextPaneWidthDp = 0)

            com.example.presentation.ui.navigation.NavWidthClass.MEDIUM ->
                sidePaneWidth(
                    availableWidthDp = available,
                    fraction = SESSIONS_PANE_FRACTION,
                    minDp = SESSIONS_PANE_MIN_DP,
                    maxDp = SESSIONS_PANE_MAX_DP
                )?.let { sessionsWidth ->
                    ChatPanePolicy(
                        panes = panesFor(com.example.presentation.ui.navigation.NavWidthClass.MEDIUM).copy(
                            artifactSheet = artifactActive
                        ),
                        sessionsPaneWidthDp = sessionsWidth,
                        contextPaneWidthDp = 0
                    )
                } ?: ChatPanePolicy(compactWithArtifact, sessionsPaneWidthDp = 0, contextPaneWidthDp = 0)

            com.example.presentation.ui.navigation.NavWidthClass.EXPANDED -> {
                // Pane priority is sessions > context > artifact. The
                // artifact pane is added ONLY after the existing expanded
                // topology already preserves the usable chat column; it
                // never displaces the context or sessions panes.
                val contextWidth = sidePaneWidth(
                    availableWidthDp = available,
                    fraction = CONTEXT_PANE_FRACTION,
                    minDp = CONTEXT_PANE_MIN_DP,
                    maxDp = CONTEXT_PANE_MAX_DP
                )
                val sessionsWidthWithContext = contextWidth?.let { ctx ->
                    sidePaneWidth(
                        availableWidthDp = available - ctx,
                        fraction = SESSIONS_PANE_FRACTION,
                        minDp = SESSIONS_PANE_MIN_DP,
                        maxDp = SESSIONS_PANE_MAX_DP
                    )
                }
                if (contextWidth != null && sessionsWidthWithContext != null) {
                    val artifactWidth = if (artifactActive) {
                        sidePaneWidth(
                            availableWidthDp = available - contextWidth - sessionsWidthWithContext,
                            fraction = ARTIFACT_PANE_FRACTION,
                            minDp = ARTIFACT_PANE_MIN_DP,
                            maxDp = ARTIFACT_PANE_MAX_DP
                        )
                    } else null
                    ChatPanePolicy(
                        panes = panesFor(com.example.presentation.ui.navigation.NavWidthClass.EXPANDED).copy(
                            artifactPane = artifactWidth != null,
                            artifactSheet = artifactActive && artifactWidth == null
                        ),
                        sessionsPaneWidthDp = sessionsWidthWithContext,
                        contextPaneWidthDp = contextWidth,
                        artifactPaneWidthDp = artifactWidth ?: 0
                    )
                } else {
                    sidePaneWidth(
                        availableWidthDp = available,
                        fraction = SESSIONS_PANE_FRACTION,
                        minDp = SESSIONS_PANE_MIN_DP,
                        maxDp = SESSIONS_PANE_MAX_DP
                    )?.let { sessionsWidth ->
                        ChatPanePolicy(
                            panes = panesFor(com.example.presentation.ui.navigation.NavWidthClass.MEDIUM).copy(
                                artifactSheet = artifactActive
                            ),
                            sessionsPaneWidthDp = sessionsWidth,
                            contextPaneWidthDp = 0
                        )
                    } ?: ChatPanePolicy(compactWithArtifact, sessionsPaneWidthDp = 0, contextPaneWidthDp = 0)
                }
            }
        }
    }

    /**
     * The width of one side pane: its proportional share clamped to
     * [minDp, maxDp] — as long as the REMAINING chat column keeps at least
     * [CHAT_MIN_WIDTH_DP]; otherwise the pane shrinks to what the chat can
     * spare. Null when even the pane's minimum cannot coexist with a usable
     * chat column (the pane must be downgraded).
     */
    private fun sidePaneWidth(
        availableWidthDp: Int,
        fraction: Float,
        minDp: Int,
        maxDp: Int
    ): Int? {
        if (availableWidthDp < minDp + CHAT_MIN_WIDTH_DP) return null
        val proportional = (availableWidthDp * fraction).let {
            kotlin.math.round(it).toInt()
        }
        val clamped = proportional.coerceIn(minDp, maxDp)
        if (availableWidthDp - clamped >= CHAT_MIN_WIDTH_DP) return clamped
        // The proportional clamp squeezed the chat — shrink the pane to the
        // chat's actual spare capacity (still within its own bounds).
        return (availableWidthDp - CHAT_MIN_WIDTH_DP).coerceIn(minDp, maxDp)
    }
}
