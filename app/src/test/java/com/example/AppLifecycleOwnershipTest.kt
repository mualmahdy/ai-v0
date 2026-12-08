package com.example

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.domain.core.ui.ThemeMode
import com.example.infrastructure.persistence.AppDatabase
import com.example.presentation.di.AppContainer
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * ============================================================================
 * AppLifecycleOwnershipTest — STEP 1 final stabilization (Workstream A4):
 * the AppContainer / DataStore OWNERSHIP acceptance matrix
 * ============================================================================
 *
 * The instrumentation logs showed the crash this suite pins:
 *
 *     There are multiple DataStores active for the same file:
 *     theme_settings.preferences_pb / privacy_settings.preferences_pb
 *
 * ROOT CAUSE (verified against androidx.datastore 1.1.7 sources —
 * `OkioStorage.createConnection`): a DataStore's file is registered in a
 * JVM-GLOBAL `activeFiles` set on the store's FIRST USE (not on
 * construction) and is released only when the store's SCOPE COMPLETES (the
 * actor's `invokeOnCompletion` closes the storage connection). The old
 * wiring violated both halves of that contract at once:
 *
 *  1. MainActivity built its OWN `AppContainer` per Activity instance, and
 *     the container built the theme/privacy DataStores with their
 *     constructors' DEFAULT scope — an unmanaged
 *     `CoroutineScope(SupervisorJob() + Dispatchers.IO)` that nothing could
 *     ever cancel. Every Activity recreation therefore created a SECOND
 *     DataStore for the SAME file while the first stayed registered →
 *     IllegalStateException on the new store's first use — which is exactly
 *     MainActivity.onCreate's blocking screenshot-protection read.
 *
 *  2. The fix (this branch): ONE process-wide container owned by
 *     [AiV0Application] (the Activity borrows it), and every DataStore /
 *     service scope is a CHILD of the container's `applicationScope` —
 *     cancellable as ONE unit by the owning tests.
 *
 * The tests below pin the full acceptance matrix:
 *
 *  A4.1/A4.5 — Activity recreation does NOT create a second DataStore for
 *              the same file (one container per process; no crash).
 *  A4.2/A4.3 — Theme and privacy settings SURVIVE the recreation.
 *  A4.4      — Settings read AND write work after the recreation.
 *  A4.6      — A deterministically cancelled container RELEASES its files:
 *              the next container on the same filesDir works, and this
 *              suite's own teardown leaves nothing active for later tests.
 *
 * Not a mock in sight: the REAL MainActivity, the REAL AiV0Application
 * (instantiated from the merged manifest), the REAL stores and files.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppLifecycleOwnershipTest {

    @After
    fun tearDown() {
        // A4.6 — deterministic release of everything this test's environment
        // owns: cancel the container's owned scope and JOIN it (the DataStore
        // actors complete and release their files), then close/reset the
        // JVM-singleton database (the documented process-death pattern).
        val app = runCatching {
            ApplicationProvider.getApplicationContext<Context>()
                .applicationContext as AiV0Application
        }.getOrNull()
        if (app != null) {
            val container = app.appContainer
            runCatching {
                val scopeJob = container.applicationScope.coroutineContext[Job]
                container.applicationScope.cancel()
                if (scopeJob != null) {
                    runBlocking { withTimeout(30_000) { scopeJob.join() } }
                }
            }
            runCatching { container.database.close() }
            runCatching { AppDatabase.resetInstanceForProcessDeath() }
        }
    }

    /**
     * A4.1/A4.5 — boot the REAL production Activity over the REAL
     * Application-owned container, then RECREATE it (rotation's mechanism):
     * the second Activity instance must reuse the SAME container (no second
     * DataStore for the same file → no IllegalStateException in onCreate),
     * and A4.2/A4.3/A4.4 — the theme and privacy settings survive and stay
     * writable across the recreation.
     *
     * Pre-fix this test fails deterministically: the first DataStore uses
     * below register both files process-wide, so the old Activity-owned
     * second container would crash its onCreate blocking read with the
     * exact instrumentation-log exception.
     */
    @Test
    fun activityRecreationReusesTheApplicationContainer_andKeepsThemeAndPrivacySettings() {
        val app = ApplicationProvider.getApplicationContext<Context>()
            .applicationContext as AiV0Application
        val container = app.appContainer

        // FIRST USE of both stores happens BEFORE any Activity exists — the
        // files are registered in the process-wide active set (the check
        // fires on first read/write, not on construction).
        runBlocking {
            container.themeSettings.saveMode(ThemeMode.DARK)
            container.privacySettings.saveScreenshotProtection(false)
        }

        // The REAL production Activity: its onCreate performs the BLOCKING
        // screenshot-protection read (the store's first use from the Activity
        // path) and its composition collects the theme mode — a SECOND
        // DataStore on either file would throw here.
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertFalse(
                    "the production Activity must boot over the registered files",
                    activity.isFinishing || activity.isDestroyed
                )
            }

            // RECREATE — the second Activity instance on the SAME process.
            // Under the old Activity-owned wiring this crashed onCreate with
            // "There are multiple DataStores active for the same file".
            scenario.recreate()
            scenario.onActivity { activity ->
                assertFalse(
                    "the Activity must survive recreation (one container per process)",
                    activity.isFinishing || activity.isDestroyed
                )
            }

            // A4.1 — still THE one process-wide container (AiV0Application's).
            assertSame(
                "recreation must reuse the Application's container",
                container,
                app.appContainer
            )
        }

        // A4.2/A4.3 — the settings SURVIVED the recreation (same DataStore,
        // same file — nothing was lost or rebuilt).
        assertEquals(
            "theme mode must survive Activity recreation",
            ThemeMode.DARK,
            runBlocking { container.themeSettings.loadMode() }
        )
        assertFalse(
            "screenshot protection must survive Activity recreation",
            runBlocking { container.privacySettings.loadScreenshotProtection() }
        )

        // A4.4 — read AND write still work after the recreation.
        runBlocking {
            container.themeSettings.saveMode(ThemeMode.LIGHT)
            container.privacySettings.saveScreenshotProtection(true)
        }
        assertEquals(
            ThemeMode.LIGHT,
            runBlocking { container.themeSettings.loadMode() }
        )
        assertTrue(
            runBlocking { container.privacySettings.loadScreenshotProtection() }
        )
    }

    /**
     * A4.5/A4.6 — the deterministic RELEASE contract: cancelling a
     * container's owned scope COMPLETES its DataStore actors (SimpleActor's
     * invokeOnCompletion closes the storage connection), so the files leave
     * the process-wide active set and the NEXT container on the SAME
     * filesDir works — with the values persisted (a clean hand-over).
     *
     * Pre-fix this test fails deterministically: the old wiring's DataStores
     * ran on unmanaged default scopes that no one could cancel, so the first
     * container's files stayed registered forever and the second container's
     * first use threw the instrumentation-log exception.
     */
    @Test
    fun cancelledContainerReleasesItsDataStoreFiles_theNextContainerOnTheSameDirWorks() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // Container #1 — first use registers both files process-wide.
        val first = AppContainer(context)
        runBlocking {
            first.themeSettings.saveMode(ThemeMode.DARK)
            first.privacySettings.saveScreenshotProtection(false)
        }

        // Deterministic teardown: cancel the OWNED scope and JOIN it — the
        // join returns only after every child (the DataStore actors included)
        // has completed, i.e. after the files are released. Deterministic
        // waiting, not a sleep: a scope that could not complete would be a
        // real leak worth failing on.
        val firstJob = first.applicationScope.coroutineContext[Job]
        first.applicationScope.cancel()
        require(firstJob != null)
        runBlocking { withTimeout(30_000) { firstJob.join() } }

        // Container #2 on the SAME filesDir: its first use must find the
        // files released — no "multiple DataStores" throw — and the values
        // must have PERSISTED through the hand-over (same physical files).
        val second = AppContainer(context)
        assertEquals(
            "theme mode must persist across the container hand-over",
            ThemeMode.DARK,
            runBlocking { second.themeSettings.loadMode() }
        )
        assertFalse(
            "screenshot protection must persist across the container hand-over",
            runBlocking { second.privacySettings.loadScreenshotProtection() }
        )

        // The hand-over is fully symmetric: #2 can also WRITE (its stores are
        // the new owners), and its own teardown releases the files again for
        // whichever test runs next in this JVM.
        runBlocking { second.themeSettings.saveMode(ThemeMode.SYSTEM) }
        assertEquals(
            ThemeMode.SYSTEM,
            runBlocking { second.themeSettings.loadMode() }
        )

        val secondJob = requireNotNull(
            second.applicationScope.coroutineContext[Job]
        )
        second.applicationScope.cancel()
        runBlocking { withTimeout(30_000) { secondJob.join() } }
        runCatching { second.database.close() }
        runCatching { AppDatabase.resetInstanceForProcessDeath() }
    }
}
