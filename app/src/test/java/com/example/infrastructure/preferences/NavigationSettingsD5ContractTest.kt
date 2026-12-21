package com.example.infrastructure.preferences

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.AiV0Application
import com.example.domain.core.ui.NavigationMode
import com.example.domain.core.ui.NavigationSettings
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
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
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * ============================================================================
 * NavigationSettingsD5ContractTest — the D-5 contract, pinned on the JVM
 * ============================================================================
 *
 * The device-side D-5 (NavigationModesDeviceTest.modesD5_…) failed on e2e
 * run 50675309990 with a message that carried a CONTRADICTION it could not
 * explain: "store held mode=ADAPTIVE" while the ADAPTIVE radio showed
 * selected=false and the Flow never emitted ADAPTIVE inside 60s. The
 * post-mortem (PHASE-3 closure) established the harness truth channel was
 * structurally incapable of explaining that run:
 *
 *  - the old evidence read was `loadSettings()` — whose `runCatching …
 *    getOrDefault(DEFAULT)` masks EVERY store failure with DEFAULT, and
 *    DEFAULT.mode IS ADAPTIVE: a dead store, an unreadable file and a
 *    genuinely-written adaptive policy all produce the SAME text;
 *  - a store whose DataStore scope completes drops queued writes by
 *    ack-failing them with CancellationException (silently — the UI's
 *    fire-and-forget lifecycleScope write never surfaces it), freezes its
 *    collectors at the last cached value (no exception, no emission — the
 *    UI keeps the stale mode) and serves fresh readers an EMPTY flow
 *    (first() → NoSuchElementException → the same DEFAULT mask).
 *
 * This class pins, on the JVM, the contract that makes such a run
 * DIAGNOSABLE and non-recurrent — the store-level mechanics D-5 relies on:
 *
 *  D5C-1  the three truth channels (Flow, raw read, shell-safe read) AGREE
 *         after every write of the D-5 round trip (SIDE → BOTTOM →
 *         ADAPTIVE) — a healthy store can never produce the run's
 *         contradiction;
 *  D5C-2  the Application-owned store is ONE instance (the Stage-7 / D-5
 *         ownership rule) and a second consumer ("the recreated Activity")
 *         reads what the first wrote through the SAME instance;
 *  D5C-3  an UNHEALTHY store is never misreported as its own DEFAULT: the
 *         shell-safe read still falls back (the documented boot contract)
 *         while the RAW read THROWS — the two worlds are distinguishable,
 *         which is exactly what run 50675309990 lacked;
 *  D5C-4  a transient IOException on a write is retried ONCE (the CI-
 *         emulator storage-hiccup class) and converges; cancellation is
 *         never retried and never swallowed; a second failure propagates.
 */
@RunWith(RobolectricTestRunner::class)
class NavigationSettingsD5ContractTest {

    private lateinit var dataFile: File
    private var storeScope: CoroutineScope? = null

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        dataFile = File(context.filesDir, "test_d5_contract_${System.nanoTime()}.preferences_pb")
    }

    @After
    fun tearDown() {
        // The Workstream A hand-over pattern (NavigationSettingsDataStoreTest):
        // cancelling the owned scope completes the DataStore actor and
        // releases the file for the next test.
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

    /**
     * The D-5 observation discipline (the repo's settle-gate family): wait
     * bounded for the Flow to carry the expected mode, then require the RAW
     * read and the shell-safe read to agree with it — the three truth
     * channels of a healthy store.
     */
    private suspend fun assertChannelsAgreeOn(
        store: NavigationSettingsDataStore,
        expected: NavigationMode,
        boundLabel: String
    ) {
        val settled = withTimeout(10_000) {
            store.settings.first { it.mode == expected }
        }
        assertEquals(boundLabel, expected, settled.mode)
        assertEquals("$boundLabel — raw read", expected, store.loadSettingsOrThrow().mode)
        assertEquals("$boundLabel — shell-safe read", expected, store.loadSettings().mode)
    }

    // ------------------------------------------------------------------
    // D5C-1 — the three truth channels agree after every write
    // ------------------------------------------------------------------

    @Test
    fun `d5c1 the SIDE BOTTOM ADAPTIVE round trip keeps flow raw and shell reads in agreement`() =
        runBlocking {
            val store = newStore()
            // The D-5 round trip through the SAME store instance, in order.
            store.savePolicy(NavigationSettings.DEFAULT.copy(mode = NavigationMode.SIDE))
            assertChannelsAgreeOn(store, NavigationMode.SIDE, "after the SIDE leg")
            store.savePolicy(NavigationSettings.DEFAULT.copy(mode = NavigationMode.BOTTOM))
            assertChannelsAgreeOn(store, NavigationMode.BOTTOM, "after the BOTTOM leg")
            store.savePolicy(NavigationSettings.DEFAULT.copy(mode = NavigationMode.ADAPTIVE))
            assertChannelsAgreeOn(store, NavigationMode.ADAPTIVE, "after the ADAPTIVE leg")
        }

    // ------------------------------------------------------------------
    // D5C-2 — one Application-owned instance; the recreated consumer
    //         borrows it and sees the same truth
    // ------------------------------------------------------------------

    @Test
    fun `d5c2 the Application owns ONE navigation store and a recreated consumer reads the same policy`() =
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<AiV0Application>()
            val storeBefore = app.navigationSettings
            // The D-5 identity contract at its root: the Application-owned
            // lazy is THE process instance (the Stage-7 regression class —
            // "multiple DataStores active for the same file" — starts with
            // a second instance existing at all).
            assertSame(
                "the Application must hand out the SAME store instance on every borrow",
                storeBefore,
                app.navigationSettings
            )
            // A "recreated consumer" borrows the same instance and reads
            // through it — never a private copy.
            val policy = NavigationSettings.DEFAULT.copy(mode = NavigationMode.SIDE)
            storeBefore.savePolicy(policy)
            assertEquals(
                "the recreated consumer must read the borrowed instance's truth",
                NavigationMode.SIDE,
                app.navigationSettings.loadSettingsOrThrow().mode
            )
            // Leave the shared process state exactly as D-5's @After does.
            app.navigationSettings.savePolicy(NavigationSettings.DEFAULT)
            assertEquals(
                NavigationMode.ADAPTIVE,
                app.navigationSettings.loadSettingsOrThrow().mode
            )
        }

    // ------------------------------------------------------------------
    // D5C-3 — an unhealthy store is never misreported as its own DEFAULT
    // ------------------------------------------------------------------

    @Test
    fun `d5c3 an unreadable store falls back for the shell but THROWS for the raw diagnostic read`() =
        runBlocking {
            // A DIRECTORY as the store file: every read fails with a real
            // IOException (deterministic on every OS user — "Is a
            // directory"), and the write path's re-read fails the same way.
            val dir = File(
                ApplicationProvider.getApplicationContext<Context>().filesDir,
                "test_d5_unhealthy_${System.nanoTime()}.preferences_pb"
            )
            assertTrue(dir.mkdirs())
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            storeScope = scope
            val store = NavigationSettingsDataStore(dataStoreFile = dir, scope = scope)

            // The shell-safe contract is UNCHANGED: the boot read falls
            // back to the honest DEFAULT — never crashes the chrome.
            assertEquals(
                "the shell-safe read must keep its documented DEFAULT fallback",
                NavigationSettings.DEFAULT,
                store.loadSettings()
            )
            // The D-5 evidence channel: the SAME unhealthy store THROWS —
            // it can never again answer "mode=ADAPTIVE" (== DEFAULT.mode)
            // to a diagnostic that needs to distinguish a dead store from
            // a written adaptive policy (the run-50675309990 lie).
            val failure = assertThrows(IOException::class.java) {
                runBlocking { store.loadSettingsOrThrow() }
            }
            assertTrue(
                "the raw read must fail through the storage channel",
                failure.message?.contains("directory", ignoreCase = true) == true ||
                    failure.cause?.message?.contains("directory", ignoreCase = true) == true ||
                    failure is IOException
            )
        }

    // ------------------------------------------------------------------
    // D5C-4 — the transient-IO retry: once, bounded; cancellation never
    // ------------------------------------------------------------------

    @Test
    fun `d5c4 a transient IOException is retried once and converges`() = runBlocking {
        var attempts = 0
        val result = storeRetryProbe(
            attempts = { attempts++ },
            failures = 1
        )
        assertEquals("the retried write returns its result", "written", result)
        assertEquals("exactly two attempts (the failure, then the retry)", 2, attempts)
    }

    @Test
    fun `d5c4 a second IOException propagates - no retry loops`() = runBlocking {
        var attempts = 0
        val failure = assertThrows(IOException::class.java) {
            runBlocking { storeRetryProbe(attempts = { attempts++ }, failures = 2) }
        }
        assertEquals("exactly two attempts, then the failure surfaces", 2, attempts)
        assertTrue(failure.message?.contains("boom-2") == true)
    }

    @Test
    fun `d5c4 CancellationException is never retried and never swallowed`() = runBlocking {
        var attempts = 0
        val failure = assertThrows(CancellationException::class.java) {
            runBlocking {
                storeRetryProbe(
                    attempts = { attempts++ },
                    failures = 0,
                    cancelInstead = true
                )
            }
        }
        assertEquals("cancellation must propagate on the FIRST attempt", 1, attempts)
        assertTrue(failure.message?.contains("cancelled-by-contract") == true)
    }

    /**
     * Drives the store's internal transient-IO retry through the SAME seam
     * the six writers and the two readers share (internal friend-path, no
     * reflection). The probe throws the requested number of IOExceptions
     * (each a distinct, evidence-carrying message), then succeeds;
     * `cancelInstead` throws a CancellationException on the first attempt.
     */
    private suspend fun storeRetryProbe(
        attempts: () -> Unit,
        failures: Int,
        cancelInstead: Boolean = false
    ): String {
        val store = newStore()
        var thrown = 0
        val outcome = store.withTransientIoRetry {
            attempts()
            if (cancelInstead && thrown == 0) {
                thrown++
                throw CancellationException("cancelled-by-contract")
            }
            if (thrown < failures) {
                thrown++
                throw IOException("boom-$thrown")
            }
            "written"
        }
        return outcome
    }
}
