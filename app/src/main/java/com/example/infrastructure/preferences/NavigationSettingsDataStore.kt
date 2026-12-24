package com.example.infrastructure.preferences

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.domain.core.ui.NavigationMode
import com.example.domain.core.ui.NavigationSettings
import com.example.domain.ports.ui.NavigationSettingsPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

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

    /**
     * The SHELL-SAFE read (unchanged contract): a store this app version
     * cannot read (transient IO failure, a corrupt file) still boots the
     * shell on the honest [NavigationSettings.DEFAULT] — never crashes the
     * chrome over a policy. PHASE 3 closure hardening (the D-5 e2e lesson,
     * run 50675309990): the failure is now (a) RETRIED once (the transient
     * emulator-storage class), (b) LOGGED, and (c) CANCELLATION IS
     * PROPAGATED — the previous `runCatching` swallowed CancellationException
     * too, which broke structured concurrency for cancelled callers.
     *
     * DIAGNOSTIC WARNING (why [loadSettingsOrThrow] exists): the fallback
     * value's `mode` IS [NavigationMode.ADAPTIVE] — a DEAD store and a
     * healthy adaptive write are INDISTINGUISHABLE through this method
     * (run 50675309990's "store held mode=ADAPTIVE" was exactly this
     * fallback, not a read). Tests and diagnostics MUST use
     * [loadSettingsOrThrow]; only the shell's boot path uses this fallback.
     */
    override suspend fun loadSettings(): NavigationSettings = withContext(Dispatchers.IO) {
        try {
            readWithSingleTransientRetry { settings.first() }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Throwable) {
            Log.w(
                TAG,
                "navigation store unreadable — booting the shell on DEFAULT (shell-safe contract): $failure"
            )
            NavigationSettings.DEFAULT
        }
    }

    /**
     * The RAW diagnostic read (Phase 3 closure — the D-5 evidence channel):
     * the store's truth WITHOUT the DEFAULT mask. A healthy store returns
     * its actual policy; an unhealthy store THROWS —
     *
     *  - [IOException]           → the storage-failure world (transient or
     *    persistent disk error; the write was likely lost — check the log);
     *  - [NoSuchElementException] → the DEAD-store world (the store's cache
     *    reached Final: the DataStore scope completed and the queued write
     *    was ack-failed with a silent CancellationException);
     *  - [CancellationException]  → the caller (or the store's scope) was
     *    cancelled mid-read.
     *
     * This method exists BECAUSE the DEFAULT fallback's `mode` coincides
     * with ADAPTIVE: any failure surfaced through [loadSettings] reads as a
     * successful adaptive write — the exact lie that poisoned run
     * 50675309990's diagnosis. Never add a fallback here.
     */
    suspend fun loadSettingsOrThrow(): NavigationSettings = withContext(Dispatchers.IO) {
        readWithSingleTransientRetry { settings.first() }
    }

    /** The write twin of [withTransientIoRetry] (same failure family). */
    private suspend fun <T> editWithSingleTransientRetry(edit: suspend () -> T): T =
        withTransientIoRetry(edit)

    /** The read twin of [withTransientIoRetry] (same failure family). */
    private suspend fun <T> readWithSingleTransientRetry(read: suspend () -> T): T =
        withTransientIoRetry(read)

    /**
     * PHASE 3 closure (the D-5 silent-write class): one bounded retry on a
     * TRANSIENT [IOException] — the CI-emulator storage hiccup family.
     * `dataStore.edit` transforms are idempotent here (every writer assigns
     * ABSOLUTE values), so re-running the same edit against the current
     * state converges — Single Write Authority is untouched (one store, one
     * actor, the retry re-enters the SAME serialization). Cancellation is
     * NEVER retried and never swallowed. A second failure propagates —
     * surfaced by the caller (the UI write path logs it; the D-5 harness
     * classifies it).
     *
     * Internal (not private) so the D-5 contract test pins the retry
     * semantics directly (once; cancellation first-attempt; second failure
     * surfaces) — the same-module friend-path, no reflection.
     */
    internal suspend fun <T> withTransientIoRetry(block: suspend () -> T): T {
        try {
            return block()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (firstFailure: IOException) {
            Log.w(TAG, "transient IO failure on the navigation store — retrying once", firstFailure)
        }
        delay(TRANSIENT_IO_RETRY_DELAY_MS)
        return block() // a second failure propagates to the caller
    }

    override suspend fun savePolicy(updated: NavigationSettings) {
        withContext(Dispatchers.IO) {
            editWithSingleTransientRetry {
                dataStore.edit { preferences ->
                    preferences[KEY_MODE] = updated.mode.name
                    preferences[KEY_LOCK_TASKBAR] = updated.lockTaskbar
                    preferences[KEY_PRIMARY_COLLAPSED] = updated.primarySidebarCollapsed
                    preferences[KEY_SECONDARY_ENABLED] = updated.secondaryPanelEnabled
                    preferences[KEY_SECONDARY_COLLAPSED] = updated.secondaryPanelCollapsed
                }
            }
        }
    }

    override suspend fun saveMode(mode: NavigationMode) {
        withContext(Dispatchers.IO) {
            editWithSingleTransientRetry {
                dataStore.edit { preferences -> preferences[KEY_MODE] = mode.name }
            }
        }
    }

    override suspend fun saveLockTaskbar(enabled: Boolean) {
        withContext(Dispatchers.IO) {
            editWithSingleTransientRetry {
                dataStore.edit { preferences -> preferences[KEY_LOCK_TASKBAR] = enabled }
            }
        }
    }

    override suspend fun savePrimarySidebarCollapsed(collapsed: Boolean) {
        withContext(Dispatchers.IO) {
            editWithSingleTransientRetry {
                dataStore.edit { preferences -> preferences[KEY_PRIMARY_COLLAPSED] = collapsed }
            }
        }
    }

    override suspend fun saveSecondaryPanelEnabled(enabled: Boolean) {
        withContext(Dispatchers.IO) {
            editWithSingleTransientRetry {
                dataStore.edit { preferences -> preferences[KEY_SECONDARY_ENABLED] = enabled }
            }
        }
    }

    override suspend fun saveSecondaryPanelCollapsed(collapsed: Boolean) {
        withContext(Dispatchers.IO) {
            editWithSingleTransientRetry {
                dataStore.edit { preferences -> preferences[KEY_SECONDARY_COLLAPSED] = collapsed }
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

        /** Logcat tag for the store's honest-failure channel. */
        private const val TAG = "NavSettingsStore"

        /** One bounded pause before the single transient-IO retry (no loops). */
        private const val TRANSIENT_IO_RETRY_DELAY_MS = 250L
    }
}
