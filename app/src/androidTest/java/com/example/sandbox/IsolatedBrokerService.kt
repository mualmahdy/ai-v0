package com.example.sandbox

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.FileInputStream

/**
 * Path B proof service (instrumentation only). Runs in an `isolatedProcess`: a UID of
 * its own, no permissions of the app. Every method here executes INSIDE the isolated
 * process (the binder object lives there) and reports what the kernel allowed.
 * It is a probe, not a sandbox implementation: it exists so the instrumentation
 * test can assert what Android actually enforces without root.
 */
class IsolatedBrokerService : Service() {

    inner class Broker : Binder() {
        fun uid(): Int = android.os.Process.myUid()

        fun pid(): Int = android.os.Process.myPid()

        /** Whether this process can read a file at [path] with its own UID. */
        fun canRead(path: String): Boolean = try {
            FileInputStream(path).use { true }
        } catch (e: Exception) {
            false
        }

        /** How many entries this process can list in the app's files directory, or -1. */
        fun listCount(dir: String): Int = try {
            File(dir).list()?.size ?: -1
        } catch (e: Exception) {
            -1
        }

        /** Creates an internet socket, or returns the errno the kernel answered. */
        fun internetSocket(): String = try {
            val fd = Os.socket(OsConstants.AF_INET, OsConstants.SOCK_STREAM, 0)
            Os.close(fd)
            "OPENED"
        } catch (e: ErrnoException) {
            OsConstants.errnoName(e.errno) ?: e.errno.toString()
        }

        /** chown(2) to root: without CAP_CHOWN the kernel must answer EPERM (no privilege escalation). */
        fun takeOwnership(path: String): String = try {
            Os.chown(path, 0, 0)
            "CHOWN_OK"
        } catch (e: ErrnoException) {
            OsConstants.errnoName(e.errno) ?: e.errno.toString()
        }

        /** Reads ONLY through a descriptor handed over Binder: the file-broker pattern. */
        fun readGranted(fd: ParcelFileDescriptor, maxBytes: Int): ByteArray {
            FileInputStream(fd.fileDescriptor).use { input ->
                val buffer = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(4096)
                while (buffer.size() < maxBytes) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    buffer.write(chunk, 0, minOf(n, maxBytes - buffer.size()))
                }
                return buffer.toByteArray()
            }
        }
    }

    private val broker = Broker()

    override fun onBind(intent: Intent?): IBinder = broker

    override fun onDestroy() {
        super.onDestroy()
    }
}
