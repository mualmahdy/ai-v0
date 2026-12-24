package com.example.infrastructure.preferences

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.example.domain.core.ui.NavigationMode
import com.example.domain.core.ui.NavigationSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * ============================================================================
 * NavigationSettingsDataStoreTest — the persistence contract (Step 2)
 * ============================================================================
 *
 * Pins the navigation-policy store over REAL DataStore files (Robolectric),
 * on the ThemeSettingsDataStore test precedent:
 *
 *  - the empty store loads the honest DEFAULT (ADAPTIVE / locked /
 *    expanded / panel off);
 *  - every key round-trips through its save function;
 *  - a value this version cannot understand (an unknown enum name) loads
 *    as the default for that key — never a crash over a chrome policy;
 *  - the PERSISTENCE ACROSS APP RESTARTS requirement (D-14 §0.2: «تُحفظ
 *    التفضيلات بصورة دائمة، وتُستعاد بعد إعادة تشغيل التطبيق») is
 *    proven by building a SECOND store instance over the SAME file after
 *    cancelling the first (a process restart: a fresh process has no
 *    memory of the previous instance — only the file remains) and
 *    loading the previously saved policy from it.
 *
 * PHASE 4 (§10.D) — the proof level, named precisely: a SECOND store over
 * the SAME file proves FILE persistence across store instances (the
 * durable file is the only shared state). It does NOT prove a REAL
 * process death (am kill / LMK): that requires killing the actual
 * process, which this JVM suite cannot do and does not claim. Activity
 * recreation is likewise never used here as a persistence proof. The
 * three keys the Phase 4 contract §10.D names — the primary's collapse
 * state, the panel's enable flag and the panel's own collapse state —
 * are each proven below over the same-file second store.
 */
@RunWith(RobolectricTestRunner::class)
class NavigationSettingsDataStoreTest {

    private lateinit var dataFile: File
    private var storeScope: CoroutineScope? = null

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        dataFile = File(context.filesDir, "test_navigation_settings_${System.nanoTime()}.preferences_pb")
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

    private fun newStore(): NavigationSettingsDataStore {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        storeScope = scope
        return NavigationSettingsDataStore(dataStoreFile = dataFile, scope = scope)
    }

    // ------------------------------------------------------------------
    // 1. Defaults
    // ------------------------------------------------------------------

    @Test
    fun `an empty store loads the honest DEFAULT policy`() = runBlocking {
        val store = newStore()
        assertEquals(NavigationSettings.DEFAULT, store.loadSettings())
        assertEquals(NavigationMode.ADAPTIVE, store.loadSettings().mode)
    }

    // ------------------------------------------------------------------
    // 2. Round-trips (every D-14 §0.2 key through its save function)
    // ------------------------------------------------------------------

    @Test
    fun `every policy key round-trips through the store`() = runBlocking {
        val store = newStore()
        store.saveMode(NavigationMode.SIDE)
        store.saveLockTaskbar(false)
        store.savePrimarySidebarCollapsed(true)
        store.saveSecondaryPanelEnabled(true)
        store.saveSecondaryPanelCollapsed(true)

        val loaded = store.loadSettings()
        assertEquals(
            NavigationSettings(
                mode = NavigationMode.SIDE,
                lockTaskbar = false,
                primarySidebarCollapsed = true,
                secondaryPanelEnabled = true,
                secondaryPanelCollapsed = true
            ),
            loaded
        )
    }

    @Test
    fun `a partial update leaves the other keys untouched`() = runBlocking {
        val store = newStore()
        store.saveMode(NavigationMode.BOTTOM)
        store.saveLockTaskbar(false)
        // Switching only the mode later keeps the lock preference —
        // D-14: preferences persist and never change unintentionally.
        store.saveMode(NavigationMode.SIDE)
        val loaded = store.loadSettings()
        assertEquals(NavigationMode.SIDE, loaded.mode)
        assertFalse(loaded.lockTaskbar)
    }

    // ------------------------------------------------------------------
    // 3. Persistence across an app restart (a fresh instance over the
    //    same file = a fresh process)
    // ------------------------------------------------------------------

    @Test
    fun `the saved policy survives a process restart - a second store instance over the same file loads it`() = runBlocking {
        // Process 1: the user picks Side Navigation with the panel on.
        val store1 = newStore()
        store1.saveMode(NavigationMode.SIDE)
        store1.saveSecondaryPanelEnabled(true)
        store1.savePrimarySidebarCollapsed(true)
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
        val restored = store2.loadSettings()
        assertEquals(NavigationMode.SIDE, restored.mode)
        assertTrue(restored.secondaryPanelEnabled)
        assertTrue(restored.primarySidebarCollapsed)
    }

    // ------------------------------------------------------------------
    // PHASE 4 (§10.D) — the three named keys over a FRESH store on the
    // SAME file, with the proof level named precisely: this is file
    // persistence across store instances (the DataStore actor's
    // deterministic hand-over), NOT a real process-death proof (no
    // activity recreation is used as evidence, and none is claimed).
    // ------------------------------------------------------------------

    @Test
    fun `PHASE4 the primary collapse state the panel enable flag and the panel collapse state persist over the same file`() = runBlocking {
        val store1 = newStore()
        store1.savePrimarySidebarCollapsed(true)
        store1.saveSecondaryPanelEnabled(true)
        store1.saveSecondaryPanelCollapsed(true)
        // Deterministic completion of store 1's DataStore actor (the
        // Workstream A hand-over: the file is released for the second
        // instance).
        val scope1 = storeScope!!
        scope1.cancel()
        val job1 = scope1.coroutineContext[Job]
        if (job1 != null) {
            runBlocking { withTimeout(10_000) { job1.join() } }
        }
        storeScope = null

        // A FRESH store over the SAME file — the §10.D contract:
        // the exact keys the Phase 4 geometry work reads survive.
        val store2 = newStore()
        val restored = store2.loadSettings()
        assertTrue("primarySidebarCollapsed survives the file", restored.primarySidebarCollapsed)
        assertTrue("secondaryPanelEnabled survives the file", restored.secondaryPanelEnabled)
        assertTrue("secondaryPanelCollapsed survives the file", restored.secondaryPanelCollapsed)
    }

    // ------------------------------------------------------------------
    // 4. Corruption honesty: an unknown value loads the default for that
    //    key, never a crash
    // ------------------------------------------------------------------

    @Test
    fun `an unknown mode name loads ADAPTIVE - never a crash`() = runBlocking {
        val store = newStore()
        store.dataStore.edit { preferences ->
            preferences[stringPreferencesKey("navigation_mode")] = "SOME_FUTURE_MODE"
        }
        val loaded = store.loadSettings()
        assertEquals(NavigationMode.ADAPTIVE, loaded.mode)
    }
}
