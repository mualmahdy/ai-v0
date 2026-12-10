package com.example.domain.core.ui

/**
 * ============================================================================
 * APP LANGUAGE PREFERENCE (domain vocabulary) — the language policy vocabulary
 * (Phase 3 — D-16 / OD-05)
 * ============================================================================
 *
 * A pure-Kotlin language policy (no Android types) so the language decision
 * is testable on the JVM and reusable from the Settings surface, following
 * the [ThemeMode] precedent exactly.
 *
 * POLICY (binding, D-16): SYSTEM is the DEFAULT and honest first choice —
 * the app follows the system language. ARABIC/ENGLISH are the persisted
 * MANUAL OVERRIDE: the choice survives restarts and wins over the system
 * language. Only the POLICY is ever persisted — never a resolved locale
 * (the resolved locale is derived from the policy + the live system
 * configuration, so a system language change applies instantly under
 * SYSTEM).
 *
 * Platform mechanism (binding, D-16): on API 33+ the resolved locale is
 * applied through the OFFICIAL per-app language mechanism (localeConfig +
 * framework LocaleManager — persisted by the OS, visible in system
 * settings). On API 24–32 the resolved locale is applied through a
 * compatible alternative that preserves the choice (this DataStore-backed
 * policy + configuration wrapping at attachBaseContext + Activity
 * recreation) — the documented non-AppCompat path; MainActivity's
 * inheritance (FragmentActivity, required by BiometricPrompt) and the
 * AppLock mechanism are NOT touched for language support.
 */
enum class AppLanguagePreference {
    /** Follow the system language (the honest default). */
    SYSTEM,

    /** Manual override: Arabic (RTL). */
    ARABIC,

    /** Manual override: English (LTR). */
    ENGLISH;

    companion object {
        /**
         * Parses a stored preference name; anything unknown/corrupt (or
         * null) resolves to SYSTEM — a corrupt policy file must never
         * crash the app over a display policy (the NavigationSettings
         * honest-default precedent).
         */
        fun fromStoredName(stored: String?): AppLanguagePreference =
            stored?.let { name -> runCatching { valueOf(name) }.getOrNull() } ?: SYSTEM
    }
}
