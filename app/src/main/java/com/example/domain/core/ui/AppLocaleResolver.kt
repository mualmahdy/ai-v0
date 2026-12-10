package com.example.domain.core.ui

import java.util.Locale

/**
 * ============================================================================
 * APP LOCALE RESOLVER — the ONE deterministic app-locale resolution rule
 * (Phase 3 — D-16 / OD-05)
 * ============================================================================
 *
 * Pure Kotlin (JVM-testable, no Android types): resolves the user's
 * language POLICY against the device's requested locales into the
 * app's EFFECTIVE UI locale, and derives the app-level LAYOUT DIRECTION
 * from that locale — the single source for both, replacing the old
 * hard-coded RTL pin (BILINGUAL-READINESS-AUDIT §4.1/§4.2: "flip the
 * value's SOURCE, not the layouts").
 *
 * RESOLUTION RULE (mirrors the platform's resource resolution for the
 * app's two supported languages, deterministically on every API level):
 * 1. A manual ARABIC/ENGLISH preference always wins (persisted override).
 * 2. SYSTEM follows the first device locale the app SUPPORTS
 *    (ar → Arabic, en → English, in requested order).
 * 3. No supported device locale → the app's documented DEFAULT UI locale:
 *    Arabic (the resource default — "Arabic is the effective default when
 *    no preference resolves", per the adopted current behavior).
 *
 * DIRECTION RULE: the direction follows the EFFECTIVE UI locale (which
 * locale the strings actually render in) — Arabic is the app's only RTL
 * script; English resolves LTR. The SYSTEM + unsupported-device-locale
 * case resolves to the Arabic default (rule 3) and therefore to RTL:
 * the strings render Arabic, so the layout MUST be RTL — never a raw
 * text sniff, never a blanket pin, never a mismatch between the rendered
 * script and the mirrored surfaces.
 */
object AppLocaleResolver {

    /** The app's supported UI languages, resolution-priority-ordered. */
    val SUPPORTED_LANGUAGES: List<String> = listOf("ar", "en")

    /** The app's default UI locale (resource default; adopted behavior). */
    val DEFAULT_UI_LOCALE: Locale = Locale("ar")

    /**
     * The Arabic language tag — also the app's ONLY RTL script. Exposed for
     * tests and for the direction provider.
     */
    const val RTL_LANGUAGE_TAG = "ar"

    /**
     * Resolves the effective app UI locale from the policy + the device's
     * requested locale languages (in priority order, as
     * `Configuration.locales` yields them).
     */
    fun effectiveLocale(
        preference: AppLanguagePreference,
        deviceLocaleLanguages: List<String>
    ): Locale = when (preference) {
        AppLanguagePreference.ARABIC -> Locale(RTL_LANGUAGE_TAG)
        AppLanguagePreference.ENGLISH -> Locale("en")
        AppLanguagePreference.SYSTEM -> {
            val supported = deviceLocaleLanguages.firstOrNull { device ->
                SUPPORTED_LANGUAGES.any { it.equals(device, ignoreCase = true) }
            }
            supported?.let { Locale(it.lowercase()) } ?: DEFAULT_UI_LOCALE
        }
    }

    /**
     * The app-level layout direction for an effective locale: Arabic is
     * the app's only RTL script; English resolves LTR. Anything else can
     * only be the Arabic default fallback (rule 3) — still RTL, because
     * the DIRECTION follows the EFFECTIVE UI locale (which strings actually
     * render in), never the raw requested device locale.
     */
    fun isRtl(effective: Locale): Boolean =
        effective.language.equals(RTL_LANGUAGE_TAG, ignoreCase = true)
}
