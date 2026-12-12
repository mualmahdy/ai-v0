package com.example.domain.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * ============================================================================
 * AppLocaleResolverTest — the ONE app-locale resolution rule
 * (Phase 3 — D-16 / OD-05; pure JVM, no Android types)
 * ============================================================================
 *
 * Pins the deterministic policy + device-locales -> effective-locale -> layout
 * direction rule that REPLACED the old hard-coded RTL pin (BILINGUAL audit
 * §4.1/§4.2: flip the value's SOURCE, not the layouts):
 *
 *  1. A manual ARABIC/ENGLISH preference always wins (the persisted override).
 *  2. SYSTEM follows the first device locale the app SUPPORTS.
 *  3. No supported device locale -> the app's documented DEFAULT UI locale:
 *     Arabic (the resource default) -> RTL — the DIRECTION follows the
 *     EFFECTIVE UI locale (the script the strings actually render in), so
 *     the mirrored layout can never disagree with the rendered script.
 */
class AppLocaleResolverTest {

    // ------------------------------------------------------------------
    // 1. Manual overrides always win (the persisted choice)
    // ------------------------------------------------------------------

    @Test
    fun `a manual ARABIC preference resolves Arabic and RTL`() {
        val locale = AppLocaleResolver.effectiveLocale(
            AppLanguagePreference.ARABIC,
            deviceLocaleLanguages = listOf("en", "fr")
        )
        assertEquals("ar", locale.language)
        assertTrue(AppLocaleResolver.isRtl(locale))
    }

    @Test
    fun `a manual ENGLISH preference resolves English and LTR`() {
        val locale = AppLocaleResolver.effectiveLocale(
            AppLanguagePreference.ENGLISH,
            deviceLocaleLanguages = listOf("ar")
        )
        assertEquals("en", locale.language)
        assertFalse(AppLocaleResolver.isRtl(locale))
    }

    // ------------------------------------------------------------------
    // 2. SYSTEM follows the first SUPPORTED device locale
    // ------------------------------------------------------------------

    @Test
    fun `SYSTEM with an Arabic device resolves Arabic and RTL`() {
        val locale = AppLocaleResolver.effectiveLocale(
            AppLanguagePreference.SYSTEM,
            deviceLocaleLanguages = listOf("ar")
        )
        assertEquals("ar", locale.language)
        assertTrue(AppLocaleResolver.isRtl(locale))
    }

    @Test
    fun `SYSTEM with an English device resolves English and LTR`() {
        val locale = AppLocaleResolver.effectiveLocale(
            AppLanguagePreference.SYSTEM,
            deviceLocaleLanguages = listOf("en", "ar")
        )
        assertEquals("en", locale.language)
        assertFalse(AppLocaleResolver.isRtl(locale))
    }

    @Test
    fun `SYSTEM follows the FIRST supported locale in the device priority order`() {
        // The device asks for [fr, en, ar]: French is unsupported, English
        // is the first SUPPORTED language in the requested order.
        val locale = AppLocaleResolver.effectiveLocale(
            AppLanguagePreference.SYSTEM,
            deviceLocaleLanguages = listOf("fr", "en", "ar")
        )
        assertEquals("en", locale.language)
        assertFalse(AppLocaleResolver.isRtl(locale))
    }

    @Test
    fun `SYSTEM matches the device language case-insensitively`() {
        val locale = AppLocaleResolver.effectiveLocale(
            AppLanguagePreference.SYSTEM,
            deviceLocaleLanguages = listOf("AR")
        )
        assertEquals("ar", locale.language)
        assertTrue(AppLocaleResolver.isRtl(locale))
    }

    // ------------------------------------------------------------------
    // 3. No supported device locale -> the Arabic DEFAULT (never a script
    //    mismatch: the strings render the Arabic default, so the layout
    //    MUST be RTL)
    // ------------------------------------------------------------------

    @Test
    fun `SYSTEM with only unsupported device locales falls back to the Arabic default and RTL`() {
        val locale = AppLocaleResolver.effectiveLocale(
            AppLanguagePreference.SYSTEM,
            deviceLocaleLanguages = listOf("fr", "de")
        )
        assertEquals(AppLocaleResolver.DEFAULT_UI_LOCALE, locale)
        assertEquals("ar", locale.language)
        // The strings render the ARABIC default for such a device, so the
        // direction MUST be RTL — never the raw device locale.
        assertTrue(AppLocaleResolver.isRtl(locale))
    }

    @Test
    fun `SYSTEM with an empty device locale list falls back to the Arabic default`() {
        val locale = AppLocaleResolver.effectiveLocale(
            AppLanguagePreference.SYSTEM,
            deviceLocaleLanguages = emptyList()
        )
        assertEquals(AppLocaleResolver.DEFAULT_UI_LOCALE, locale)
        assertTrue(AppLocaleResolver.isRtl(locale))
    }

    // ------------------------------------------------------------------
    // 4. The direction rule: direction follows the EFFECTIVE locale only
    // ------------------------------------------------------------------

    @Test
    fun `the direction follows the effective locale - Arabic is the only RTL script`() {
        assertTrue(AppLocaleResolver.isRtl(Locale("ar")))
        assertFalse(AppLocaleResolver.isRtl(Locale("en")))
        // Anything that can only be the Arabic-default fallback stays RTL.
        assertTrue(AppLocaleResolver.isRtl(AppLocaleResolver.DEFAULT_UI_LOCALE))
    }

    // ------------------------------------------------------------------
    // 5. The policy vocabulary honesty: corrupt/unknown stored names load
    //    the SYSTEM default (never a crash over a display policy)
    // ------------------------------------------------------------------

    @Test
    fun `an unknown stored preference name parses as SYSTEM`() {
        assertEquals(AppLanguagePreference.SYSTEM, AppLanguagePreference.fromStoredName("NOT_A_REAL_PREFERENCE"))
    }

    @Test
    fun `a null stored preference parses as SYSTEM`() {
        assertEquals(AppLanguagePreference.SYSTEM, AppLanguagePreference.fromStoredName(null))
    }

    @Test
    fun `every real preference name round-trips through fromStoredName`() {
        AppLanguagePreference.entries.forEach { preference ->
            assertEquals(preference, AppLanguagePreference.fromStoredName(preference.name))
        }
    }

    // ------------------------------------------------------------------
    // 6. The declared constants (the supported set and the default)
    // ------------------------------------------------------------------

    @Test
    fun `the supported languages are exactly ar and en in resolution priority order`() {
        assertEquals(listOf("ar", "en"), AppLocaleResolver.SUPPORTED_LANGUAGES)
    }
}
