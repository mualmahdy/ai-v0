package com.example.presentation.state

import com.example.domain.core.capability.CapabilityType
import com.example.domain.core.radar.OperationalCapabilityState
import com.example.domain.core.radar.RadarCapabilityCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ============================================================================
 * ChatCapabilityPolicyTest — CHAT CAPABILITIES Task 2 §4 (the platform
 * availability policy) + §7 (Vision honesty) + §19 (adaptive layout) +
 * UI POLISH §3/§4 (the four hub groups, UNAVAILABLE ≠ HIDDEN, Creation
 * entries' LLM honesty)
 * ============================================================================
 *
 * The REQUIRED test areas covered here (Task 2 §21):
 *  1. capability availability — Available rows are clickable;
 *  2. unavailable reason — every Unavailable row carries the REAL reason;
 *  3. planned state — "قريباً" appears ONLY for genuinely planned caps;
 *  27. unavailable vision behavior — VISION is PLANNED with the radar's
 *      honest rationale (implemented=false ⇒ never faked as available);
 *  26. adaptive layout state — the pane topology per width class;
 *  28. error/degraded capability behavior — degraded hints stay clickable.
 *
 * UI POLISH additions:
 *  - the hub's FOUR professional groups (Files & Context / Search &
 *    Intelligence / Media / Creation) in render order;
 *  - UNAVAILABLE ≠ HIDDEN: the version-level Media/Creation capabilities
 *    with no runtime execution path stay VISIBLE with real reasons;
 *  - the Creation entries' honest LLM gating (prefill needs a live LLM);
 *  - AGENT / WORKFLOW / document / code rows resolve to their REAL paths.
 */
class ChatCapabilityPolicyTest {

    private fun radarCheck(
        capability: CapabilityType,
        state: OperationalCapabilityState,
        rationale: String
    ) = RadarCapabilityCheck(
        capabilityKey = capability.code,
        state = state,
        isExecutable = state == OperationalCapabilityState.AVAILABLE ||
            state == OperationalCapabilityState.DEGRADED,
        requiresFallback = state == OperationalCapabilityState.DEGRADED ||
            state == OperationalCapabilityState.PARTIAL,
        rationale = rationale
    )

    private fun facts(
        block: ChatCapabilityFacts.() -> ChatCapabilityFacts = { this }
    ): ChatCapabilityFacts = ChatCapabilityFacts().block()

    // ------------------------------------------------------------------
    // 1 — capability availability (§21.1)
    // ------------------------------------------------------------------

    @Test
    fun `a fully provisioned workspace resolves every entry point available`() {
        val resolved = ChatCapabilityPolicy.resolve(
            facts {
                copy(
                    activeProjectId = 7L,
                    knowledgeDocumentCount = 3,
                    enabledSkillCount = 2,
                    registeredToolCount = 4,
                    mcpServerCount = 3,
                    // FUNCTIONAL CLOSURE (§20): a fully provisioned workspace
                    // has healthy (handshake-complete) MCP servers.
                    healthyMcpServerCount = 3,
                    searchProviderWired = true,
                    isNetworkAvailable = true,
                    // UI POLISH §4: the Creation entries need a live LLM.
                    hasActiveLlm = true
                )
            }
        )
        assertEquals(17, resolved.size)
        resolved
            .filter { it.key != ChatCapabilityKey.VISION_ANALYSIS }
            // UI POLISH §3: the version-level no-execution-path rows stay
            // honestly UNAVAILABLE even in a fully provisioned workspace —
            // a live LLM/project cannot fake an execution path that does
            // not exist (image generation, speech, camera, screen share,
            // save-result-as-artifact).
            .filter { it.key !in VERSION_LEVEL_UNAVAILABLE_KEYS }
            .forEach { item ->
                assertEquals(
                    "expected AVAILABLE for ${item.key}: ${item.reason}",
                    ChatCapabilityStatus.AVAILABLE,
                    item.status
                )
                assertTrue(
                    "only AVAILABLE rows are clickable (${item.key})",
                    ChatCapabilityPolicy.isClickable(item)
                )
                assertNull(
                    "AVAILABLE rows carry NO unavailable reason (${item.key})",
                    item.reason
                )
            }
    }

    /** UI POLISH §3: capabilities with NO runtime execution path in this version.
     *  (FIW Stage 1: RESULT_TO_ARTIFACT LEFT this set — the save-result
     *  action is wired now; its availability follows the project scope.) */
    private val VERSION_LEVEL_UNAVAILABLE_KEYS = setOf(
        ChatCapabilityKey.IMAGE_GENERATION,
        ChatCapabilityKey.SPEECH,
        ChatCapabilityKey.CAMERA,
        ChatCapabilityKey.SCREEN_SHARE
    )

    // ------------------------------------------------------------------
    // 2 — unavailable reason (§21.2)
    // ------------------------------------------------------------------

    @Test
    fun `every unavailable row carries its real reason and is not clickable`() {
        val resolved = ChatCapabilityPolicy.resolve(
            facts {
                copy(
                    activeProjectId = null,          // no active project
                    knowledgeDocumentCount = 0,      // empty corpus
                    enabledSkillCount = 0,           // no skills
                    registeredToolCount = 0,          // no tools
                    mcpServerCount = 0,               // no MCP servers
                    searchProviderWired = false       // no search provider
                )
            }
        )
        val expectedReasons = mapOf(
            ChatCapabilityKey.ATTACH_FILE to "chat_cap_reason_attach_no_project",
            ChatCapabilityKey.ATTACH_FOLDER to "chat_cap_reason_attach_no_project",
            ChatCapabilityKey.KNOWLEDGE_RETRIEVAL to "chat_cap_reason_knowledge_empty",
            ChatCapabilityKey.SEARCH_INTELLIGENCE to "chat_cap_reason_search_no_provider",
            ChatCapabilityKey.SKILLS to "chat_cap_reason_skills_none",
            ChatCapabilityKey.TOOLS to "chat_cap_reason_tools_none",
            ChatCapabilityKey.MCP_SERVERS to "chat_cap_reason_mcp_none"
        )
        expectedReasons.forEach { (key, reasonFragment) ->
            val item = resolved.first { it.key == key }
            assertEquals(
                "expected UNAVAILABLE for $key",
                ChatCapabilityStatus.UNAVAILABLE,
                item.status
            )
            assertNotNull("$key must carry a reason", item.reason)
            // PHASE 3 (Wave 2): the reason is a resource-keyed UiText — the
            // honest-content assertions now live in the bilingual suite
            // (Phase3Wave2MessagesTest) which resolves BOTH locales; here
            // the identity of the message itself is pinned.
            assertEquals(
                "$key reason must be the real one (got: ${item.reason})",
                reasonFragment,
                (item.reason as UiText.Res).key
            )
            assertFalse("UNAVAILABLE rows are never clickable", ChatCapabilityPolicy.isClickable(item))
        }
    }

    @Test
    fun `folder attach reports the real gap when the zipper is not wired`() {
        val resolved = ChatCapabilityPolicy.resolve(
            facts {
                copy(activeProjectId = 7L, folderAttachSupported = false)
            }
        )
        val folder = resolved.first { it.key == ChatCapabilityKey.ATTACH_FOLDER }
        assertEquals(ChatCapabilityStatus.UNAVAILABLE, folder.status)
        assertEquals("chat_cap_reason_folder_import_missing", (folder.reason as UiText.Res).key)
        // The FILE attach stays available — one real gap never blocks the other.
        val file = resolved.first { it.key == ChatCapabilityKey.ATTACH_FILE }
        assertEquals(ChatCapabilityStatus.AVAILABLE, file.status)
    }

    // ------------------------------------------------------------------
    // 3 — planned state (§21.3) + 27 — unavailable vision behavior (§21.27)
    // ------------------------------------------------------------------

    @Test
    fun `vision is PLANNED with the radar rationale — never faked as available`() {
        val resolved = ChatCapabilityPolicy.resolve(
            facts {
                copy(
                    radarChecks = mapOf(
                        CapabilityType.VISION to radarCheck(
                            CapabilityType.VISION,
                            OperationalCapabilityState.PLANNED,
                            "قدرة مخططة فقط (لا تنفيذ)"
                        )
                    )
                )
            }
        )
        val vision = resolved.first { it.key == ChatCapabilityKey.VISION_ANALYSIS }
        assertEquals(ChatCapabilityStatus.PLANNED, vision.status)
        assertFalse("PLANNED rows are never clickable", ChatCapabilityPolicy.isClickable(vision))
        assertEquals(UiText.Raw("قدرة مخططة فقط (لا تنفيذ)"), vision.reason)

        // Even a fully provisioned workspace NEVER promotes Vision.
        val provisioned = ChatCapabilityPolicy.resolve(
            facts {
                copy(
                    activeProjectId = 7L,
                    radarChecks = mapOf(
                        CapabilityType.VISION to radarCheck(
                            CapabilityType.VISION,
                            OperationalCapabilityState.PLANNED,
                            "قدرة مخططة فقط (لا تنفيذ)"
                        )
                    )
                )
            }
        )
        assertEquals(
            ChatCapabilityStatus.PLANNED,
            provisioned.first { it.key == ChatCapabilityKey.VISION_ANALYSIS }.status
        )
    }

    @Test
    fun `vision planned label is honest even without a radar check`() {
        val resolved = ChatCapabilityPolicy.resolve(facts())
        val vision = resolved.first { it.key == ChatCapabilityKey.VISION_ANALYSIS }
        assertEquals(ChatCapabilityStatus.PLANNED, vision.status)
        assertNotNull(vision.reason)
        assertEquals("chat_cap_reason_vision_planned", (vision.reason as UiText.Res).key)
    }

    // ------------------------------------------------------------------
    // 28 — degraded capability behavior (§21.28)
    // ------------------------------------------------------------------

    @Test
    fun `an offline session keeps search AVAILABLE but honestly degraded`() {
        val resolved = ChatCapabilityPolicy.resolve(
            facts {
                copy(searchProviderWired = true, isNetworkAvailable = false)
            }
        )
        val search = resolved.first { it.key == ChatCapabilityKey.SEARCH_INTELLIGENCE }
        assertEquals(ChatCapabilityStatus.AVAILABLE, search.status)
        assertTrue("degraded search stays clickable", ChatCapabilityPolicy.isClickable(search))
        assertTrue("the degraded hint is set", search.isDegraded)
    }

    @Test
    fun `knowledge stays available but degraded-hinted without the semantic engine`() {
        val resolved = ChatCapabilityPolicy.resolve(
            facts {
                copy(knowledgeDocumentCount = 5, semanticKnowledgeReady = false)
            }
        )
        val knowledge = resolved.first { it.key == ChatCapabilityKey.KNOWLEDGE_RETRIEVAL }
        assertEquals(ChatCapabilityStatus.AVAILABLE, knowledge.status)
        assertTrue(knowledge.isDegraded)
    }

    // ------------------------------------------------------------------
    // 26 — adaptive layout state (§21.26)
    // ------------------------------------------------------------------

    @Test
    fun `compact is chat-first — sessions are a sheet, no panes`() {
        val panes = ChatAdaptiveLayout.panesFor(
            com.example.presentation.ui.navigation.NavWidthClass.COMPACT
        )
        assertFalse(panes.sessionsPane)
        assertTrue(panes.sessionsSheet)
        assertFalse(panes.contextPane)
        assertTrue(panes.headerSessionsButton)
    }

    @Test
    fun `medium shows the sessions pane and hides the sheet + header button`() {
        val panes = ChatAdaptiveLayout.panesFor(
            com.example.presentation.ui.navigation.NavWidthClass.MEDIUM
        )
        assertTrue(panes.sessionsPane)
        assertFalse(panes.sessionsSheet)
        assertFalse(panes.contextPane)
        assertFalse("no duplicated sessions control at medium+", panes.headerSessionsButton)
    }

    @Test
    fun `expanded adds the context-execution pane`() {
        val panes = ChatAdaptiveLayout.panesFor(
            com.example.presentation.ui.navigation.NavWidthClass.EXPANDED
        )
        assertTrue(panes.sessionsPane)
        assertFalse(panes.sessionsSheet)
        assertTrue(panes.contextPane)
        assertFalse(panes.headerSessionsButton)
    }

    @Test
    fun `the width-class breakpoints are the M3 ones the shell uses`() {
        assertEquals(
            com.example.presentation.ui.navigation.NavWidthClass.COMPACT,
            com.example.presentation.ui.navigation.navWidthClassForWidthDp(599)
        )
        assertEquals(
            com.example.presentation.ui.navigation.NavWidthClass.MEDIUM,
            com.example.presentation.ui.navigation.navWidthClassForWidthDp(600)
        )
        assertEquals(
            com.example.presentation.ui.navigation.NavWidthClass.EXPANDED,
            com.example.presentation.ui.navigation.navWidthClassForWidthDp(840)
        )
    }

    // ------------------------------------------------------------------
    // The menu structure itself (§3 — categorized, not a giant list)
    // ------------------------------------------------------------------

    @Test
    fun `the hub is categorized into the four professional groups in render order`() {
        val resolved = ChatCapabilityPolicy.resolve(facts())
        val categories = resolved.map { it.category }.distinct()
        assertEquals(
            listOf(
                ChatCapabilityCategory.FILES_AND_CONTEXT,
                ChatCapabilityCategory.SEARCH_AND_INTELLIGENCE,
                ChatCapabilityCategory.MEDIA,
                ChatCapabilityCategory.CREATION
            ),
            categories
        )
    }

    // ------------------------------------------------------------------
    // UI POLISH §3 — UNAVAILABLE ≠ HIDDEN: the version-level rows
    // ------------------------------------------------------------------

    @Test
    fun `media capabilities without an execution path stay VISIBLE-disabled with real reasons`() {
        val resolved = ChatCapabilityPolicy.resolve(
            facts {
                copy(
                    activeProjectId = 7L,
                    knowledgeDocumentCount = 3,
                    hasActiveLlm = true,
                    enabledSkillCount = 1,
                    registeredToolCount = 1,
                    healthyMcpServerCount = 1
                )
            }
        )
        val expectedReasons = mapOf(
            ChatCapabilityKey.IMAGE_GENERATION to ChatCapabilityReasons.IMAGE_GENERATION,
            ChatCapabilityKey.SPEECH to ChatCapabilityReasons.SPEECH,
            ChatCapabilityKey.CAMERA to ChatCapabilityReasons.CAMERA,
            ChatCapabilityKey.SCREEN_SHARE to ChatCapabilityReasons.SCREEN_SHARE
        )
        expectedReasons.forEach { (key, reason) ->
            val item = resolved.first { it.key == key }
            assertEquals("$key must stay visible-disabled", ChatCapabilityStatus.UNAVAILABLE, item.status)
            assertEquals("$key carries the real reason", reason, item.reason)
            assertFalse("$key is never clickable", ChatCapabilityPolicy.isClickable(item))
        }
    }

    @Test
    fun `result-to-artifact follows the project scope - wired and available with an active project`() {
        // FIW Stage 1: the save-result-as-artifact path IS wired (naming
        // dialog → versioned project artifact linked to the turn → the
        // card renders and survives reopen). The availability now tells the
        // truth about the implementation — AVAILABLE under an active project.
        val withProject = ChatCapabilityPolicy.resolve(facts { copy(activeProjectId = 7L) })
        val available = withProject.first { it.key == ChatCapabilityKey.RESULT_TO_ARTIFACT }
        assertEquals(ChatCapabilityStatus.AVAILABLE, available.status)
        assertNull("no reason when available", available.reason)
        assertTrue("clickable when available", ChatCapabilityPolicy.isClickable(available))

        // Without an active project the honest blocker is SCOPE (outputs are
        // project-scoped) — the same gate attachments obey.
        val withoutProject = ChatCapabilityPolicy.resolve(facts { copy(activeProjectId = null) })
        val unavailable = withoutProject.first { it.key == ChatCapabilityKey.RESULT_TO_ARTIFACT }
        assertEquals(ChatCapabilityStatus.UNAVAILABLE, unavailable.status)
        assertEquals(ChatCapabilityReasons.RESULT_TO_ARTIFACT, unavailable.reason)
        assertFalse(ChatCapabilityPolicy.isClickable(unavailable))
    }

    @Test
    fun `creation entries are honest about the LLM gate - no live model, no generation`() {
        val noLlm = ChatCapabilityPolicy.resolve(facts { copy(hasActiveLlm = false) })
        listOf(
            ChatCapabilityKey.DOCUMENT_CREATION,
            ChatCapabilityKey.CODE_CREATION
        ).forEach { key ->
            val item = noLlm.first { it.key == key }
            assertEquals("$key without an LLM is UNAVAILABLE", ChatCapabilityStatus.UNAVAILABLE, item.status)
            assertEquals("$key carries the actionable reason", ChatCapabilityReasons.NO_ACTIVE_LLM, item.reason)
            assertFalse(ChatCapabilityPolicy.isClickable(item))
        }

        val withLlm = ChatCapabilityPolicy.resolve(facts { copy(hasActiveLlm = true) })
        listOf(
            ChatCapabilityKey.DOCUMENT_CREATION,
            ChatCapabilityKey.CODE_CREATION
        ).forEach { key ->
            val item = withLlm.first { it.key == key }
            assertEquals("$key with a live LLM is AVAILABLE", ChatCapabilityStatus.AVAILABLE, item.status)
            assertTrue(ChatCapabilityPolicy.isClickable(item))
        }
    }

    @Test
    fun `agent and workflow entries resolve to their real existing surfaces`() {
        val resolved = ChatCapabilityPolicy.resolve(facts())
        // AGENT opens the conversation-context sheet (the durable catalog).
        val agent = resolved.first { it.key == ChatCapabilityKey.AGENT }
        assertEquals(ChatCapabilityStatus.AVAILABLE, agent.status)
        assertTrue(ChatCapabilityPolicy.isClickable(agent))
        assertEquals(ChatCapabilityCategory.SEARCH_AND_INTELLIGENCE, agent.category)
        // WORKFLOW navigates to the existing tasks/plans board.
        val workflow = resolved.first { it.key == ChatCapabilityKey.WORKFLOW }
        assertEquals(ChatCapabilityStatus.AVAILABLE, workflow.status)
        assertTrue(ChatCapabilityPolicy.isClickable(workflow))
        assertEquals(ChatCapabilityCategory.SEARCH_AND_INTELLIGENCE, workflow.category)
    }

    @Test
    fun `the creation prefill templates are real drafts - a trailing prompt for the user`() {
        // PHASE 3 (Wave 2): the templates are resource-keyed [UiText] —
        // both resolve in BOTH locales with their trailing-prompt contract
        // (pinned by the bilingual suite); identity pinned here.
        assertTrue(ChatCapabilityTemplates.DOCUMENT is UiText.Res)
        assertTrue(ChatCapabilityTemplates.CODE is UiText.Res)
    }

    // ------------------------------------------------------------------
    // CHAT FINAL CLOSURE (§8) — Vision presentation derives from the RADAR's
    // real operational state (never a hardcoded PLANNED over a real state,
    // never a fake availability).
    // ------------------------------------------------------------------

    @Test
    fun `vision reflects a radar AVAILABLE state - not a hardcoded planned label`() {
        val resolved = ChatCapabilityPolicy.resolve(
            facts {
                copy(
                    radarChecks = mapOf(
                        CapabilityType.VISION to radarCheck(
                            CapabilityType.VISION,
                            OperationalCapabilityState.AVAILABLE,
                            "قدرة الرؤية تشغيلية ومتحقق منها زمنياً"
                        )
                    )
                )
            }
        )
        val vision = resolved.first { it.key == ChatCapabilityKey.VISION_ANALYSIS }
        assertEquals(ChatCapabilityStatus.AVAILABLE, vision.status)
        assertTrue("a radar-AVAILABLE vision is clickable", ChatCapabilityPolicy.isClickable(vision))
        assertFalse(vision.isDegraded)
    }

    @Test
    fun `vision reflects a radar DEGRADED state as available-with-hint`() {
        val resolved = ChatCapabilityPolicy.resolve(
            facts {
                copy(
                    radarChecks = mapOf(
                        CapabilityType.VISION to radarCheck(
                            CapabilityType.VISION,
                            OperationalCapabilityState.DEGRADED,
                            "تعذر مزود الرؤية الأساسي - مسار بديل نشط"
                        )
                    )
                )
            }
        )
        val vision = resolved.first { it.key == ChatCapabilityKey.VISION_ANALYSIS }
        assertEquals(ChatCapabilityStatus.AVAILABLE, vision.status)
        assertTrue("degraded-but-executable vision stays clickable", ChatCapabilityPolicy.isClickable(vision))
        assertTrue("the degraded hint is set", vision.isDegraded)
    }

    @Test
    fun `vision reflects radar BLOCKED FAILED DISABLED PARTIAL UNKNOWN and DEPRECATED as honestly unavailable`() {
        listOf(
            OperationalCapabilityState.BLOCKED,
            OperationalCapabilityState.FAILED,
            OperationalCapabilityState.DISABLED,
            OperationalCapabilityState.PARTIAL,
            OperationalCapabilityState.UNKNOWN,
            OperationalCapabilityState.DEPRECATED
        ).forEach { state ->
            val resolved = ChatCapabilityPolicy.resolve(
                facts {
                    copy(
                        radarChecks = mapOf(
                            CapabilityType.VISION to radarCheck(
                                CapabilityType.VISION,
                                state,
                                "سبب الرادار الحقيقي لـ $state"
                            )
                        )
                    )
                }
            )
            val vision = resolved.first { it.key == ChatCapabilityKey.VISION_ANALYSIS }
            assertEquals(
                "a real non-operational radar state must show UNAVAILABLE ($state)",
                ChatCapabilityStatus.UNAVAILABLE,
                vision.status
            )
            assertEquals("the RADAR's rationale is surfaced ($state)", UiText.Raw("سبب الرادار الحقيقي لـ $state"), vision.reason)
            assertFalse(vision.isDegraded)
            assertFalse(ChatCapabilityPolicy.isClickable(vision))
        }
    }

    @Test
    fun `the search intelligence copy names the real pipeline - never an independent deep research`() {
        val resolved = ChatCapabilityPolicy.resolve(facts())
        val search = resolved.first { it.key == ChatCapabilityKey.SEARCH_INTELLIGENCE }
        // §9: the row presents the SEARCH INTELLIGENCE pipeline; it never
        // borrows "Deep Research" framing no independent workflow backs.
        // PHASE 3 (Wave 2): subtitle/title are resource-keyed — identity
        // pinned here; the deep-research honesty assertion (no borrowed
        // bigger feature name) is preserved on the RESOLVED text through
        // the AR default table in the bilingual suite.
        assertEquals("chat_cap_title_search_intelligence", (search.title as UiText.Res).key)
        assertEquals("chat_cap_subtitle_search_intelligence", (search.subtitle as UiText.Res).key)
    }

    // ------------------------------------------------------------------
    // CHAT FINAL CLOSURE (§10) — the effective responsive pane policy
    // ------------------------------------------------------------------

    @Test
    fun `medium at its lower bound downgrades the sessions pane to the sheet - chat is never squeezed`() {
        // A 600dp-class device: after the navigation rail (~80dp) the chat
        // shell measures ~520dp — a fixed 300dp pane would leave ~220dp of
        // chat (unusable). The policy downgrades honestly instead.
        val policy = ChatAdaptiveLayout.panePolicyFor(
            com.example.presentation.ui.navigation.NavWidthClass.MEDIUM,
            availableWidthDp = 520
        )
        assertFalse("no sessions pane beside a squeezed chat", policy.panes.sessionsPane)
        assertTrue("the sessions surface falls back to the sheet", policy.panes.sessionsSheet)
        assertTrue(policy.panes.headerSessionsButton)
        assertEquals(0, policy.sessionsPaneWidthDp)
        assertEquals(0, policy.contextPaneWidthDp)
    }

    @Test
    fun `medium with room hosts a clamped proportional sessions pane`() {
        val policy = ChatAdaptiveLayout.panePolicyFor(
            com.example.presentation.ui.navigation.NavWidthClass.MEDIUM,
            availableWidthDp = 700
        )
        assertTrue(policy.panes.sessionsPane)
        assertFalse(policy.panes.sessionsSheet)
        assertFalse(policy.panes.contextPane)
        // round(700 * 0.30) = 210 → clamped up to the pane's own 220 minimum.
        assertEquals(220, policy.sessionsPaneWidthDp)
        assertTrue(
            "the chat column keeps at least its usable minimum",
            700 - policy.sessionsPaneWidthDp >= ChatAdaptiveLayout.CHAT_MIN_WIDTH_DP
        )
    }

    @Test
    fun `medium near the upper bound keeps the proportional sessions pane`() {
        // An 839dp-class device: ~759dp of chat shell after the rail —
        // round(759 * 0.30) = 228dp of sessions, ~531dp of chat.
        val policy = ChatAdaptiveLayout.panePolicyFor(
            com.example.presentation.ui.navigation.NavWidthClass.MEDIUM,
            availableWidthDp = 759
        )
        assertTrue(policy.panes.sessionsPane)
        assertEquals(228, policy.sessionsPaneWidthDp)
        assertTrue(
            759 - policy.sessionsPaneWidthDp >= ChatAdaptiveLayout.CHAT_MIN_WIDTH_DP
        )
    }

    @Test
    fun `expanded at its lower bound drops the context pane first - sessions plus a usable chat`() {
        // An 840dp-class device: ~760dp after the rail. A fixed 300+280
        // panes would leave ~180dp of chat (broken). The policy keeps the
        // sessions pane + a usable chat; the context pane's content stays
        // reachable through the header's context sheet.
        val policy = ChatAdaptiveLayout.panePolicyFor(
            com.example.presentation.ui.navigation.NavWidthClass.EXPANDED,
            availableWidthDp = 760
        )
        assertTrue(policy.panes.sessionsPane)
        assertFalse("the context pane drops before the chat column does", policy.panes.contextPane)
        assertEquals(0, policy.contextPaneWidthDp)
        assertTrue(
            760 - policy.sessionsPaneWidthDp >= ChatAdaptiveLayout.CHAT_MIN_WIDTH_DP
        )
    }

    @Test
    fun `expanded with full room hosts all three panes with clamped widths`() {
        val policy = ChatAdaptiveLayout.panePolicyFor(
            com.example.presentation.ui.navigation.NavWidthClass.EXPANDED,
            availableWidthDp = 1120
        )
        assertTrue(policy.panes.sessionsPane)
        assertTrue(policy.panes.contextPane)
        // round(1120 * 0.22) = 246dp of context; sessions = round(874 * 0.30) = 262dp.
        assertEquals(246, policy.contextPaneWidthDp)
        assertEquals(262, policy.sessionsPaneWidthDp)
        assertTrue(
            1120 - policy.sessionsPaneWidthDp - policy.contextPaneWidthDp >=
                ChatAdaptiveLayout.CHAT_MIN_WIDTH_DP
        )
    }

    @Test
    fun `compact keeps the pure chat-first sheet topology at any width`() {
        val policy = ChatAdaptiveLayout.panePolicyFor(
            com.example.presentation.ui.navigation.NavWidthClass.COMPACT,
            availableWidthDp = 360
        )
        assertFalse(policy.panes.sessionsPane)
        assertTrue(policy.panes.sessionsSheet)
        assertFalse(policy.panes.contextPane)
        assertTrue(policy.panes.headerSessionsButton)
        assertEquals(0, policy.sessionsPaneWidthDp)
        assertEquals(0, policy.contextPaneWidthDp)
    }

    // ------------------------------------------------------------------
    // ARTIFACT CANVAS (§10): the artifact pane's LOWEST priority + honest
    // sheet fallback — the artifact never displaces the sessions/context
    // panes and never squeezes the chat column.
    // ------------------------------------------------------------------

    @Test
    fun `expanded artifact opens as a dedicated pane when the width is sufficient`() {
        // 1300dp: context 280 + sessions 300 leaves 720dp — the artifact's
        // 280 minimum beside a 440dp chat column fits honestly.
        val policy = ChatAdaptiveLayout.panePolicyFor(
            com.example.presentation.ui.navigation.NavWidthClass.EXPANDED,
            availableWidthDp = 1300,
            artifactActive = true
        )
        assertTrue("the artifact gets its dedicated pane", policy.panes.artifactPane)
        assertFalse("no sheet duplication when the pane exists", policy.panes.artifactSheet)
        assertEquals(280, policy.artifactPaneWidthDp)
        assertTrue(
            "the chat column keeps its usable minimum beside ALL three panes",
            1300 - policy.sessionsPaneWidthDp - policy.contextPaneWidthDp -
                policy.artifactPaneWidthDp >= ChatAdaptiveLayout.CHAT_MIN_WIDTH_DP
        )
    }

    @Test
    fun `expanded artifact falls back to a sheet before squeezing the chat`() {
        // 1120dp hosts sessions + context + a usable chat (the existing
        // 'full room' case) — but only 612dp remain: the artifact's 280
        // minimum would leave a 332dp chat (unusable). The artifact honestly
        // downgrades to the sheet; the sessions/context panes are untouched
        // (priority: sessions > context > artifact).
        val policy = ChatAdaptiveLayout.panePolicyFor(
            com.example.presentation.ui.navigation.NavWidthClass.EXPANDED,
            availableWidthDp = 1120,
            artifactActive = true
        )
        assertFalse("no artifact pane beside a squeezed chat", policy.panes.artifactPane)
        assertTrue("the artifact falls back to the sheet", policy.panes.artifactSheet)
        assertEquals(0, policy.artifactPaneWidthDp)
        assertTrue("sessions pane keeps its place", policy.panes.sessionsPane)
        assertTrue("context pane keeps its place", policy.panes.contextPane)
        assertEquals(246, policy.contextPaneWidthDp)
        assertEquals(262, policy.sessionsPaneWidthDp)
    }

    @Test
    fun `medium and compact artifacts always open as the sheet`() {
        val medium = ChatAdaptiveLayout.panePolicyFor(
            com.example.presentation.ui.navigation.NavWidthClass.MEDIUM,
            availableWidthDp = 700,
            artifactActive = true
        )
        assertFalse(medium.panes.artifactPane)
        assertTrue(medium.panes.artifactSheet)

        val compact = ChatAdaptiveLayout.panePolicyFor(
            com.example.presentation.ui.navigation.NavWidthClass.COMPACT,
            availableWidthDp = 400,
            artifactActive = true
        )
        assertFalse(compact.panes.artifactPane)
        assertTrue(compact.panes.artifactSheet)
    }

    @Test
    fun `without an active artifact no artifact surface exists at any width`() {
        val policy = ChatAdaptiveLayout.panePolicyFor(
            com.example.presentation.ui.navigation.NavWidthClass.EXPANDED,
            availableWidthDp = 1300,
            artifactActive = false
        )
        assertFalse(policy.panes.artifactPane)
        assertFalse(policy.panes.artifactSheet)
        assertEquals(0, policy.artifactPaneWidthDp)
    }

    // ------------------------------------------------------------------
    // PHASE 6 (P6-D01): the RESTORED 420dp chat-minimum guard. The constant
    // had drifted to 360dp below its documented CHAT-FINAL-CLOSURE §7
    // contract ("a guaranteed usable chat column ≥ CHAT_MIN_WIDTH_DP =
    // 420dp"); Phase 6 restores it and these boundary pins hold the exact
    // edges: a sessions pane may exist ONLY where it leaves the chat its
    // 420dp, and at the boundary the pane shrinks to the chat's spare
    // capacity rather than squeezing it.
    // ------------------------------------------------------------------

    @Test
    fun `the chat minimum is the documented 420dp guard`() {
        assertEquals(
            "CHAT-FINAL-CLOSURE §7: the guaranteed usable chat column is 420dp",
            420,
            ChatAdaptiveLayout.CHAT_MIN_WIDTH_DP
        )
    }

    @Test
    fun `medium below the 420 guard downgrades the sessions pane to the sheet`() {
        // 639dp available: 220 (sessions min) + 420 (chat min) = 640 — one
        // dp short: the pane must NOT exist.
        val below = ChatAdaptiveLayout.panePolicyFor(
            com.example.presentation.ui.navigation.NavWidthClass.MEDIUM,
            availableWidthDp = 639
        )
        assertFalse(below.panes.sessionsPane)
        assertTrue(below.panes.sessionsSheet)
        assertEquals(0, below.sessionsPaneWidthDp)
    }

    @Test
    fun `medium at the 420 guard boundary hosts the sessions pane at its minimum`() {
        // 640dp available: EXACTLY the sum — the pane exists at its 220
        // minimum and the chat keeps its full 420.
        val at = ChatAdaptiveLayout.panePolicyFor(
            com.example.presentation.ui.navigation.NavWidthClass.MEDIUM,
            availableWidthDp = 640
        )
        assertTrue(at.panes.sessionsPane)
        assertEquals(220, at.sessionsPaneWidthDp)
        assertEquals(
            "the chat column keeps EXACTLY its guaranteed minimum",
            420,
            640 - at.sessionsPaneWidthDp
        )
    }

    @Test
    fun `the proportional clamp shrinks the pane before the chat drops below 420`() {
        // 700dp: proportional 30% = 210 → the pane's 220 minimum applies; a
        // width whose proportional share would squeeze the chat (e.g. a max
        // clamp) shrinks the pane to available − 420 instead.
        val policy = ChatAdaptiveLayout.panePolicyFor(
            com.example.presentation.ui.navigation.NavWidthClass.MEDIUM,
            availableWidthDp = 660
        )
        assertTrue(policy.panes.sessionsPane)
        assertTrue(
            "the chat never falls below its guarantee",
            660 - policy.sessionsPaneWidthDp >= ChatAdaptiveLayout.CHAT_MIN_WIDTH_DP
        )
    }

    // ------------------------------------------------------------------
    // PHASE 6 (§8.3 — the unified studio header's mode policy): the PURE
    // resolver. FOCUS when the IME inset is open OR the measured column is
    // short; FULL otherwise. A hardware keyboard contributes NO ime inset,
    // so its panes/header never collapse for it (§8.4's matrix).
    // ------------------------------------------------------------------

    @Test
    fun `header mode is FULL on a tall column with no IME`() {
        assertEquals(
            ChatAdaptiveLayout.StudioHeaderMode.FULL,
            ChatAdaptiveLayout.studioHeaderModeFor(imeBottomPx = 0, chatColumnHeightDp = 800)
        )
    }

    @Test
    fun `header mode is FOCUS whenever the IME inset is open`() {
        assertEquals(
            ChatAdaptiveLayout.StudioHeaderMode.FOCUS,
            ChatAdaptiveLayout.studioHeaderModeFor(imeBottomPx = 1, chatColumnHeightDp = 800)
        )
        assertEquals(
            ChatAdaptiveLayout.StudioHeaderMode.FOCUS,
            ChatAdaptiveLayout.studioHeaderModeFor(imeBottomPx = 780, chatColumnHeightDp = 800)
        )
    }

    @Test
    fun `header mode is FOCUS on a short window even with no IME`() {
        // Short windows/landscape/split-screen: below the measured threshold
        // the header yields its second line to the conversation.
        assertEquals(
            ChatAdaptiveLayout.StudioHeaderMode.FOCUS,
            ChatAdaptiveLayout.studioHeaderModeFor(imeBottomPx = 0, chatColumnHeightDp = 479)
        )
        assertEquals(
            ChatAdaptiveLayout.StudioHeaderMode.FULL,
            ChatAdaptiveLayout.studioHeaderModeFor(imeBottomPx = 0, chatColumnHeightDp = 480)
        )
    }

    @Test
    fun `a hardware keyboard contributes no IME inset - the header stays FULL`() {
        // §8.4: hardware keyboard must NOT be treated as an open IME —
        // insets.ime is 0 while a physical keyboard is attached.
        assertEquals(
            ChatAdaptiveLayout.StudioHeaderMode.FULL,
            ChatAdaptiveLayout.studioHeaderModeFor(imeBottomPx = 0, chatColumnHeightDp = 600)
        )
    }
}
