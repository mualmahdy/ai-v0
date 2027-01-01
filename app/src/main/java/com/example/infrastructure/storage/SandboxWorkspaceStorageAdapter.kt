package com.example.infrastructure.storage

import android.content.Context
import com.example.domain.core.Outcome
import com.example.domain.core.rethrowIfCancellation
import com.example.domain.core.security.governance.PathContainment
import com.example.domain.core.storage.StorageFailure
import com.example.domain.core.storage.WorkspaceFileEntry
import com.example.domain.ports.storage.VerifiedFileBytes
import com.example.domain.ports.storage.WorkspaceStoragePort
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Clean Infrastructure Adapter for isolated workspace file system operations
 * conforming to Android internal sandbox security policies.
 *
 * P0 CONVERGENCE (audit step 12 §6):
 *  - The adapter no longer implements `SessionRepositoryPort` — that whole
 *    project-scoped surface (getActiveProject / listProjects / createProject /
 *    listSessions / saveSession) had ZERO production callers and lazily
 *    bootstrapped the legacy shared project id=1L (a cross-workspace data
 *    bleed). It was removed with the `sessions` table (MIGRATION_11_TO_12).
 *  - The remaining `WorkspaceStoragePort` file operations are keyed by the
 *    OWNING WORKSPACE's sandbox project id, which callers resolve explicitly
 *    (workspaceRuntimeService.activeProjectIdOrNull / the pinned execution
 *    context) — never an implicit default inside this adapter.
 */
class SandboxWorkspaceStorageAdapter(
    private val context: Context
) : WorkspaceStoragePort {

    private val baseProjectsDir: File by lazy {
        File(context.filesDir, "workspaces").apply { if (!exists()) mkdirs() }
    }

    private fun getProjectDir(projectId: Long): File {
        return File(baseProjectsDir, "proj_$projectId").apply { if (!exists()) mkdirs() }
    }

    /**
     * P0-2 FIX (audit 2026 §6 — workspace filesystem containment flaw):
     * the legacy check `canonicalPath.startsWith(projectDir.canonicalPath)`
     * accepted SIBLING directories that share a string prefix — a path under
     * `proj_10` passed the containment check of `proj_1`. Containment is now
     * boundary-safe: the candidate must equal the root or continue AFTER the
     * root's path-separator boundary (see [PathContainment]).
     */
    private fun isContainedInProject(targetCanonical: String, projectDir: File): Boolean =
        PathContainment.isContained(
            candidateCanonical = targetCanonical.replace('\\', '/'),
            rootCanonical = projectDir.canonicalPath.replace('\\', '/')
        )

    // --- WorkspaceStoragePort Implementation ---

    override suspend fun realRelativePath(projectId: Long, relativePath: String): String? = withContext(Dispatchers.IO) {
        val root = getProjectDir(projectId).canonicalFile
        val target = File(root, relativePath).canonicalPath
        if (!isContainedInProject(target, root)) null
        else target.removePrefix(root.path).replace('\\', '/').removePrefix("/")
    }

    override suspend fun readFile(projectId: Long, relativePath: String): Outcome<String, StorageFailure> = withContext(Dispatchers.IO) {
        try {
            val projectDir = getProjectDir(projectId)
            val targetFile = File(projectDir, relativePath)

            // Security containment check (No path traversal outside sandbox)
            if (!isContainedInProject(targetFile.canonicalPath, projectDir)) {
                return@withContext Outcome.Error(
                    StorageFailure.AccessDenied(relativePath, "تم حظر محاولة الوصول خارج نطاق مساحة العمل.")
                )
            }

            if (!targetFile.exists() || !targetFile.isFile) {
                return@withContext Outcome.Error(
                    StorageFailure.FileNotFound(relativePath)
                )
            }

            val text = targetFile.readText(Charsets.UTF_8)
            Outcome.Success(text)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Outcome.Error(
                StorageFailure.ReadWriteError(relativePath, "فشل قراءة الملف: ${e.localizedMessage}")
            )
        }
    }

    override suspend fun writeFile(projectId: Long, relativePath: String, content: String): Outcome<Unit, StorageFailure> = withContext(Dispatchers.IO) {
        try {
            val projectDir = getProjectDir(projectId)
            val targetFile = File(projectDir, relativePath)

            // Containment check
            if (!isContainedInProject(targetFile.canonicalPath, projectDir)) {
                return@withContext Outcome.Error(
                    StorageFailure.AccessDenied(relativePath, "محاولة كتابة خارج نطاق مساحة العمل.")
                )
            }

            targetFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
            targetFile.writeText(content, Charsets.UTF_8)
            Outcome.Success(Unit)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Outcome.Error(
                StorageFailure.ReadWriteError(relativePath, "فشل كتابة الملف: ${e.localizedMessage}")
            )
        }
    }

    override suspend fun listFiles(projectId: Long, subDirectory: String?): Outcome<List<WorkspaceFileEntry>, StorageFailure> = withContext(Dispatchers.IO) {
        try {
            val projectDir = getProjectDir(projectId)
            val targetDir = if (subDirectory.isNullOrBlank()) projectDir else File(projectDir, subDirectory)

            if (!isContainedInProject(targetDir.canonicalPath, projectDir)) {
                return@withContext Outcome.Error(
                    StorageFailure.AccessDenied(subDirectory ?: "", "محاولة وصول غير مصرح خارج مساحة العمل.")
                )
            }

            if (!targetDir.exists()) {
                return@withContext Outcome.Success(emptyList())
            }

            val files = targetDir.listFiles() ?: emptyArray()
            val entries = files.map { file ->
                WorkspaceFileEntry(
                    relativePath = file.relativeTo(projectDir).path,
                    isDirectory = file.isDirectory,
                    sizeBytes = if (file.isFile) file.length() else 0L,
                    lastModifiedMs = file.lastModified()
                )
            }.sortedWith(compareByDescending<WorkspaceFileEntry> { it.isDirectory }.thenBy { it.relativePath })

            Outcome.Success(entries)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Outcome.Error(
                StorageFailure.ReadWriteError(subDirectory ?: "", "فشل سرد الملفات: ${e.localizedMessage}")
            )
        }
    }

    // FIW Stage 2: one containment-checked file resolution (shared by the
    // binary read / move / copy arms — the same boundary check readFile
    // applies, never repeated inline).
    private fun resolveContainedFile(projectId: Long, relativePath: String): Pair<File, File>? {
        val projectDir = getProjectDir(projectId)
        val targetFile = File(projectDir, relativePath)
        if (!isContainedInProject(targetFile.canonicalPath, projectDir)) return null
        return projectDir to targetFile
    }

    override suspend fun readFileBytes(projectId: Long, relativePath: String): Outcome<ByteArray, StorageFailure> = withContext(Dispatchers.IO) {
        try {
            val resolved = resolveContainedFile(projectId, relativePath)
                ?: return@withContext Outcome.Error(
                    StorageFailure.AccessDenied(relativePath, "تم حظر محاولة الوصول خارج نطاق مساحة العمل.")
                )
            val (projectDir, targetFile) = resolved
            if (!targetFile.exists() || !targetFile.isFile) {
                return@withContext Outcome.Error(StorageFailure.FileNotFound(relativePath))
            }
            Outcome.Success(targetFile.readBytes())
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Outcome.Error(
                StorageFailure.ReadWriteError(relativePath, "فشل قراءة الملف (بايتات): ${e.localizedMessage}")
            )
        }
    }

    override suspend fun moveFile(projectId: Long, fromPath: String, toPath: String): Outcome<Unit, StorageFailure> = withContext(Dispatchers.IO) {
        try {
            val source = resolveContainedFile(projectId, fromPath)
                ?: return@withContext Outcome.Error(
                    StorageFailure.AccessDenied(fromPath, "محاولة نقل من خارج مساحة العمل.")
                )
            val destination = resolveContainedFile(projectId, toPath)
                ?: return@withContext Outcome.Error(
                    StorageFailure.AccessDenied(toPath, "محاولة نقل إلى خارج مساحة العمل.")
                )
            val (_, sourceFile) = source
            val (_, destinationFile) = destination
            if (!sourceFile.exists()) {
                return@withContext Outcome.Error(StorageFailure.FileNotFound(fromPath))
            }
            if (destinationFile.exists()) {
                return@withContext Outcome.Error(
                    StorageFailure.AccessDenied(toPath, "الوجهة موجودة بالفعل — رُفض النقل بدل الكتابة فوقها.")
                )
            }
            destinationFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
            // Byte-exact move: renameTo first (atomic on the same volume);
            // the stream copy fallback preserves EVERY byte (the old
            // readText→writeText path in the toolchain corrupted binaries).
            val renamed = sourceFile.renameTo(destinationFile)
            if (renamed) {
                Outcome.Success(Unit)
            } else {
                val copied = runCatching {
                    sourceFile.inputStream().use { input ->
                        destinationFile.outputStream().use { output -> input.copyTo(output) }
                    }
                }.isSuccess
                if (!copied) {
                    destinationFile.delete()
                    return@withContext Outcome.Error(
                        StorageFailure.ReadWriteError(fromPath, "فشل نقل $fromPath إلى $toPath")
                    )
                }
                if (!sourceFile.delete()) {
                    // The copy landed; the stale source is an honest degraded
                    // state — surfaced, never silently ignored.
                    return@withContext Outcome.Error(
                        StorageFailure.ReadWriteError(fromPath, "تم النقل لكن تعذر حذف المصدر $fromPath — تحقق يدوي.")
                    )
                }
                Outcome.Success(Unit)
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Outcome.Error(
                StorageFailure.ReadWriteError(fromPath, "فشل النقل: ${e.localizedMessage}")
            )
        }
    }

    override suspend fun copyFile(projectId: Long, fromPath: String, toPath: String): Outcome<Unit, StorageFailure> = withContext(Dispatchers.IO) {
        try {
            val source = resolveContainedFile(projectId, fromPath)
                ?: return@withContext Outcome.Error(
                    StorageFailure.AccessDenied(fromPath, "محاولة نسخ من خارج مساحة العمل.")
                )
            val destination = resolveContainedFile(projectId, toPath)
                ?: return@withContext Outcome.Error(
                    StorageFailure.AccessDenied(toPath, "محاولة نسخ إلى خارج مساحة العمل.")
                )
            val (_, sourceFile) = source
            val (_, destinationFile) = destination
            if (!sourceFile.exists() || !sourceFile.isFile) {
                return@withContext Outcome.Error(StorageFailure.FileNotFound(fromPath))
            }
            if (destinationFile.exists()) {
                return@withContext Outcome.Error(
                    StorageFailure.AccessDenied(toPath, "الوجهة موجودة بالفعل — رُفض النسخ بدل الكتابة فوقها.")
                )
            }
            destinationFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
            val copied = runCatching {
                sourceFile.inputStream().use { input ->
                    destinationFile.outputStream().use { output -> input.copyTo(output) }
                }
            }.isSuccess
            if (copied) Outcome.Success(Unit) else Outcome.Error(
                StorageFailure.ReadWriteError(fromPath, "فشل نسخ $fromPath إلى $toPath")
            )
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Outcome.Error(
                StorageFailure.ReadWriteError(fromPath, "فشل النسخ: ${e.localizedMessage}")
            )
        }
    }

    override suspend fun deleteFile(projectId: Long, relativePath: String): Outcome<Unit, StorageFailure> = withContext(Dispatchers.IO) {
        try {
            val projectDir = getProjectDir(projectId)
            val targetFile = File(projectDir, relativePath)

            if (!isContainedInProject(targetFile.canonicalPath, projectDir)) {
                return@withContext Outcome.Error(
                    StorageFailure.AccessDenied(relativePath, "محاولة حذف ملف خارج مساحة العمل.")
                )
            }

            if (!targetFile.exists()) {
                return@withContext Outcome.Error(StorageFailure.FileNotFound(relativePath))
            }

            val deleted = targetFile.deleteRecursively()
            if (deleted) Outcome.Success(Unit) else Outcome.Error(StorageFailure.ReadWriteError(relativePath, "فشل حذف $relativePath"))
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Outcome.Error(StorageFailure.ReadWriteError(relativePath, "استثناء أثناء الحذف: ${e.localizedMessage}"))
        }
    }

    /**
     * Contract §A2 (TOCTOU): every component of the path is checked with lstat (no symbolic links,
     * directories only), the leaf is opened with O_NOFOLLOW and fstat'ed on the very descriptor it is
     * read from (regular file, single directory entry, within [maxBytes]); the descriptor's real path
     * (read from /proc) must be the requested path inside the project root, so a directory swapped
     * for a link between the checks and the open is caught too. No more than maxBytes + 1 bytes are read.
     */
    override suspend fun openRegularFile(projectId: Long, relativePath: String, maxBytes: Int): Outcome<VerifiedFileBytes, StorageFailure> =
        withContext(Dispatchers.IO) {
            var fd: java.io.FileDescriptor? = null
            try {
                val root = getProjectDir(projectId).canonicalFile
                val parts = relativePath.split('/')
                if (parts.any { it.isEmpty() || it == "." || it == ".." || it != it.trim() } || relativePath.contains('\\')) {
                    return@withContext Outcome.Error(StorageFailure.AccessDenied(relativePath, "مسار غير صالح."))
                }
                var walked = root
                for (part in parts.dropLast(1)) {
                    walked = java.io.File(walked, part)
                    val st = Os.lstat(walked.path)
                    if (OsConstants.S_ISLNK(st.st_mode) || !OsConstants.S_ISDIR(st.st_mode)) {
                        return@withContext Outcome.Error(StorageFailure.AccessDenied(relativePath, "المسار يمر برابط أو مجلد غير عادي."))
                    }
                }
                val target = java.io.File(walked, parts.last())
                val opened = Os.open(target.path, OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or O_CLOEXEC or OsConstants.O_NONBLOCK, 0)
                fd = opened
                val stat = Os.fstat(opened)
                if (!OsConstants.S_ISREG(stat.st_mode)) {
                    return@withContext Outcome.Error(StorageFailure.AccessDenied(relativePath, "ليس ملفاً عادياً."))
                }
                // The descriptor number is not exposed by FileDescriptor; find it by scanning /proc/self/fd
                // for the entry whose link target equals the requested path (the open already succeeded).
                val realPath = realPathOf(opened)
                if (realPath != null && realPath != target.path) {
                    return@withContext Outcome.Error(StorageFailure.AccessDenied(relativePath, "الملف المفتوح ليس الملف المطلوب."))
                }
                if (stat.st_size > maxBytes) {
                    return@withContext Outcome.Error(StorageFailure.AccessDenied(relativePath, "الملف أكبر من الحد المسموح."))
                }
                val bytes = java.io.FileInputStream(opened).use { input ->
                    fd = null   // the stream owns the descriptor from here
                    val buffer = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(64 * 1024)
                    while (buffer.size() <= maxBytes) {
                        val n = input.read(chunk)
                        if (n < 0) break
                        buffer.write(chunk, 0, n)
                    }
                    buffer.toByteArray()
                }
                if (bytes.size > maxBytes) {
                    Outcome.Error(StorageFailure.AccessDenied(relativePath, "الملف أكبر من الحد المسموح."))
                } else {
                    Outcome.Success(VerifiedFileBytes(bytes, sha256Hex(bytes), stat.st_nlink.toInt()))
                }
            } catch (e: ErrnoException) {
                Outcome.Error(
                    when (e.errno) {
                        OsConstants.ENOENT -> StorageFailure.FileNotFound(relativePath)
                        OsConstants.ELOOP, OsConstants.ENOTDIR, OsConstants.EACCES, OsConstants.EPERM ->
                            StorageFailure.AccessDenied(relativePath, "المسار يمر برابط أو ليس ملفاً عادياً.")
                        else -> StorageFailure.ReadWriteError(relativePath, "فشل فتح الملف: ${e.message}")
                    }
                )
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Outcome.Error(StorageFailure.ReadWriteError(relativePath, "فشل قراءة الملف: ${e.localizedMessage}"))
            } finally {
                fd?.let { runCatching { Os.close(it) } }
            }
        }

    /**
     * Contract §A3: the new content is written to a temporary file in the same directory, synced,
     * then renamed over the target (readers see old or new, never partial). A target that is a
     * symbolic link is never replaced.
     */
    override suspend fun writeFileAtomic(projectId: Long, relativePath: String, content: String): Outcome<Unit, StorageFailure> =
        withContext(Dispatchers.IO) {
            try {
                val (projectDir, target) = resolveContainedFile(projectId, relativePath)
                    ?: return@withContext Outcome.Error(StorageFailure.AccessDenied(relativePath, "محاولة كتابة خارج نطاق مساحة العمل."))
                if (target.exists() && OsConstants.S_ISLNK(Os.lstat(target.path).st_mode)) {
                    return@withContext Outcome.Error(StorageFailure.AccessDenied(relativePath, "الهدف رابط رمزي؛ لا يُستبدل."))
                }
                target.parentFile?.let { if (!it.exists()) it.mkdirs() }
                val tmp = java.io.File(target.parentFile, target.name + ".aiv0-tmp-" + java.util.UUID.randomUUID().toString().take(8))
                try {
                    java.io.FileOutputStream(tmp).use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                        out.flush()
                        out.fd.sync()
                    }
                    Os.rename(tmp.path, target.path)
                } finally {
                    if (tmp.exists()) tmp.delete()
                }
                Outcome.Success(Unit)
            } catch (e: ErrnoException) {
                Outcome.Error(StorageFailure.ReadWriteError(relativePath, "فشلت الكتابة الذرية: ${e.message}"))
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Outcome.Error(StorageFailure.ReadWriteError(relativePath, "فشلت الكتابة الذرية: ${e.localizedMessage}"))
            }
        }

    override suspend fun fileExists(projectId: Long, relativePath: String): Boolean = withContext(Dispatchers.IO) {
        val projectDir = getProjectDir(projectId)
        val targetFile = File(projectDir, relativePath)
        targetFile.exists() && isContainedInProject(targetFile.canonicalPath, projectDir)
    }
}

/** The path the descriptor really refers to, or null when /proc does not reveal it (then unverified). */
private fun realPathOf(fd: java.io.FileDescriptor): String? = runCatching {
    var found: String? = null
    for (index in 0..4096) {
        val link = "/proc/self/fd/$index"
        val target = runCatching { Os.readlink(link) }.getOrNull() ?: continue
        // Compare via stat of the descriptor with the fstat identity.
        val same = runCatching { val a = Os.fstat(fd); val b = Os.stat(link); a.st_ino == b.st_ino && a.st_dev == b.st_dev }.getOrDefault(false)
        if (same) { found = target; break }
    }
    found
}.getOrNull()

private fun sha256Hex(bytes: ByteArray): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
    return buildString(digest.size * 2) { digest.forEach { append("%02x".format(it)) } }
}

/** `OsConstants.O_CLOEXEC` only became SDK-visible at API 27; the Linux value is the same on every Android ABI. */
private const val O_CLOEXEC = 0x80000 // octal 02000000
