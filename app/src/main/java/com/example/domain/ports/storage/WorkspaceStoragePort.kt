package com.example.domain.ports.storage

import com.example.domain.core.Outcome
import com.example.domain.core.storage.StorageFailure
import com.example.domain.core.storage.WorkspaceFileEntry

/** Bytes of exactly one regular file, read through the descriptor the checks were made on. */
data class VerifiedFileBytes(val bytes: ByteArray, val sha256: String, val linkCount: Int)

/**
 * Standard Port for Project & Workspace File Storage.
 *
 * Operates strictly within the isolated Android sandbox directories.
 *
 * P0 CONVERGENCE (audit step 12 §6): the `projectId` parameter is the
 * sandbox-root key of the OWNING WORKSPACE's project — resolved by callers
 * from the workspace's bound project (never an implicit shared project).
 * The port is deliberately project-keyed at the storage layer (the project
 * IS the on-disk sandbox root, `workspaces/proj_<id>`); ownership authority
 * lives one level up: Workspace → Project → files. `SessionRepositoryPort`
 * (the project-scoped session/project legacy surface with zero production
 * callers and the implicit 1L bootstrap) was REMOVED as dead architecture
 * residue — see its removal note in the git history.
 */
interface WorkspaceStoragePort {
    /**
     * Reads file content as a string.
     */
    suspend fun readFile(projectId: Long, relativePath: String): Outcome<String, StorageFailure>

    /**
     * FIW Stage 2 — type-aware binary read: the file's REAL bytes.
     * `readFile` decodes UTF-8 (a lossy corruption for images/PDF/binary);
     * this is the honest reader for every non-textual consumer (previews,
     * exports, byte-exact moves). Same containment contract as readFile.
     */
    suspend fun readFileBytes(projectId: Long, relativePath: String): Outcome<ByteArray, StorageFailure>

    /**
     * Writes or overwrites file content.
     */
    suspend fun writeFile(projectId: Long, relativePath: String, content: String): Outcome<Unit, StorageFailure>

    /**
     * FIW Stage 2 — byte-exact MOVE/rename inside the project sandbox
     * (never a read-text→write→delete round trip, which silently corrupted
     * binary files). The destination must not exist (explicit rejection
     * instead of an overwrite).
     */
    suspend fun moveFile(projectId: Long, fromPath: String, toPath: String): Outcome<Unit, StorageFailure>

    /**
     * FIW Stage 2 — byte-exact COPY inside the project sandbox. The
     * destination must not exist (explicit rejection instead of an
     * overwrite).
     */
    suspend fun copyFile(projectId: Long, fromPath: String, toPath: String): Outcome<Unit, StorageFailure>

    /**
     * Lists all files under the given project directory.
     */
    suspend fun listFiles(projectId: Long, subDirectory: String? = null): Outcome<List<WorkspaceFileEntry>, StorageFailure>

    /**
     * Deletes a file or directory.
     */
    suspend fun deleteFile(projectId: Long, relativePath: String): Outcome<Unit, StorageFailure>

    /**
     * Checks if a file exists.
     */
    suspend fun fileExists(projectId: Long, relativePath: String): Boolean

    /**
     * The workspace-relative path [relativePath] really resolves to after
     * following links, or null when it leaves the project. Storage without
     * links returns the input.
     */
    suspend fun realRelativePath(projectId: Long, relativePath: String): String? = relativePath

    /**
     * Sandbox transfer read (contract §A2, TOCTOU): opens the file at [relativePath] component by
     * component WITHOUT following symbolic links, requires a regular file with a single directory
     * entry (no hard links) of at most [maxBytes] bytes, and reads it through the SAME descriptor
     * the checks were made on — the bytes hashed are the bytes returned. Storage without the
     * no-follow primitive falls back to [readFileBytes] behind [realRelativePath] and reports
     * linkCount 1; it cannot see hard links.
     */
    suspend fun openRegularFile(projectId: Long, relativePath: String, maxBytes: Int): Outcome<VerifiedFileBytes, StorageFailure> {
        if (realRelativePath(projectId, relativePath) != relativePath) {
            return Outcome.Error(StorageFailure.AccessDenied(relativePath, "الملف ليس ملفاً عادياً بهذا المسار."))
        }
        return when (val read = readFileBytes(projectId, relativePath)) {
            is Outcome.Success -> if (read.value.size > maxBytes) {
                Outcome.Error(StorageFailure.AccessDenied(relativePath, "الملف أكبر من الحد المسموح."))
            } else {
                Outcome.Success(VerifiedFileBytes(read.value, sha256Hex(read.value), 1))
            }
            is Outcome.Error -> Outcome.Error(read.failure)
            is Outcome.Degraded -> Outcome.Error(StorageFailure.ReadWriteError(relativePath, read.diagnosticMessage))
        }
    }

    /**
     * Replaces [relativePath] with [content] so that readers see either the old or the new complete
     * file, never a partial write. Storage without an atomic primitive falls back to [writeFile].
     */
    suspend fun writeFileAtomic(projectId: Long, relativePath: String, content: String): Outcome<Unit, StorageFailure> =
        writeFile(projectId, relativePath, content)

    /** Result of a rollback step: what was attempted and whether the workspace is back to its recorded state. */
    data class RestoreStep(val path: String, val restored: Boolean, val detail: String?)
}

private fun sha256Hex(bytes: ByteArray): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
    return buildString(digest.size * 2) { digest.forEach { append("%02x".format(it)) } }
}
