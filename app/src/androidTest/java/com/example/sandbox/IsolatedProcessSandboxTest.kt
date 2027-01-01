package com.example.sandbox

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * ============================================================================
 * Contract AI-V0-SEC-SBX-02 — Path B (Android local sandbox) PROOF GATES
 * ============================================================================
 * Instrumentation only: must run on an emulator or a device. It measures what
 * Android itself enforces for an `isolatedProcess` service WITHOUT root, so the
 * Path B decision rests on observations rather than on claims:
 *
 *  B2  the isolated process cannot read or list the app's private data;
 *  B3  it cannot open an internet socket (no INET group → EACCES/EPERM);
 *  B5  a file reaches it ONLY through a descriptor granted over Binder;
 *  B6  it cannot chroot/re-root itself;
 *  B1  it runs under a different UID than the app.
 *
 * What this test cannot prove (and no unprivileged Android mechanism can):
 *  B4  memory / CPU / process-count limits of a whole process tree (no cgroup
 *      delegation without root), network namespacing beyond the UID rule, and
 *      killing a forked process tree as a unit. These stay NOT VERIFIED and are
 *      the reason Path B is not adopted (see docs/active/AGENT-SANDBOX-COMPLETION.md).
 */
@RunWith(AndroidJUnit4::class)
class IsolatedProcessSandboxTest {

    private lateinit var app: Context
    private lateinit var broker: IsolatedBrokerService.Broker
    private var bound = false
    private val connected = CountDownLatch(1)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            broker = service as IsolatedBrokerService.Broker
            bound = true
            connected.countDown()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            bound = false
        }
    }

    @Before
    fun bindIsolatedService() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        app = instrumentation.targetContext
        // The service is declared in the TEST manifest; binding goes through the test package.
        val testContext: Context = instrumentation.context
        val ok = testContext.bindService(Intent(testContext, IsolatedBrokerService::class.java), connection, Context.BIND_AUTO_CREATE)
        assertTrue("bindService refused the isolated service", ok)
        assertTrue("isolated service never connected", connected.await(15, TimeUnit.SECONDS))
    }

    @After
    fun unbind() {
        if (bound) InstrumentationRegistry.getInstrumentation().context.unbindService(connection)
    }

    @Test
    fun b1_theServiceRunsUnderAnotherUid() {
        val appUid = Process.myUid()
        val isolatedUid = broker.uid()
        assertNotEquals(appUid, isolatedUid)
        // Isolated UIDs: 99000-99999 (legacy range) or 900000-989999 (Android 10+).
        assertTrue("uid $isolatedUid is not an isolated uid", isolatedUid in 99000..99999 || isolatedUid in 900000..989999)
        assertNotEquals(Process.myPid(), broker.pid())
    }

    @Test
    fun b2_theIsolatedProcessCannotReadTheAppData() {
        val secret = File(app.filesDir, "path-b-probe.txt").apply { writeText("app-private-bytes") }
        try {
            assertEquals("the isolated process read the app's file", false, broker.canRead(secret.absolutePath))
            assertEquals("the isolated process listed the app's files dir", -1, broker.listCount(app.filesDir.absolutePath))
            assertEquals("the isolated process read the app database", false, broker.canRead(app.getDatabasePath("probe.db").absolutePath))
        } finally {
            secret.delete()
        }
    }

    @Test
    fun b3_theIsolatedProcessCannotOpenAnInternetSocket() {
        val result = broker.internetSocket()
        assertTrue("internet socket result was $result", result == "EACCES" || result == "EPERM")
    }

    @Test
    fun b5_aFileReachesTheIsolatedProcessOnlyThroughAGrantedDescriptor() {
        val granted = File(app.cacheDir, "path-b-granted.txt").apply { writeText("granted-content") }
        try {
            // Same path, own UID: refused (see b2). Through a read-only descriptor: readable, nothing else is.
            assertEquals(false, broker.canRead(granted.absolutePath))
            ParcelFileDescriptor.open(granted, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                assertEquals("granted-content", String(broker.readGranted(fd, 1024), Charsets.UTF_8))
            }
        } finally {
            granted.delete()
        }
    }

    @Test
    fun b6_theIsolatedProcessCannotEscalatePrivilege() {
        // chown to root needs CAP_CHOWN; an isolated process holds no capability at all.
        val probe = File(app.cacheDir, "path-b-own.txt").apply { writeText("x") }
        try {
            val result = broker.takeOwnership(probe.absolutePath)
            assertTrue("chown-to-root result was $result", result == "EPERM" || result == "EACCES")
        } finally {
            probe.delete()
        }
    }
}
