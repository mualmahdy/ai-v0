package com.example.sandbox

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.ServiceConnection
import android.Manifest
import android.os.Binder
import android.os.DeadObjectException
import android.os.IBinder
import android.util.Log
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Process
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * Instrumentation only: must run on an emulator or a device. It measures what Android itself
 * enforces for an `isolatedProcess` service WITHOUT root, so the Path B decision rests on
 * observations rather than on claims:
 *
 *  B1  the isolated process runs under another UID than the app;
 *  B2  it cannot read or list the app's private data (files, databases);
 *  B3  it cannot open an internet socket, although the package it belongs to holds INTERNET;
 *  B5  a file reaches it ONLY through a descriptor granted over Binder;
 *  B6  it cannot escalate privileges (chown to root → EPERM);
 *  IPC the client talks to it through an explicit transaction protocol (a BinderProxy is never
 *      cast to a local class), data crosses both ways, and unbinding ends the process.
 *
 * What this test cannot prove — and no unprivileged Android mechanism can: memory / CPU /
 * process-count limits of a whole process tree (no cgroup delegation without root) and killing a
 * forked tree as a unit. These gates stay NOT VERIFIED and are the reason Path B is NOT ADOPTED
 * (docs/active/AGENT-SANDBOX-COMPLETION.md §5). Proving that an isolated process works is NOT
 * proving that a secure sandbox for untrusted code exists.
 */
@RunWith(AndroidJUnit4::class)
class IsolatedProcessSandboxTest {

    private companion object {
        const val TAG = "IsolatedProcessSandboxTest"
        /** Total time @Before may spend waiting for a LIVE isolated process (all attempts together). */
        const val LIVE_BUDGET_MS = 150_000L
        /** How long a freshly connected process may stay unreachable before the bind is called dead. */
        const val SETTLE_MS = 2_000L
        val BACKOFF_MS = longArrayOf(1_000, 2_000, 3_000, 5_000, 5_000)
    }

    private lateinit var app: Context
    private var binder: IBinder? = null
    private var bound = false
    private var isolatedPid = 0
    private var connection: ServiceConnection? = null

    /** What the system said about a bind whose process was unreachable when first used. */
    private data class Death(val attempt: Int, val elapsedMs: Long, val callbacks: List<String>, val clientImportance: String)

    private fun clientState(): String = try {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        val memory = ActivityManager.MemoryInfo().also { app.getSystemService(ActivityManager::class.java)?.getMemoryInfo(it) }
        "importance=${info.importance} lastTrim=${info.lastTrimLevel} lowMemory=${memory.lowMemory} availMem=${memory.availMem / (1024 * 1024)}MB"
    } catch (e: Exception) {
        "client state unavailable: ${e.javaClass.simpleName}"
    }

    /**
     * Binds until the isolated process is alive AND answers. On the CI emulator the first binds
     * of the suite can hand out a connection whose process is unreachable at the first transaction
     * (observed only for the first tests of the class, never afterwards); every such bind is
     * recorded and reported — never ignored — and retried inside a fixed time budget. A property
     * test only ever measures a process that answered.
     */
    @Before
    fun bindIsolatedService() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        app = instrumentation.targetContext
        val testContext: Context = instrumentation.context   // the service is declared in the TEST manifest
        val started = System.currentTimeMillis()
        val deaths = mutableListOf<Death>()
        var attempt = 0
        while (System.currentTimeMillis() - started < LIVE_BUDGET_MS) {
            attempt += 1
            val connected = CountDownLatch(1)
            var proxy: IBinder? = null
            val events = mutableListOf<String>()
            val candidate = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, service: IBinder) {
                    proxy = service        // a BinderProxy: only transact() is allowed on it
                    events += "connected"
                    connected.countDown()
                }

                override fun onServiceDisconnected(name: ComponentName) {
                    events += "disconnected"
                }

                override fun onBindingDied(name: ComponentName) {
                    events += "bindingDied"   // API 26+: the system reports the service's process gone
                }

                override fun onNullBinding(name: ComponentName) {
                    events += "nullBinding"
                }
            }
            // BIND_IMPORTANT: the isolated process matters as much as this test while it is bound.
            val ok = testContext.bindService(
                Intent(testContext, IsolatedBrokerService::class.java), candidate,
                Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT
            )
            assertTrue("bindService refused the isolated service", ok)
            if (!connected.await(20, TimeUnit.SECONDS)) {
                testContext.unbindService(candidate)
                error("isolated service never connected (attempt $attempt): $events")
            }
            binder = checkNotNull(proxy) { "the system published a null binding (attempt $attempt): $events" }
            // A fresh process may need a moment before its first transaction goes through; give it a
            // bounded settle time, then decide whether it is live.
            val settleDeadline = System.currentTimeMillis() + SETTLE_MS
            while (true) {
                try {
                    isolatedPid = transact(IsolatedBrokerService.PID) { it.readInt() }
                    Log.i(TAG, "isolated process $isolatedPid answers (uid ${Process.myUid()} is the app) at attempt $attempt, " +
                        "${System.currentTimeMillis() - started} ms into the class; unreachable binds before it: ${deaths.size}")
                    if (deaths.isNotEmpty()) {
                        Log.w(TAG, "unreachable binds before a live one: $deaths | client ${clientState()}")
                    }
                    connection = candidate
                    bound = true
                    return
                } catch (e: DeadObjectException) {
                    if (System.currentTimeMillis() < settleDeadline) {
                        Thread.sleep(100)
                        continue
                    }
                    deaths += Death(attempt, System.currentTimeMillis() - started, events.toList(), clientState())
                    Log.w(TAG, "isolated process unreachable at attempt $attempt ($e); system callbacks: $events; client ${clientState()}")
                    binder = null
                    break
                }
            }
            // Unreachable: let the system finish bringing it down before binding again.
            runCatching { testContext.unbindService(candidate) }
            if (System.currentTimeMillis() - started >= LIVE_BUDGET_MS) break
            Thread.sleep(BACKOFF_MS[(attempt - 1).coerceAtMost(BACKOFF_MS.size - 1)])
        }
        throw AssertionError("no isolated process answered within ${LIVE_BUDGET_MS} ms ($attempt binds); unreachable binds: $deaths; client ${clientState()}")
    }

    @After
    fun unbind() {
        if (!bound) return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val pid = isolatedPid
        instrumentation.context.unbindService(connection!!)
        bound = false
        // Isolated processes die once unbound; waiting for that death keeps the next bind clean.
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline && alive(pid)) Thread.sleep(100)
    }

    private fun alive(pid: Int): Boolean = try {
        Os.kill(pid, 0)
        true
    } catch (e: ErrnoException) {
        OsConstants.errnoName(e.errno) != "ESRCH"   // ESRCH: gone. EPERM: alive under another uid.
    }

    /** One explicit transaction: fixed code, defined parcel layout, no local Binder class involved. */
    private fun <T> transact(code: Int, write: (Parcel) -> Unit = {}, read: (Parcel) -> T): T {
        val target = checkNotNull(binder) { "not bound" }
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            write(data)
            assertTrue("transaction $code was not handled", target.transact(code, data, reply, 0))
            read(reply)
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun int(code: Int, write: (Parcel) -> Unit = {}): Int = transact(code, write) { it.readInt() }
    private fun string(code: Int, write: (Parcel) -> Unit = {}): String? = transact(code, write) { it.readString() }

    @Test
    fun ipc_theClientReachesTheIsolatedProcessThroughTheTransactionProtocol() {
        assertEquals(IsolatedBrokerService.protocol().size, 9)
        assertEquals("echo-7f3a", string(IsolatedBrokerService.PING) { it.writeString("echo-7f3a") })
        assertNotEquals(Process.myPid(), int(IsolatedBrokerService.PID))
    }

    @Test
    fun b1_theServiceRunsUnderAnotherUid() {
        val appUid = Process.myUid()
        val isolatedUid = int(IsolatedBrokerService.UID)
        assertNotEquals(appUid, isolatedUid)
        // Isolated UIDs: 99000-99999 (legacy range) or 900000-989999 (Android 10+).
        assertTrue("uid $isolatedUid is not an isolated uid", isolatedUid in 99000..99999 || isolatedUid in 900000..989999)
    }

    @Test
    fun b2_theIsolatedProcessCannotReadTheAppData() {
        val secret = File(app.filesDir, "path-b-probe.txt").apply { writeText("app-private-bytes") }
        try {
            assertEquals("the isolated process read the app's file", 0, int(IsolatedBrokerService.CAN_READ) { it.writeString(secret.absolutePath) })
            assertEquals("the isolated process listed the app's files dir", -1, int(IsolatedBrokerService.LIST_COUNT) { it.writeString(app.filesDir.absolutePath) })
            assertEquals("the isolated process read the app database", 0, int(IsolatedBrokerService.CAN_READ) { it.writeString(app.getDatabasePath("probe.db").absolutePath) })
        } finally {
            secret.delete()
        }
    }

    @Test
    fun b3_theIsolatedProcessHasNoInternetEvenThoughItsPackageHoldsThePermission() {
        // The TEST package (which hosts the service) declares INTERNET in its manifest; the isolated
        // process must still be denied it: an isolated process holds no permission of its package.
        assertEquals("the isolated process still holds INTERNET", 0, int(IsolatedBrokerService.HAS_PERMISSION) { it.writeString(Manifest.permission.INTERNET) })
        val result = string(IsolatedBrokerService.INTERNET_SOCKET)
        assertTrue("internet socket result was $result", result == "EACCES" || result == "EPERM")
    }

    @Test
    fun b5_aFileReachesTheIsolatedProcessOnlyThroughAGrantedDescriptor() {
        val granted = File(app.cacheDir, "path-b-granted.txt").apply { writeText("granted-content") }
        try {
            // Same path, own UID: refused (see b2). Through a read-only descriptor: readable, nothing else is.
            assertEquals(0, int(IsolatedBrokerService.CAN_READ) { it.writeString(granted.absolutePath) })
            ParcelFileDescriptor.open(granted, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                val bytes = transact(IsolatedBrokerService.READ_GRANTED, {
                    fd.writeToParcel(it, 0)
                    it.writeInt(1024)
                }) { parcel ->
                    val out = ByteArray(parcel.readInt())
                    parcel.readByteArray(out)
                    out
                }
                assertEquals("granted-content", String(bytes, Charsets.UTF_8))
            }
        } finally {
            granted.delete()
        }
    }

    @Test
    fun b6_theIsolatedProcessCannotEscalatePrivilege() {
        val probe = File(app.cacheDir, "path-b-own.txt").apply { writeText("x") }
        try {
            val result = string(IsolatedBrokerService.TAKE_OWNERSHIP) { it.writeString(probe.absolutePath) }
            assertTrue("chown-to-root result was $result", result == "EPERM" || result == "EACCES")
        } finally {
            probe.delete()
        }
    }

    @Test
    fun unbindingEndsTheIsolatedProcess() {
        val pid = int(IsolatedBrokerService.PID)
        assertEquals(isolatedPid, pid)
        InstrumentationRegistry.getInstrumentation().context.unbindService(connection!!)
        bound = false
        val deadline = System.currentTimeMillis() + 15_000
        while (alive(pid) && System.currentTimeMillis() < deadline) Thread.sleep(200)
        assertFalse("the isolated process $pid outlived its binding", alive(pid))
    }

    @Test
    fun theClientOnlyEverHoldsABinderProxy() {
        // The other process is isolated: its binder is a remote proxy that can only be driven through
        // transact(), never cast to a local class (BinderProxy itself is not in the public SDK).
        assertFalse("a local Binder would mean the service ran in this process", binder is Binder)
        assertEquals("android.os.BinderProxy", checkNotNull(binder).javaClass.name)
    }

    @Test
    fun bindingToAServiceThatDoesNotExistFailsInsteadOfConnecting() {
        val missing = ComponentName(app, "com.example.sandbox.DoesNotExist")
        val spy = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) = error("connected to a missing service")
            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        assertFalse(app.bindService(Intent().setComponent(missing), spy, Context.BIND_AUTO_CREATE))
    }
}
