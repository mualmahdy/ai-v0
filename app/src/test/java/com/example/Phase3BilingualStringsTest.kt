package com.example

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale

/**
 * ============================================================================
 * Phase3BilingualStringsTest — the AR/EN resource parity contract
 * (Phase 3 — D-16 / D-12)
 * ============================================================================
 *
 * English is a FULLY supported UI language (D-16), so the bilingual contract
 * must hold per-surface exactly where the extraction waves landed:
 *
 *  - every PHASE-3 key (the language-selection UI, the display-format
 *    placeholders, the shell/AppLock extraction) resolves in BOTH locales,
 *    and is genuinely translated (AR != EN) EXCEPT the documented endonym
 *    rule (العربية / English render as their OWN names in both locales);
 *  - every WAVE-1 shell key translated in this wave (the pre-existing keys
 *    consumed by the shell surfaces + the Settings language category)
 *    resolves in BOTH locales — the D-12 rule honored per surface: an
 *    extracted surface's second-locale resources ship WITH its wave;
 *  - every WAVE-2 chat key (the studio cluster) resolves in BOTH locales and
 *    is genuinely translated (test 5) — the D-12 rule for the chat wave;
 *  - every string that carries positional format arguments in ONE locale
 *    carries the SAME argument set in the other (a mixed-argument copy
 *    would crash or garble at runtime);
 *  - the honest unknown placeholder (value_unknown) exists in both locales —
 *    the null-display contract of the formatting layer's Compose seam.
 */
@RunWith(RobolectricTestRunner::class)
class Phase3BilingualStringsTest {

    private val appContext: Context
        get() = ApplicationProvider.getApplicationContext()

    /** A context whose resource resolution pins the given locale. */
    private fun contextFor(locale: Locale): Context =
        appContext.createConfigurationContext(Configuration().apply { setLocale(locale) })

    // values/ IS the Arabic default; an explicit non-en locale guarantees the
    // default table (never values-en).
    private val arContext get() = contextFor(Locale("ar"))
    private val enContext get() = contextFor(Locale("en"))

    private fun id(name: String): Int =
        appContext.resources.getIdentifier(name, "string", appContext.packageName)

    private fun ar(name: String): String {
        val resId = id(name)
        assertTrue("the AR default table must define '$name'", resId != 0)
        return arContext.getString(resId)
    }

    private fun en(name: String): String {
        val resId = id(name)
        assertTrue("the EN table must define '$name'", resId != 0)
        return enContext.getString(resId)
    }

    // ------------------------------------------------------------------
    // 1. The PHASE-3 contract keys (values/strings_phase3.xml + values-en)
    // ------------------------------------------------------------------

    private val phase3Keys = listOf(
        // Shared display-format strings (OD-06).
        "value_unknown",
        "file_size_unit_b", "file_size_unit_kb", "file_size_unit_mb", "file_size_unit_gb",
        // Language selection (OD-05 — the Settings category).
        "settings_language_title", "settings_language_current",
        "settings_language_system", "settings_language_system_desc",
        "settings_language_arabic", "settings_language_arabic_desc",
        "settings_language_english", "settings_language_english_desc",
        "settings_language_switch_note",
        // Wave 1: the shell (MainAppScreen + the shared components).
        "action_cancel", "action_create",
        "shell_bootstrap_failed", "shell_bootstrap_phase", "shell_bootstrap_retry",
        "shell_bootstrap_restart_hint",
        "shell_create_workspace", "shell_dialog_workspace_name_label",
        "shell_dialog_workspace_desc_label", "shell_dialog_create_workspace_body",
        "shell_banner_dismiss", "shell_workspace_switcher_cd",
        "shell_settings_cd", "shell_banner_title",
        // MainActivity's AppLock availability hints.
        "applock_hint_none_enrolled", "applock_hint_no_hardware",
        "applock_hint_hardware_unavailable", "applock_hint_unsupported"
    )

    /** The endonym rule: these render as their OWN names in BOTH locales. */
    private val intentionallyIdentical = setOf(
        "settings_language_arabic",   // العربية everywhere
        "settings_language_english"   // English everywhere
    )

    @Test
    fun `every PHASE-3 key resolves in both locales and is genuinely translated`() {
        phase3Keys.forEach { key ->
            val arabic = ar(key)
            val english = en(key)
            assertTrue("'$key' must resolve non-empty in AR", arabic.isNotEmpty())
            assertTrue("'$key' must resolve non-empty in EN", english.isNotEmpty())
            if (key !in intentionallyIdentical) {
                assertNotEquals(
                    "'$key' must carry a real EN translation (got the AR fallback: '$english')",
                    arabic,
                    english
                )
            }
        }
    }

    @Test
    fun `the endonym rule - العربية and English render as their own names in both locales`() {
        assertEquals("العربية", ar("settings_language_arabic"))
        assertEquals("العربية", en("settings_language_arabic"))
        assertEquals("English", ar("settings_language_english"))
        assertEquals("English", en("settings_language_english"))
    }

    // ------------------------------------------------------------------
    // 2. The WAVE-1 shell translation (the pre-existing keys consumed by the
    //    shell surfaces + the Settings language category — D-12: the
    //    extracted surface's EN resources ship with its wave)
    // ------------------------------------------------------------------

    private val wave1ShellKeys = listOf(
        // The ONE destination taxonomy (TopLevelDestinations).
        "nav_home", "nav_chat", "nav_projects", "nav_activity", "nav_more",
        // Top bar (workspace switcher + status chip).
        "topbar_workspace_fallback", "topbar_active_intelligence",
        "topbar_no_active_intelligence", "topbar_enabled_resources",
        "topbar_no_project", "topbar_project_subtitle",
        // Shell chrome affordances (Step 2 components).
        "bottom_nav_hide", "bottom_nav_recall",
        "sidebar_collapse", "sidebar_expand", "sidebar_compact_presentation",
        // PHASE 4 RESPONSIVE WORKSPACE: the drawer / overlay / hidden
        // affordances (the same shell-chrome family — bilingual parity is
        // part of the wave's contract).
        "sidebar_hide",
        "sidebar_drawer_open", "sidebar_drawer_close", "sidebar_drawer_dock",
        "secondary_panel_open", "secondary_panel_hide",
        "secondary_panel_overlay_close", "overlay_scrim_close",
        // Secondary panel.
        "secondary_panel_workspace", "secondary_panel_project", "secondary_panel_no_project",
        "secondary_panel_current_screen", "secondary_panel_context_section",
        "secondary_panel_pinned_section", "secondary_panel_pinned_empty",
        "secondary_panel_expand", "secondary_panel_collapse",
        // Navigation settings (the frozen three modes, D-14).
        "navigation_mode_title", "nav_mode_bottom", "nav_mode_bottom_desc",
        "nav_mode_side", "nav_mode_side_desc", "nav_mode_adaptive", "nav_mode_adaptive_desc",
        "navigation_lock_taskbar", "navigation_lock_taskbar_summary",
        "navigation_primary_collapse", "navigation_primary_collapse_summary",
        "navigation_secondary_enable", "navigation_secondary_enable_summary",
        "navigation_secondary_collapse", "navigation_secondary_collapse_summary",
        // "More" — PHASE 6 (§P6-2): the FIVE hubs and their cards (the
        // D-15 surface re-IA'd from three groups; the entry cards keep
        // their keys, the Budget entry and the Activity shortcut are new).
        "more_group_knowledge_files", "more_group_knowledge_files_hint",
        "more_group_intelligence_resources", "more_group_intelligence_resources_hint",
        "more_group_governance_usage", "more_group_governance_usage_hint",
        "more_group_monitoring_system", "more_group_monitoring_system_hint",
        "more_group_app_settings", "more_group_app_settings_hint",
        "more_group_count_cd",
        "more_stats_enabled", "more_stats_registered", "more_stats_providers",
        "more_tasks_title", "more_tasks_desc", "more_files_title", "more_files_desc",
        "more_knowledge_title", "more_knowledge_desc", "more_providers_title",
        "more_providers_desc", "more_decision_title", "more_decision_desc",
        "more_radar_title", "more_radar_desc", "more_explorer_title", "more_explorer_desc",
        "more_governance_title", "more_governance_desc", "more_health_title",
        "more_health_desc", "more_extensions_title", "more_extensions_desc",
        "more_settings_title", "more_settings_desc",
        "more_budget_title", "more_budget_desc",
        "more_activity_shortcut_title", "more_activity_shortcut_desc",
        "more_search_hint", "more_search_empty",
        // The Settings surface touched by the language category (3.3).
        "settings_cat_account", "settings_cat_account_honest",
        "settings_cat_privacy", "settings_cat_privacy_body",
        "settings_cat_privacy_screenshot_title", "settings_cat_privacy_screenshot_label",
        "settings_cat_privacy_screenshot_hint", "settings_cat_privacy_lock_title",
        "settings_cat_privacy_lock_summary", "settings_cat_privacy_lock_ready",
        "settings_cat_privacy_lock_not_ready", "settings_cat_privacy_lock_mode_immediate",
        "settings_cat_privacy_lock_mode_timeout", "settings_cat_privacy_lock_instant_note",
        "settings_cat_privacy_lock_timeout_label", "settings_cat_privacy_lock_timeout_s30",
        "settings_cat_privacy_lock_timeout_m1", "settings_cat_privacy_lock_timeout_m5",
        "settings_cat_privacy_lock_timeout_m15",
        "settings_cat_appearance", "settings_cat_appearance_theme_title",
        "settings_cat_appearance_theme_system", "settings_cat_appearance_theme_light",
        "settings_cat_appearance_theme_dark",
        "settings_cat_navigation", "settings_cat_language", "settings_cat_chat_ai",
        "settings_cat_network", "settings_cat_workspace",
        "settings_cat_budget", "settings_cat_budget_body", "settings_cat_budget_open",
        "settings_cat_budget_open_ledger",
        "settings_cat_providers", "settings_cat_providers_body", "settings_cat_providers_open",
        "settings_cat_tools", "settings_cat_tools_body", "settings_cat_tools_open",
        "settings_cat_data", "settings_cat_data_honest", "settings_cat_about"
    )

    @Test
    fun `every WAVE-1 shell key carries a real EN translation`() {
        wave1ShellKeys.forEach { key ->
            val arabic = ar(key)
            val english = en(key)
            assertTrue("'$key' must resolve non-empty in AR", arabic.isNotEmpty())
            assertTrue(
                "'$key' must carry a real EN translation (got the AR fallback: '$english')",
                arabic.isNotEmpty() && english.isNotEmpty() && arabic != english
            )
        }
    }

    // ------------------------------------------------------------------
    // 3. Format-argument parity across the WHOLE table (a mixed-argument
    //    copy would crash or garble at runtime)
    // ------------------------------------------------------------------

    private val placeholderPattern = Regex("%\\d+\\$[sdf]")

    private fun placeholders(text: String): Set<String> =
        placeholderPattern.findAll(text).map { it.value }.toSet()

    @Test
    fun `every string with positional format arguments keeps the SAME argument set in both locales`() {
        // Every key visible to this build (R reflection over the merged
        // string table), checked in both directions.
        val fieldNames = com.example.R.string::class.java.fields.map { it.name }
        assertTrue("the merged string table must not be empty", fieldNames.isNotEmpty())
        fieldNames.forEach { name ->
            val resId = id(name)
            if (resId == 0) return@forEach // not a localized string key
            val arabic = arContext.getString(resId)
            val english = enContext.getString(resId)
            val arArgs = placeholders(arabic)
            val enArgs = placeholders(english)
            assertTrue(
                "'$name' mixes format arguments between locales (AR $arArgs vs EN $enArgs)",
                arArgs == enArgs
            )
        }
    }

    // ------------------------------------------------------------------
    // 4. The honest unknown placeholder (the formatting seam's null
    //    contract renders it — never a fabricated zero)
    // ------------------------------------------------------------------

    @Test
    fun `the unknown-value placeholder exists and is localized in both locales`() {
        val arabic = ar("value_unknown")
        val english = en("value_unknown")
        assertTrue(arabic.isNotEmpty())
        assertTrue(english.isNotEmpty())
        assertNotEquals(arabic, english)
        // No fabricated zero in the placeholder itself.
        assertTrue(!arabic.contains("0"))
        assertTrue(!english.contains("0"))
    }

    // ------------------------------------------------------------------
    // 5. WAVE 2 (the studio cluster) — D-12 per-surface rule: the extracted
    //    chat surfaces' EN resources ship WITH the wave. Every chat_* key
    //    resolves in BOTH locales and carries a real EN translation (none
    //    of the wave-2 keys is an intentional endonym/identical pair).
    // ------------------------------------------------------------------

    @Test
    fun `every WAVE-2 chat key resolves in both locales and is genuinely translated`() {
        val fieldNames = com.example.R.string::class.java.fields.map { it.name }
        val chatKeys = fieldNames.filter { it.startsWith("chat_") }
        assertTrue(
            "the wave-2 studio-cluster table must be present (found ${chatKeys.size} chat_* keys)",
            chatKeys.size >= 250
        )
        chatKeys.forEach { name ->
            val resId = id(name)
            assertTrue("'$name' must be a string resource", resId != 0)
            val arabic = arContext.getString(resId)
            val english = enContext.getString(resId)
            assertTrue("'$name' must resolve non-empty in AR", arabic.isNotEmpty())
            assertTrue("'$name' must resolve non-empty in EN", english.isNotEmpty())
            assertNotEquals(
                "'$name' must carry a real EN translation (got the AR fallback: '$english')",
                arabic,
                english
            )
        }
    }

    // ------------------------------------------------------------------
    // 6. WAVE 3 (the execution/budget/governance cluster) — D-12
    //    per-surface rule: every exd_/budget_/gov_ key resolves in BOTH
    //    locales and carries a real EN translation (protocol-code display
    //    labels included; none is an intentional endonym pair).
    // ------------------------------------------------------------------

    // ------------------------------------------------------------------
    // 7. WAVE 4 (the nine-domain surfaces + the closure batch) — D-12
    //    per-surface rule: every dec_/exp_/rad_/ext_/files_/tasks_/know_/
    //    set_/act_/proj_/applock_gate_ key (Decision / WorkspaceExplorer /
    //    Radar / Extensions / Files / Tasks / Knowledge / Settings /
    //    Activity / Projects / AppLock) resolves in BOTH locales and carries
    //    a real EN translation.
    // ------------------------------------------------------------------

    @Test
    fun `every WAVE-4 key resolves in both locales and is genuinely translated`() {
        val fieldNames = com.example.R.string::class.java.fields.map { it.name }
        val wave4Keys = fieldNames.filter {
            it.startsWith("dec_") || it.startsWith("exp_") || it.startsWith("rad_") ||
                it.startsWith("ext_") || it.startsWith("files_") || it.startsWith("tasks_") ||
                it.startsWith("know_") || it.startsWith("set_") || it.startsWith("act_") ||
                it.startsWith("proj_") || it.startsWith("applock_gate_")
        }
        assertTrue(
            "the wave-4 table must be present (found ${wave4Keys.size} wave-4 keys)",
            wave4Keys.size >= 420
        )
        wave4Keys.forEach { name ->
            val resId = id(name)
            assertTrue("'$name' must be a string resource", resId != 0)
            val arabic = arContext.getString(resId)
            val english = enContext.getString(resId)
            assertTrue("'$name' must resolve non-empty in AR", arabic.isNotEmpty())
            assertTrue("'$name' must resolve non-empty in EN", english.isNotEmpty())
            assertNotEquals(
                "'$name' must carry a real EN translation (got the AR fallback: '$english')",
                arabic,
                english
            )
        }
    }

    // ------------------------------------------------------------------
    // 6. WAVE 3 (the execution/budget/governance cluster) — D-12
    //    per-surface rule: every exd_/budget_/gov_ key resolves in BOTH
    //    locales and carries a real EN translation (protocol-code display
    //    labels included; none is an intentional endonym pair).
    // ------------------------------------------------------------------

    @Test
    fun `every WAVE-3 key resolves in both locales and is genuinely translated`() {
        val fieldNames = com.example.R.string::class.java.fields.map { it.name }
        val wave3Keys = fieldNames.filter { it.startsWith("exd_") || it.startsWith("budget_") || it.startsWith("gov_") }
        assertTrue(
            "the wave-3 table must be present (found ${wave3Keys.size} exd_/budget_/gov_ keys)",
            wave3Keys.size >= 80
        )
        wave3Keys.forEach { name ->
            val resId = id(name)
            assertTrue("'$name' must be a string resource", resId != 0)
            val arabic = arContext.getString(resId)
            val english = enContext.getString(resId)
            assertTrue("'$name' must resolve non-empty in AR", arabic.isNotEmpty())
            assertTrue("'$name' must resolve non-empty in EN", english.isNotEmpty())
            assertNotEquals(
                "'$name' must carry a real EN translation (got the AR fallback: '$english')",
                arabic,
                english
            )
        }
    }

    // ------------------------------------------------------------------
    // 9. PHASE 3 CLOSURE — the legacy EN-face completion (the 13-file
    //    channel audit's systematic finding): the pre-Phase-3 key families
    //    (home_ / projects_ / health_ / more_ / topbar_ / nav_ / studio_ /
    //    component_ + the 7 health VM-message keys) were extracted to
    //    resources BEFORE the app became bilingual, so their EN faces never
    //    existed — an English display locale silently fell back to the
    //    Arabic default for those surfaces. The completion wave
    //    (values-en/strings_phase3_closure.xml) closes the class: every key
    //    resolves in BOTH locales with a genuine EN translation, and this
    //    gate pins it so the class can never silently reopen.
    // ------------------------------------------------------------------

    @Test
    fun `every legacy-completion key resolves in both locales and is genuinely translated`() {
        val fieldNames = com.example.R.string::class.java.fields.map { it.name }
        val legacyKeys = fieldNames.filter {
            it.startsWith("home_") || it.startsWith("projects_") || it.startsWith("health_") ||
                it.startsWith("more_") || it.startsWith("topbar_") || it.startsWith("nav_") ||
                it.startsWith("studio_advanced_controls") || it.startsWith("component_")
        }
        assertTrue(
            "the legacy-completion table must be present (found ${legacyKeys.size} keys)",
            legacyKeys.size >= 100
        )
        legacyKeys.forEach { name ->
            val resId = id(name)
            assertTrue("'$name' must be a string resource", resId != 0)
            val arabic = arContext.getString(resId)
            val english = enContext.getString(resId)
            assertTrue("'$name' must resolve non-empty in AR", arabic.isNotEmpty())
            // A PURE format pass-through (e.g. home_current_project_value =
            // "%1$s" — the value renders verbatim, nothing to translate) is
            // the honest identity contract: the EN face must carry the SAME
            // positional format, byte-identical.
            val arabicBeyondFormat = arabic.replace(Regex("%[0-9]+\\$[sd]"), "").trim()
            if (arabicBeyondFormat.isEmpty()) {
                assertEquals(
                    "'$name' is a pure format pass-through — the EN face must carry the identical positional format",
                    arabic, english
                )
            } else {
                assertTrue(
                    "'$name' must resolve a REAL EN face (not the AR fallback) — the legacy-completion wave must stay complete",
                    english.isNotEmpty() && arabic != english
                )
            }
        }
    }
}
