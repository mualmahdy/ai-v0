package com.example.sandbox

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Process
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream

/**
 * Path B proof service (instrumentation only). Runs in an `isolatedProcess`: a UID of its own, no
 * permissions of the app. Every transaction executes INSIDE the isolated process and reports what
 * the kernel and the platform allowed.
 *
 * The client is in another process, so it only ever holds a BinderProxy: the contract here is an
 * explicit transaction protocol ([Binder.onTransact] with fixed codes and a defined parcel layout),
 * never a cast to a local Binder subclass. It is a probe, not a sandbox implementation.
 */
class IsolatedBrokerService : Service() {

    companion object {
        const val UID = 1                 // -> Int uid
        const val PID = 2                 // -> Int pid
        const val PING = 3                // <- String text -> String text (IPC data exchange)
        const val CAN_READ = 4            // <- String path -> Int 1/0
        const val LIST_COUNT = 5          // <- String dir -> Int entries (-1: cannot list)
        const val INTERNET_SOCKET = 6     // -> String "OPENED" or the errno name
        const val TAKE_OWNERSHIP = 7      // <- String path -> String "CHOWN_OK" or the errno name
        const val READ_GRANTED = 8        // <- ParcelFileDescriptor, Int maxBytes -> ByteArray
        const val HAS_PERMISSION = 9      // <- String permission -> Int 1/0 for THIS process's uid

        /** Shared with the test so both sides agree on the wire format. */
        fun protocol(): Map<String, Int> = mapOf(
            "UID" to UID, "PID" to PID, "PING" to PING, "CAN_READ" to CAN_READ, "LIST_COUNT" to LIST_COUNT,
            "INTERNET_SOCKET" to INTERNET_SOCKET, "TAKE_OWNERSHIP" to TAKE_OWNERSHIP, "READ_GRANTED" to READ_GRANTED,
            "HAS_PERMISSION" to HAS_PERMISSION
        )
    }

    private fun errno(e: ErrnoException): String = OsConstants.errnoName(e.errno) ?: e.errno.toString()

    private fun canRead(path: String?): Boolean {
        if (path == null) return false
        return try {
            FileInputStream(path).use { true }
        } catch (e: Exception) {
            false
        }
    }

    private fun readGranted(fd: ParcelFileDescriptor, maxBytes: Int): ByteArray {
        FileInputStream(fd.fileDescriptor).use { input ->
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(4096)
            while (buffer.size() < maxBytes) {
                val n = input.read(chunk)
                if (n < 0) break
                buffer.write(chunk, 0, minOf(n, maxBytes - buffer.size()))
            }
            return buffer.toByteArray()
        }
    }

    private val broker = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            val out = reply ?: return false
            when (code) {
                UID -> out.writeInt(Process.myUid())
                PID -> out.writeInt(Process.myPid())
                PING -> out.writeString(data.readString())
                CAN_READ -> out.writeInt(if (canRead(data.readString())) 1 else 0)
                LIST_COUNT -> out.writeInt(try { File(data.readString() ?: "").list()?.size ?: -1 } catch (e: Exception) { -1 })
                INTERNET_SOCKET -> out.writeString(try {
                    val fd = Os.socket(OsConstants.AF_INET, OsConstants.SOCK_STREAM, 0)
                    Os.close(fd)
                    "OPENED"
                } catch (e: ErrnoException) {
                    errno(e)
                })
                TAKE_OWNERSHIP -> out.writeString(try {
                    Os.chown(data.readString() ?: "", 0, 0)
                    "CHOWN_OK"
                } catch (e: ErrnoException) {
                    errno(e)
                })
                READ_GRANTED -> {
                    val fd = ParcelFileDescriptor.CREATOR.createFromParcel(data)
                    val maxBytes = data.readInt()
                    out.writeByteArray(readGranted(fd, maxBytes.coerceIn(0, 1 shl 20)))
                    fd.close()
                }
                HAS_PERMISSION -> out.writeInt(
                    if (checkPermission(data.readString() ?: "", Process.myPid(), Process.myUid()) == PackageManager.PERMISSION_GRANTED) 1 else 0
                )
                else -> return super.onTransact(code, data, reply, flags)
            }
            return true
        }
    }

    override fun onBind(intent: Intent?): IBinder = broker
}
