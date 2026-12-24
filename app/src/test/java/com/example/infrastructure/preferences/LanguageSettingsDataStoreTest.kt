package com.example.infrastructure.preferences

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.example.domain.core.ui.AppLanguagePreference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * ============================================================================
 * LanguageSettingsDataStoreTest — the persistence contract (Phase 3, D-16)
 * ============================================================================
 *
 * Pins the language-policy store over REAL DataStore files (Robolectric), on
 * the NavigationSettingsDataStore test precedent:
 *
 *  - the empty store loads the honest SYSTEM default (follow the device);
 *  - every policy round-trips through savePreference/loadPreference;
 *  - a value this version cannot understand (an unknown enum name) loads
 *    as SYSTEM — never a crash over a display policy (the honest-default
 *    precedent);
 *  - the PERSISTENCE ACROSS APP RESTARTS requirement (D-16: the manual
 *    choice is PERSISTED and survives restarts) is proven by building a
 *    SECOND store instance over the SAME file after cancelling the first
 *    (a process restart: a fresh process has no memory of the previous
 *    instance — only the file remains);
 *  - the exposed Flow reflects the live policy (the Settings surface and
 *    the shell read the policy without a blocking load).
 */
@RunWith(RobolectricTestRunner::class)
class LanguageSettingsDataStoreTest {

    private lateinit var dataFile: File
    private var storeScope: CoroutineScope? = null

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        dataFile = File(context.filesDir, "test_language_settings_${System.nanoTime()}.preferences_pb")
    }

    @After
    fun tearDown() {
        // The Workstream A hand-over pattern: cancelling the owned scope
        // completes the DataStore actor and releases the file — a second
        // instance over the same file then works (never "multiple
        // DataStores active for the same file").
        storeScope?.let { scope ->
            scope.cancel()
            val job = scope.coroutineContext[Job]
            if (job != null) {
                runBlocking { withTimeout(10_000) { job.join() } }
            }
        }
        storeScope = null
        dataFile.delete()
    }

    private fun newStore(): LanguageSettingsDataStore {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        storeScope = scope
        return LanguageSettingsDataStore(dataStoreFile = dataFile, scope = scope)
    }

    // ------------------------------------------------------------------
    // 1. Defaults
    // ------------------------------------------------------------------

    @Test
    fun `an empty store loads the honest SYSTEM default`() = runBlocking {
        val store = newStore()
        assertEquals(AppLanguagePreference.SYSTEM, store.loadPreference())
    }

    @Test
    fun `an empty store emits SYSTEM on the policy flow`() = runBlocking {
        val store = newStore()
        assertEquals(AppLanguagePreference.SYSTEM, store.preference.first())
    }

    // ------------------------------------------------------------------
    // 2. Round-trips (the persisted manual override, D-16)
    // ------------------------------------------------------------------

    @Test
    fun `every preference round-trips through the store`() = runBlocking {
        val store = newStore()
        AppLanguagePreference.entries.forEach { expected ->
            store.savePreference(expected)
            assertEquals(expected, store.loadPreference())
        }
    }

    @Test
    fun `the policy flow reflects the saved preference`() = runBlocking {
        val store = newStore()
        assertEquals(AppLanguagePreference.SYSTEM, store.preference.first())
        store.savePreference(AppLanguagePreference.ENGLISH)
        assertEquals(AppLanguagePreference.ENGLISH, store.preference.first())
        store.savePreference(AppLanguagePreference.ARABIC)
        assertEquals(AppLanguagePreference.ARABIC, store.preference.first())
    }

    // ------------------------------------------------------------------
    // 3. Persistence across an app restart (a fresh instance over the
    //    same file = a fresh process)
    // ------------------------------------------------------------------

    @Test
    fun `the saved policy survives a process restart - a second store instance over the same file loads it`() = runBlocking {
        // Process 1: the user picks English manually.
        val store1 = newStore()
        store1.savePreference(AppLanguagePreference.ENGLISH)
        // Deterministic completion of process 1's DataStore actor.
        val scope1 = storeScope!!
        scope1.cancel()
        val job1 = scope1.coroutineContext[Job]
        if (job1 != null) {
            runBlocking { withTimeout(10_000) { job1.join() } }
        }
        storeScope = null

        // Process 2: a NEW instance (a restarted app has no memory of
        // process 1's objects — only the persisted file remains).
        val store2 = newStore()
        assertEquals(AppLanguagePreference.ENGLISH, store2.loadPreference())
        assertEquals(AppLanguagePreference.ENGLISH, store2.preference.first())
        // Returning to the honest default also persists.
        store2.savePreference(AppLanguagePreference.SYSTEM)
        assertEquals(AppLanguagePreference.SYSTEM, store2.loadPreference())
    }

    // ------------------------------------------------------------------
    // 4. Corruption honesty: an unknown value loads the SYSTEM default,
    //    never a crash (a display policy must not take the app down)
    // ------------------------------------------------------------------

    @Test
    fun `an unknown preference name loads SYSTEM - never a crash`() = runBlocking {
        val store = newStore()
        store.dataStore.edit { preferences ->
            preferences[stringPreferencesKey("app_language_preference")] = "SOME_FUTURE_LANGUAGE"
        }
        assertEquals(AppLanguagePreference.SYSTEM, store.loadPreference())
    }

    @Test
    fun `a missing file read error loads SYSTEM - never a crash`() = runBlocking {
        // The blocking attach-time read (the API 24-32 path used by
        // MainActivity.attachBaseContext) over a NEVER-written file returns
        // the honest default synchronously.
        val store = newStore()
        assertEquals(AppLanguagePreference.SYSTEM, store.blockingLoadPreference())
    }
}
