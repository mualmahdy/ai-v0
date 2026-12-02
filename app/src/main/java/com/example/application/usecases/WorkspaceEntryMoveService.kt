package com.example.application.usecases

import androidx.room.withTransaction
import com.example.domain.core.Outcome
import com.example.domain.core.storage.StorageFailure
import com.example.domain.ports.storage.WorkspaceStoragePort
import com.example.infrastructure.persistence.AppDatabase
import com.example.infrastructure.persistence.TurnAttachmentJsonCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * ============================================================================
 * WorkspaceEntryMoveService — D-FIW-7 (FIW Stage 2: reference-rebinding
 * entry move)
 * ============================================================================
 *
 * Moves a sandbox FILE OR DIRECTORY while keeping the RECORDED references
 * alive. Previously a rename/move was disk-only: every artifacts row,
 * artifact version row and turn-attachment copy pointing at the old path
 * silently broke (a saved output "disappeared" from the conversation after
 * its folder was renamed).
 *
 * THE CONTRACT (STAGE → REBIND → COMMIT, with compensations — the same
 * shape as the governed import pipeline):
 *
 *  1. VALIDATE: containment + destination-not-exists + never into the
 *     moved entry's own subtree + the destination's parent exists.
 *  2. STAGE (disk): the entry is renamed to a temporary sibling
 *     (`.aiv0move_<uuid>` — an instant rename, no copy).
 *  3. REBIND (ONE Room transaction): artifacts.storageUri,
 *     artifact_versions.storageUri and chat_turns.attachmentsJson copies
 *     are prefix-rewritten from the old path to the new one. On failure
 *     the staging rename is REVERSED and the error surfaces — the DB is
 *     never left pointing at a path the disk never moved to.
 *  4. COMMIT (disk): the staged entry is renamed to its final destination.
 *     On failure the rebind is COMPENSATED (rebound back) and the staging
 *     rename is reversed — never a half state.
 *
 * Honesty notes:
 *  - the version-history rows are POINTER-fixed (path only); their bytes,
 *    hashes and order are untouched — the chain stays append-only;
 *  - turn attachments embed a COPY of storageUri (DB v18 codec) — both the
 *    turn rows and the artifact rows are rebound so the reopened
 *    conversation keeps resolving its chips;
 *  - knowledge sourceUri strings are PROVENANCE citations of the import
 *    event (not access paths) — they intentionally keep the historical
 *    path (documented in the debt register);
 *  - crash windows between the three steps are minimized by the staging
 *    rename (no bulk copy) and surface as honest missing-content errors,
 *    never as fabricated data.
 */
class WorkspaceEntryMoveService(
    private val database: AppDatabase,
    private val storage: WorkspaceStoragePort
) {

    /**
     * Moves [fromPath] (file OR directory) to [toPath], rebinding every
     * recorded reference. Returns the number of rebound rows on success.
     */
    suspend fun moveEntry(
        projectId: Long,
        fromPath: String,
        toPath: String
    ): Outcome<Int, StorageFailure> = withContext(Dispatchers.IO) {
        // ---- 1. VALIDATE -------------------------------------------------
        val from = normalize(fromPath)
        val to = normalize(toPath)
        if (from.isBlank() || to.isBlank()) {
            return@withContext Outcome.Error(StorageFailure.AccessDenied(toPath, "مسار غير صالح."))
        }
        if (from == to) {
            return@withContext Outcome.Error(StorageFailure.AccessDenied(toPath, "المصدر والوجهة متطابقان."))
        }
        if (to.startsWith("$from/")) {
            return@withContext Outcome.Error(
                StorageFailure.AccessDenied(toPath, "لا يمكن نقل عنصر إلى داخل مجلده الخاص.")
            )
        }
        if (storage.fileExists(projectId, from).not()) {
            return@withContext Outcome.Error(StorageFailure.FileNotFound(fromPath))
        }
        if (storage.fileExists(projectId, to)) {
            return@withContext Outcome.Error(
                StorageFailure.AccessDenied(toPath, "الوجهة موجودة بالفعل — رُفض النقل بدل الكتابة فوقها.")
            )
        }
        val toParent = to.substringBeforeLast('/', "")
        if (toParent.isNotBlank() && storage.fileExists(projectId, toParent).not()) {
            return@withContext Outcome.Error(
                StorageFailure.AccessDenied(toParent, "مجلد الوجهة غير موجود.")
            )
        }

        // ---- 2. STAGE (disk) ----------------------------------------------
        val stagingPath = stagingSiblingOf(to)
        when (val staged = storage.moveFile(projectId, from, stagingPath)) {
            is Outcome.Error -> return@withContext Outcome.Error(staged.failure)
            is Outcome.Degraded -> return@withContext Outcome.Error(
                StorageFailure.AccessDenied(toPath, staged.diagnosticMessage)
            )
            is Outcome.Success -> Unit
        }

        // ---- 3. REBIND (one transaction; compensated on failure) ----------
        val rebound = runCatching { rebindReferences(projectId, from, to) }
        if (rebound.isFailure) {
            // Reverse the staging rename — the DB still points at `from`
            // and the disk must too.
            storage.moveFile(projectId, stagingPath, from)
            return@withContext Outcome.Error(
                StorageFailure.AccessDenied(toPath, "تعذّر إعادة ربط مراجع المسار في قاعدة البيانات — أُلغي النقل.")
            )
        }

        // ---- 4. COMMIT (disk) ----------------------------------------------
        val committed = storage.moveFile(projectId, stagingPath, to)
        if (committed !is Outcome.Success) {
            // Compensate: rebind back + reverse the staging rename.
            runCatching { rebindReferences(projectId, to, from) }
            storage.moveFile(projectId, stagingPath, from)
            val message = when (committed) {
                is Outcome.Error -> committed.failure.messageCompat()
                is Outcome.Degraded<*, *> -> committed.diagnosticMessage
                else -> "خطأ غير معروف"
            }
            return@withContext Outcome.Error(
                StorageFailure.AccessDenied(toPath, "تعذّر إتمام النقل على القرص — أُعيد كل شيء كما كان: $message")
            )
        }

        Outcome.Success(rebound.getOrDefault(0))
    }

    /**
     * The single-transaction reference rebind: artifacts rows, version rows
     * and the turn-attachment copies (decoded + prefix-rewritten + written
     * back). Returns the total number of rebound rows.
     */
    private suspend fun rebindReferences(projectId: Long, from: String, to: String): Int {
        val now = System.currentTimeMillis()
        var rebound = 0
        database.withTransaction {
            rebound += database.artifactDao().rebindStorageUriPrefix(projectId, from, to, now)
            rebound += database.artifactVersionDao().rebindStorageUriPrefix(projectId, from, to)

            // Turn attachments: every turn of every project session, decoded
            // and prefix-rewritten only where a reference actually matches.
            val sessionIds = database.conversationSessionDao().forProject(projectId).map { it.sessionId }
            if (sessionIds.isNotEmpty()) {
                val turns = database.conversationTurnDao().forSessionsOnce(sessionIds)
                for (turn in turns) {
                    if (turn.attachmentsJson.isNullOrBlank()) continue
                    // org.json escapes '/' as '\/' — probe BOTH literal forms
                    // before paying the decode cost (the rewrite itself is
                    // decode-based and immune to the escaping).
                    val escapedFrom = from.replace("/", "\\/")
                    if (!turn.attachmentsJson.contains(from) &&
                        !turn.attachmentsJson.contains(escapedFrom)
                    ) continue
                    val attachments = TurnAttachmentJsonCodec.decode(turn.attachmentsJson)
                    var changed = false
                    val rewritten = attachments.map { attachment ->
                        val uri = attachment.storageUri
                        val newUri = when {
                            uri == from -> { changed = true; to }
                            uri.startsWith("$from/") -> { changed = true; to + uri.removePrefix(from) }
                            else -> uri
                        }
                        if (newUri === uri) attachment else attachment.copy(storageUri = newUri)
                    }
                    if (changed) {
                        database.conversationTurnDao().insert(turn.copy(attachmentsJson = TurnAttachmentJsonCodec.encode(rewritten)))
                        rebound++
                    }
                }
            }
        }
        return rebound
    }

    private fun stagingSiblingOf(toPath: String): String {
        val name = toPath.substringAfterLast('/')
        val directory = toPath.substringBeforeLast('/', "")
        val staged = ".aiv0move_${UUID.randomUUID().toString().take(8)}_$name"
        return if (directory.isBlank()) staged else "$directory/$staged"
    }

    private fun normalize(path: String): String =
        path.trim().trimStart('/').replace("\\", "/")

    private fun StorageFailure.messageCompat(): String = when (this) {
        is StorageFailure.AccessDenied -> reason
        else -> this::class.simpleName ?: "خطأ تخزين"
    }
}
