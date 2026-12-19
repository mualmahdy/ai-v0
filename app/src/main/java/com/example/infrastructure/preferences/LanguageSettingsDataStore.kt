package com.example.infrastructure.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.domain.core.ui.AppLanguagePreference
import com.example.domain.ports.ui.LanguageSettingsPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File

/**
 * ============================================================================
 * LANGUAGE SETTINGS — DataStore Preferences adapter (the ONLY app-language
 * policy store) (Phase 3 — D-16 / OD-05)
 * ============================================================================
 *
 * Persists exactly ONE key — the language POLICY (SYSTEM/ARABIC/ENGLISH) —
 * nothing else: no resolved locale (derived from the policy + the live
 * system configuration at apply time), no transient UI state. A corrupt or
 * unknown value loads as the honest [AppLanguagePreference.SYSTEM] — never
 * crashes the app over a display policy (the NavigationSettings precedent).
 *
 * ROLE PER PLATFORM (D-16): on API 24–32 this store IS the persisted
 * manual choice (the framework has no per-app locale storage there); on
 * API 33+ the FRAMEWORK persists the app locales (system settings own the
 * storage) and this store is the app-owned mirror the Settings surface
 * reads to display the current selection — keeping ONE read path for the
 * UI across API levels.
 *
 * The adapter owns its [DataStore] instance directly (file-scoped, not the
 * Context delegate singleton) so tests run over isolated files — the
 * NavigationSettingsDataStore precedent. The production instance is built
 * ONCE by AiV0Application with the container's OWNED [scope] (the
 * Workstream A rule: one process = one DataStore owner per file).
 */
class LanguageSettingsDataStore(
    dataStoreFile: File,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) : LanguageSettingsPort {

    internal val dataStore: DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = scope) {
            dataStoreFile.apply { parentFile?.mkdirs() }
        }

    override val preference: Flow<AppLanguagePreference> = dataStore.data.map { preferences ->
        AppLanguagePreference.fromStoredName(preferences[KEY_LANGUAGE])
    }

    override suspend fun loadPreference(): AppLanguagePreference = withContext(Dispatchers.IO) {
        runCatching { preference.first() }.getOrDefault(AppLanguagePreference.SYSTEM)
    }

    /**
     * Synchronous attach-time read (API 24–32 path only): [MainActivity]
     * needs the policy inside attachBaseContext BEFORE any composition —
     * the same one-time blocking-read precedent as the screenshot-protection
     * flag in onCreate (DataStore keeps the file cached in memory after the
     * first read, so a recreate pays no I/O).
     *
     * Overrides the DOMAIN port contract (LanguageSettingsPort) so the
     * application-layer controller depends on the port, not on this
     * concrete adapter (the layering rule).
     */
    override fun blockingLoadPreference(): AppLanguagePreference = runBlocking {
        runCatching { preference.first() }.getOrDefault(AppLanguagePreference.SYSTEM)
    }

    override suspend fun savePreference(preference: AppLanguagePreference) {
        withContext(Dispatchers.IO) {
            dataStore.edit { preferences ->
                preferences[KEY_LANGUAGE] = preference.name
            }
        }
    }

    companion object {
        const val FILE_NAME = "language_settings.preferences_pb"
        private val KEY_LANGUAGE = stringPreferencesKey("app_language_preference")
    }
}
