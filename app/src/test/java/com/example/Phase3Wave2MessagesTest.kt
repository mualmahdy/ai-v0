package com.example

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import com.example.presentation.state.UiText
import com.example.presentation.state.UiTextCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale

/**
 * ============================================================================
 * Phase3Wave2MessagesTest — the WAVE-2 VM/state bilingual contract (D-16)
 * ============================================================================
 *
 * The wave-2 "resource identifier in state + resolve at display" pattern
 * (StudioViewModel / ChatCapabilities / ConversationTimeline state) must
 * resolve to the CORRECT Arabic and English presentation from ONE state
 * value: the message identity ([UiText.Res] key + args) is written once by
 * the ViewModel; the Presentation layer resolves it against the effective
 * display locale. These tests resolve the SAME state through both locale
 * contexts and pin both renderings.
 *
 * Also pinned here: the DURABLE envelope codec (UiTextCodec) — a Res
 * message round-trips through the durable timeline-event string columns
 * with its identity and typed args intact (schema-preserving), while any
 * legacy plain-text row decodes as [UiText.Raw] and renders verbatim.
 */
@RunWith(RobolectricTestRunner::class)
class Phase3Wave2MessagesTest {

    private val appContext: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun contextFor(locale: Locale): Context =
        appContext.createConfigurationContext(Configuration().apply { setLocale(locale) })

    private val arContext get() = contextFor(Locale("ar"))
    private val enContext get() = contextFor(Locale("en"))

    private fun id(name: String): Int {
        val resId = appContext.resources.getIdentifier(name, "string", appContext.packageName)
        assertTrue("the table must define '$name'", resId != 0)
        return resId
    }

    private fun ar(name: String, vararg args: Any): String =
        if (args.isEmpty()) arContext.getString(id(name))
        else arContext.getString(id(name), *args)

    private fun en(name: String, vararg args: Any): String =
        if (args.isEmpty()) enContext.getString(id(name))
        else enContext.getString(id(name), *args)

    private fun res(name: String, args: List<Any> = emptyList()) = UiText.Res(name, args)

    // ------------------------------------------------------------------
    // 1. The SAME state value resolves to the correct AR and EN text
    // ------------------------------------------------------------------

    @Test
    fun `one StudioViewModel state value resolves to both correct locales`() {
        // A state message the VM writes once (no workspace to save):
        val message = res("chat_vm_save_no_workspace")
        assertEquals("لا مساحة عمل نشطة لحفظ النتيجة كمخرج.", arContext.getString(id("chat_vm_save_no_workspace")))
        assertEquals(
            "There is no active workspace to save the result as an output.",
            enContext.getString(id("chat_vm_save_no_workspace"))
        )
        assertNotEquals(message.key, "") // identity carries; locale resolves below.
    }

    @Test
    fun `one capability-unavailable reason resolves to both correct locales`() {
        val reason = res("chat_cap_reason_attach_no_project")
        assertTrue(
            arContext.getString(id(reason.key)).contains("مشروعاً نشطاً")
        )
        assertTrue(
            enContext.getString(id(reason.key)).contains("active project")
        )
    }

    @Test
    fun `one capability hub title resolves to both correct locales`() {
        val title = res("chat_cap_title_attach_file")
        assertEquals("إرفاق ملف", arContext.getString(id(title.key)))
        assertEquals("Attach a file", enContext.getString(id(title.key)))
    }

    @Test
    fun `one timeline step label resolves to both correct locales with its real content`() {
        val step = res("chat_tl_step_tool", listOf("http_fetch"))
        assertEquals("أداة: http_fetch", ar("chat_tl_step_tool", "http_fetch"))
        assertEquals("Tool: http_fetch", en("chat_tl_step_tool", "http_fetch"))
        assertEquals(listOf<Any>("http_fetch"), step.args)
    }

    @Test
    fun `one capability-result summary resolves to both correct locales with its count`() {
        val summary = res("chat_capres_knowledge_retrieved", listOf(3))
        // The AR rendering formats the Int through the locale's own digit
        // system (Arabic-Indic) — the identity is in the state, the digits
        // follow the DISPLAY locale.
        assertTrue(ar("chat_capres_knowledge_retrieved", 3).startsWith("تم استرجاع"))
        assertTrue(ar("chat_capres_knowledge_retrieved", 3).any { it in '٠'..'٩' })
        assertEquals("Retrieved 3 relevant passages.", en("chat_capres_knowledge_retrieved", 3))
        assertEquals(listOf<Any>(3), summary.args)
    }

    @Test
    fun `the default assistant name resolves to both locales`() {
        assertEquals("المساعد", arContext.getString(id("chat_vm_default_agent")))
        assertEquals("Assistant", enContext.getString(id("chat_vm_default_agent")))
    }

    @Test
    fun `the joined scope-switch notice resolves part by part in both locales`() {
        // The scope-switch banner is a Joined message of resource-keyed parts —
        // each part must resolve in both locales (the composer joins them).
        val banner = UiText.Joined(
            listOf(
                res("chat_vm_scope_workspace_switched"),
                res("chat_vm_scope_project_switched")
            )
        )
        val parts = (banner as UiText.Joined).parts
        assertEquals(2, parts.size)
        assertTrue(arContext.getString(id("chat_vm_scope_workspace_switched")).isNotEmpty())
        assertTrue(enContext.getString(id("chat_vm_scope_workspace_switched")).isNotEmpty())
    }

    // ------------------------------------------------------------------
    // 2. The durable envelope codec (UiTextCodec)
    // ------------------------------------------------------------------

    @Test
    fun `a Res message round-trips through the durable column with identity and args`() {
        val original = res("chat_capres_search_title", listOf("query-text"))
        val encoded = UiTextCodec.encode(original)
        val decoded = UiTextCodec.decode(encoded)
        assertEquals(original, decoded)
        assertEquals(listOf<Any>("query-text"), (decoded as UiText.Res).args)
    }

    @Test
    fun `a typed Int arg survives the round-trip as an Int`() {
        val original = res("chat_capres_knowledge_retrieved", listOf(2))
        val decoded = UiTextCodec.decode(UiTextCodec.encode(original))
        assertEquals(2, (decoded as UiText.Res).args.single())
        // AND the arg still formats through the localized resource:
        assertEquals("Retrieved 2 relevant passages.", en("chat_capres_knowledge_retrieved", 2))
    }

    @Test
    fun `a legacy plain-text row decodes as Raw and renders verbatim`() {
        val legacy = "بحث ذكي: استعلام قديم"
        val decoded = UiTextCodec.decode(legacy)
        assertEquals(UiText.Raw(legacy), decoded)
    }

    @Test
    fun `null decodes to null and Raw encodes verbatim`() {
        assertNull(UiTextCodec.decode(null))
        assertEquals("raw text", UiTextCodec.encode(UiText.Raw("raw text")))
    }

    @Test
    fun `a malformed envelope falls back to verbatim Raw`() {
        // The envelope's field separator is the NUL char; a field whose
        // type tag does not parse (i + "NaN") makes the WHOLE value
        // non-envelope — rendered verbatim, never half-decoded.
        val malformed = "@@uires@@key i\u0000NaN"
        assertEquals(UiText.Raw(malformed), UiTextCodec.decode(malformed))
    }

    @Test
    fun `marker collision - plain text beginning with the marker decodes verbatim`() {
        // COLLISION GUARD (the envelope terminates with NUL): honest
        // user/provider/tool text that merely happens to BEGIN with the
        // marker has no terminator and no NUL structure — it must decode
        // as Raw (verbatim, marker included), NEVER as a Res envelope.
        val collision = "@@uires@@some honest text that is not an envelope"
        assertEquals(UiText.Raw(collision), UiTextCodec.decode(collision))
    }

    @Test
    fun `marker collision - key-like single token without the terminator decodes verbatim`() {
        // The hardest collision case: the trailing text IS a plausible
        // resource-key shape — without the terminating NUL it is still
        // NOT an envelope we wrote, and it renders verbatim.
        val collision = "@@uires@@chat_vm_default_agent"
        assertEquals(UiText.Raw(collision), UiTextCodec.decode(collision))
    }

    @Test
    fun `a no-arg Res round-trips through the terminator`() {
        val original = res("chat_vm_default_agent")
        val decoded = UiTextCodec.decode(UiTextCodec.encode(original))
        assertEquals(original, decoded)
        assertEquals(emptyList<Any>(), (decoded as UiText.Res).args)
    }

    @Test
    fun `String and Int args - the types the integration passes - round-trip typed`() {
        // String args (tool names, draft names, compact() counts-as-text):
        val withStrings = res("chat_capvm_attach_delete_failed", listOf("report.pdf"))
        val decodedStrings = UiTextCodec.decode(UiTextCodec.encode(withStrings)) as UiText.Res
        assertEquals(listOf<Any>("report.pdf"), decodedStrings.args)
        // Int args (retrieved-passage / search-result counts):
        val withInt = res("chat_capres_knowledge_retrieved", listOf(12))
        val decodedInt = UiTextCodec.decode(UiTextCodec.encode(withInt)) as UiText.Res
        assertEquals(12, decodedInt.args.single())
    }

    @Test
    fun `Long and Double args round-trip typed - the codec's closed numeric tag set`() {
        // Not currently passed by the integration, but the codec's tag set
        // (i/l/d/s) explicitly supports them — pinned so the typed identity
        // cannot regress. No ARBITRARY numeric support is claimed: other
        // types take the stringified fallback by design.
        val withLong = res("chat_capres_knowledge_retrieved", listOf(5L))
        assertEquals(5L, (UiTextCodec.decode(UiTextCodec.encode(withLong)) as UiText.Res).args.single())
        val withDouble = res("chat_capres_knowledge_retrieved", listOf(1.5))
        assertEquals(1.5, (UiTextCodec.decode(UiTextCodec.encode(withDouble)) as UiText.Res).args.single())
    }

    // ------------------------------------------------------------------
    // 3. The wave-2 key table resolves in BOTH locales (the D-12 rule for
    //    this wave's surfaces: the second locale ships with the wave).
    // ------------------------------------------------------------------

    @Test
    fun `every wave-2 VM-state key resolves in both locales and is genuinely translated`() {
        val keys = listOf(
            // Studio channel messages (chat_vm_*)
            "chat_vm_save_no_workspace", "chat_vm_save_needs_project",
            "chat_vm_save_no_text", "chat_vm_save_failed", "chat_vm_save_no_result",
            "chat_vm_saved_banner", "chat_vm_version_save_failed", "chat_vm_version_saved",
            "chat_vm_rollback_failed", "chat_vm_rollback_done", "chat_vm_mode_switch_blocked",
            "chat_vm_model_persist_noop", "chat_vm_model_persist_failed",
            "chat_vm_session_other_project", "chat_vm_session_open_failed",
            "chat_vm_turn_persist_failed", "chat_vm_execution_cancelled",
            "chat_vm_prompt_needed_with_attachments", "chat_vm_agent_mode_needs_agent",
            "chat_vm_attach_prep_failed", "chat_vm_attach_retry_prep_failed",
            "chat_vm_execution_no_session", "chat_vm_processing_unexpected",
            "chat_vm_execution_no_terminal", "chat_vm_capability_persist_failed",
            "chat_vm_approval_tool_action", "chat_vm_approval_persist_failed",
            "chat_vm_approval_approve_failed", "chat_vm_approval_reject_failed",
            "chat_vm_grants_unavailable", "chat_vm_grant_no_pending",
            "chat_vm_grant_always_done", "chat_vm_grant_already_rejected",
            "chat_vm_grant_expired", "chat_vm_grant_failed",
            "chat_vm_approval_decision_persist_failed", "chat_vm_retry_busy",
            "chat_vm_retry_no_approval", "chat_vm_retry_not_approved",
            "chat_vm_retry_no_message", "chat_vm_targeted_busy",
            "chat_vm_default_agent", "chat_vm_export_no_artifact",
            "chat_vm_export_no_workspace", "chat_vm_export_read_failed",
            "chat_vm_preview_cannot_scope", "chat_vm_preview_read_failed",
            "chat_vm_preview_truncated_note", "chat_vm_artifact_edit_request",
            "chat_vm_attachment_no_artifact_record", "chat_vm_attachment_record_not_found",
            "chat_vm_scope_workspace_switched", "chat_vm_scope_project_switched",
            "chat_vm_scope_execution_detached", "chat_vm_scope_new_conversation",
            // Capability hub (chat_cap_*)
            "chat_cap_cat_files", "chat_cap_cat_search", "chat_cap_cat_media", "chat_cap_cat_creation",
            "chat_cap_template_document", "chat_cap_template_code",
            "chat_cap_reason_image_gen", "chat_cap_reason_speech", "chat_cap_reason_camera",
            "chat_cap_reason_screen_share", "chat_cap_reason_result_to_artifact",
            "chat_cap_reason_no_active_llm", "chat_cap_reason_vision_planned",
            "chat_cap_reason_attach_no_project", "chat_cap_reason_folder_import_missing",
            "chat_cap_reason_knowledge_empty", "chat_cap_reason_search_no_provider",
            "chat_cap_reason_skills_none", "chat_cap_reason_tools_none",
            "chat_cap_reason_mcp_none", "chat_cap_reason_mcp_unhealthy",
            // Timeline (chat_tl_*)
            "chat_tl_step_replanned", "chat_tl_step_done", "chat_tl_step_action_failed",
            "chat_tl_step_tool", "chat_tl_step_tool_result", "chat_tl_step_degraded",
            "chat_tl_step_failed", "chat_tl_step_nonfatal", "chat_tl_rate_limit",
            "chat_tl_token_label", "chat_tl_pending_summary",
            // Capability VM channel (chat_capvm_*) and results (chat_capres_*)
            "chat_capvm_attach_scope_failed", "chat_capvm_attach_scope_failed_t",
            "chat_capvm_attach_import_failed", "chat_capvm_attach_cancelled",
            "chat_capvm_folder_scope_failed", "chat_capvm_folder_scope_failed_t",
            "chat_capvm_folder_import_failed", "chat_capvm_folder_cancelled",
            "chat_capvm_attach_delete_failed", "chat_capvm_attach_delete_failed_fallback",
            "chat_capvm_mcp_discover_failed",
            "chat_capres_search_title", "chat_capres_search_no_results",
            "chat_capres_search_no_results_sources", "chat_capres_search_no_results_sources_fallback",
            "chat_capres_search_degraded", "chat_capres_search_degraded_fallback",
            "chat_capres_search_found", "chat_capres_search_failed",
            "chat_capres_knowledge_title", "chat_capres_knowledge_no_chunks",
            "chat_capres_knowledge_truncated", "chat_capres_knowledge_retrieved",
            "chat_capres_knowledge_failed", "chat_capres_tool_success",
            "chat_capres_tool_degraded", "chat_capres_tool_failed", "chat_capres_invoke_failed"
        )
        keys.forEach { key ->
            val arabic = arContext.getString(id(key))
            val english = enContext.getString(id(key))
            assertTrue("'$key' must resolve non-empty in AR", arabic.isNotEmpty())
            assertTrue("'$key' must resolve non-empty in EN", english.isNotEmpty())
            assertNotEquals(
                "'$key' must carry a real EN translation (got the AR fallback: '$english')",
                arabic,
                english
            )
        }
    }
}
