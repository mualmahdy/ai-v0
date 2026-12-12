package com.example.application.language

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import com.example.domain.core.ui.AppLanguagePreference
import com.example.domain.ports.ui.LanguageSettingsPort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * ============================================================================
 * APP LANGUAGE CONTROLLER — the per-API-level application mechanism
 * (Phase 3 — D-16 / OD-05)
 * ============================================================================
 *
 * ONE write path, TWO platform mechanisms (both preserve the choice):
 *
 * - **API 33+** — the OFFICIAL per-app language mechanism: the framework
 *   `LocaleManager.setApplicationLocales()` persists the choice in system
 *   storage (survives restarts AND is editable from the system's per-app
 *   language settings), applies it as a real configuration change and
 *   recreates the activities itself. `localeConfig` in the manifest
 *   declares ar/en so the OS surface lists them.
 *
 * - **API 24–32** — the documented COMPAT path for non-AppCompat apps
 *   (this app's MainActivity is a FragmentActivity because BiometricPrompt
 *   requires a fragment host — D-16 explicitly forbids changing that
 *   inheritance or the AppLock mechanism for language): the choice is
 *   persisted in the app-owned policy store (the [LanguageSettingsPort]
 *   DOMAIN contract — application NEVER depends on the concrete
 *   infrastructure adapter; the Application composition root wires the
 *   real implementation) and applied by MainActivity's attachBaseContext
 *   configuration wrapping; the caller recreates the Activity (the
 *   controller tells it via the return flag) so the new configuration takes
 *   effect. The port's blockingLoadPreference is the DOMAIN-owned
 *   attach-time synchronous read contract (a timing contract — no Android
 *   logic in the domain interface).
 *
 * ONE read path for the UI (both levels): [currentPreference] reads the
 * framework's app locales on 33+ (the OS storage is the authority there —
 * including changes made from system settings) and the DataStore policy on
 * 24-32. The policy store keeps NO authority on 33+ (two authorities would
 * drift); it exists because 24-32 has no framework storage.
 *
 * STATE SAFETY (D-16): switching goes through Activity recreation on BOTH
 * paths — the framework's own on 33+, the caller's on 24-32. ViewModels
 * (sessions, workspace, project, studio runtime) and the saved-state back
 * stack survive recreation, so the session/project/workspace/screen path
 * are NOT lost. In-flight conversation streams live in StudioViewModel —
 * the same retention rotation already relies on.
 */
class AppLanguageController(
    private val appContext: Context,
    private val policyStore: LanguageSettingsPort
) {

    /**
     * Applies the language policy. Returns `true` when the CALLER must
     * recreate the Activity (the API 24–32 compat path); `false` when the
     * framework already scheduled the recreation itself (API 33+).
     */
    suspend fun applyPreference(preference: AppLanguagePreference): Boolean =
        withContext(Dispatchers.Default) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val localeManager = appContext.getSystemService(LocaleManager::class.java)
                val locales = when (preference) {
                    AppLanguagePreference.SYSTEM -> LocaleList.getEmptyLocaleList()
                    AppLanguagePreference.ARABIC -> LocaleList.forLanguageTags("ar")
                    AppLanguagePreference.ENGLISH -> LocaleList.forLanguageTags("en")
                }
                // The framework persists the choice, broadcasts the config
                // change and recreates the activity — no manual recreate.
                localeManager.applicationLocales = locales
                false
            } else {
                // API 24–32: persist in the app-owned policy store; the
                // attachBaseContext wrapping applies it on the recreated
                // Activity (caller recreates — the returned flag says so).
                policyStore.savePreference(preference)
                true
            }
        }

    /**
     * The CURRENT language policy as the Settings surface should display
     * it (the single read authority per API level — see class doc).
     */
    suspend fun currentPreference(): AppLanguagePreference =
        withContext(Dispatchers.IO) {
            frameworkPreferenceOrNull() ?: policyStore.loadPreference()
        }

    /**
     * Reads the framework's per-app locales (API 33+ only) mapped to the
     * policy vocabulary; null on API 24–32 (no framework storage) so the
     * caller falls back to the policy store.
     */
    private fun frameworkPreferenceOrNull(): AppLanguagePreference? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val locales = appContext.getSystemService(LocaleManager::class.java)?.applicationLocales
            ?: return null
        if (locales == null || locales.isEmpty) return AppLanguagePreference.SYSTEM
        val first = locales.get(0)?.language ?: return AppLanguagePreference.SYSTEM
        return when {
            first.equals("ar", ignoreCase = true) -> AppLanguagePreference.ARABIC
            first.equals("en", ignoreCase = true) -> AppLanguagePreference.ENGLISH
            else -> AppLanguagePreference.SYSTEM
        }
    }

    /**
     * Synchronous attach-time read for MainActivity.attachBaseContext
     * (API 24–32 path only): the one-time blocking-read precedent of the
     * screenshot-protection flag (DataStore caches the file after first
     * read, so recreations pay no I/O).
     */
    fun blockingCurrentPreference(): AppLanguagePreference =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            frameworkPreferenceOrNull() ?: AppLanguagePreference.SYSTEM
        } else {
            policyStore.blockingLoadPreference()
        }

    companion object {
        /**
         * Resolves the controller from the Application context (the
         * process-wide owner — safe to call from attachBaseContext where
         * Activity fields are not yet assigned; the base context's
         * applicationContext IS the Application).
         */
        fun from(context: Context): AppLanguageController =
            (context.applicationContext as com.example.AiV0Application).appLanguageController
    }
}
