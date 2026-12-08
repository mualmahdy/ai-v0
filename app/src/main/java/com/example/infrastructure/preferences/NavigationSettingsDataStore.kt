package com.example.infrastructure.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.domain.core.ui.NavigationMode
import com.example.domain.core.ui.NavigationSettings
import com.example.domain.ports.ui.NavigationSettingsPort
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
 * NAVIGATION SETTINGS — DataStore Preferences adapter (the ONLY navigation store)
 * ============================================================================
 *
 * Persists exactly the five D-14 §0.2 navigation-policy keys — nothing
 * else: no resolved layout (that is derived from the policy + the live
 * width at composition time), no transient UI state. A value this version
 * cannot understand (an unknown enum name, a corrupt file) loads as the
 * honest [NavigationSettings.DEFAULT] for that key — never crashes the
 * shell over a chrome policy.
 *
 * The adapter owns its [DataStore] instance directly (file-scoped, not
 * the Context delegate singleton) so tests run over isolated files — the
 * ThemeSettingsDataStore precedent applied to the navigation shell. The
 * production instance is built ONCE by the AppContainer with the
 * container's OWNED [scope] (the Workstream A rule: one process = one
 * container = one DataStore owner per file).
 */
class NavigationSettingsDataStore(
    dataStoreFile: File,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) : NavigationSettingsPort {

    internal val dataStore: DataStore<Preferences> =
        androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(scope = scope) {
            dataStoreFile.apply { parentFile?.mkdirs() }
        }

    override val settings: Flow<NavigationSettings> = dataStore.data.map { preferences ->
        NavigationSettings(
            mode = preferences[KEY_MODE]
                ?.let { stored -> runCatching { NavigationMode.valueOf(stored) }.getOrNull() }
                ?: NavigationSettings.DEFAULT.mode,
            lockTaskbar = preferences[KEY_LOCK_TASKBAR] ?: NavigationSettings.DEFAULT.lockTaskbar,
            primarySidebarCollapsed = preferences[KEY_PRIMARY_COLLAPSED]
                ?: NavigationSettings.DEFAULT.primarySidebarCollapsed,
            secondaryPanelEnabled = preferences[KEY_SECONDARY_ENABLED]
                ?: NavigationSettings.DEFAULT.secondaryPanelEnabled,
            secondaryPanelCollapsed = preferences[KEY_SECONDARY_COLLAPSED]
                ?: NavigationSettings.DEFAULT.secondaryPanelCollapsed
        )
    }

    override suspend fun loadSettings(): NavigationSettings = withContext(Dispatchers.IO) {
        runCatching { settings.first() }.getOrDefault(NavigationSettings.DEFAULT)
    }

    override suspend fun savePolicy(updated: NavigationSettings) {
        withContext(Dispatchers.IO) {
            dataStore.edit { preferences ->
                preferences[KEY_MODE] = updated.mode.name
                preferences[KEY_LOCK_TASKBAR] = updated.lockTaskbar
                preferences[KEY_PRIMARY_COLLAPSED] = updated.primarySidebarCollapsed
                preferences[KEY_SECONDARY_ENABLED] = updated.secondaryPanelEnabled
                preferences[KEY_SECONDARY_COLLAPSED] = updated.secondaryPanelCollapsed
            }
        }
    }

    override suspend fun saveMode(mode: NavigationMode) {
        withContext(Dispatchers.IO) {
            dataStore.edit { preferences ->
                preferences[KEY_MODE] = mode.name
            }
        }
    }

    override suspend fun saveLockTaskbar(enabled: Boolean) {
        withContext(Dispatchers.IO) {
            dataStore.edit { preferences ->
                preferences[KEY_LOCK_TASKBAR] = enabled
            }
        }
    }

    override suspend fun savePrimarySidebarCollapsed(collapsed: Boolean) {
        withContext(Dispatchers.IO) {
            dataStore.edit { preferences ->
                preferences[KEY_PRIMARY_COLLAPSED] = collapsed
            }
        }
    }

    override suspend fun saveSecondaryPanelEnabled(enabled: Boolean) {
        withContext(Dispatchers.IO) {
            dataStore.edit { preferences ->
                preferences[KEY_SECONDARY_ENABLED] = enabled
            }
        }
    }

    override suspend fun saveSecondaryPanelCollapsed(collapsed: Boolean) {
        withContext(Dispatchers.IO) {
            dataStore.edit { preferences ->
                preferences[KEY_SECONDARY_COLLAPSED] = collapsed
            }
        }
    }

    companion object {
        private val KEY_MODE = stringPreferencesKey("navigation_mode")
        private val KEY_LOCK_TASKBAR = booleanPreferencesKey("lock_taskbar")
        private val KEY_PRIMARY_COLLAPSED = booleanPreferencesKey("primary_sidebar_collapsed")
        private val KEY_SECONDARY_ENABLED = booleanPreferencesKey("secondary_panel_enabled")
        private val KEY_SECONDARY_COLLAPSED = booleanPreferencesKey("secondary_panel_collapsed")

        /** The production file name (one per app, under filesDir). */
        const val FILE_NAME = "navigation_settings.preferences_pb"
    }
}
