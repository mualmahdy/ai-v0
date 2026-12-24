package com.example.domain.ports.ui

import com.example.domain.core.ui.AppLanguagePreference
import kotlinx.coroutines.flow.Flow

/**
 * ============================================================================
 * LANGUAGE SETTINGS PORT — the persisted app-language POLICY port
 * (Phase 3 — D-16 / OD-05)
 * ============================================================================
 *
 * The one authority for the user's language CHOICE (the policy), mirroring
 * [ThemeSettingsPort]. Resolution against the live system configuration —
 * and the per-API-level application mechanism (33+ framework per-app
 * language / 24-32 configuration wrapping) — lives in the application-layer
 * language controller, NOT here: this port stores the policy only.
 *
 * On API 33+ the framework persists the app locales itself; this store
 * remains the app-owned mirror used by the Settings surface to display the
 * selection and as the fallback source of truth on API 24–32.
 */
interface LanguageSettingsPort {
    /** The persisted language policy (SYSTEM by honest default). */
    val preference: Flow<AppLanguagePreference>

    /** Blocking-load of the persisted policy (attach-time use on API 24–32). */
    suspend fun loadPreference(): AppLanguagePreference

    /** Persists the language policy. */
    suspend fun savePreference(preference: AppLanguagePreference)

    /**
     * SYNCHRONOUS policy snapshot — the ATTACH-TIME read contract.
     *
     * The API 24–32 compat path must read the persisted policy inside
     * `attachBaseContext` BEFORE any composition and before any suspension
     * point, so the application-layer controller needs a synchronous read
     * through this DOMAIN contract (not a concrete infrastructure type —
     * the layering rule: application depends on domain ports, never on
     * DataStore adapters). This is a TIMING contract, not Android logic:
     * no Android type appears here, and implementations decide HOW the
     * synchronous read happens (the adapter fulfills it from its cached
     * store — see LanguageSettingsDataStore's one-time blocking-read
     * precedent).
     */
    fun blockingLoadPreference(): AppLanguagePreference
}
