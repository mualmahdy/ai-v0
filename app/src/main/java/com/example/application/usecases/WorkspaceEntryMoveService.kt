package com.example.application.usecases

import androidx.room.withTransaction
import com.example.domain.core.Outcome
import com.example.domain.core.storage.StorageFailure
import com.example.domain.ports.storage.WorkspaceStoragePort
import com.example.infrastructure.persistence.AppDatabase
import com.example.infrastructure.persistence.TurnAttachmentJsonCodec
import com.example.infrastructure.persistence.entities.WorkspaceMoveStateEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * ============================================================================
 * WorkspaceEntryMoveService — D-FIW-7 (FIW Stage 2 + continuation round 2:
 * RECOVERABLE reference-rebinding moves)
 * ============================================================================
 *
 * Moves a sandbox FILE OR DIRECTORY while keeping the RECORDED references
 * alive. Previously a rename/move was disk-only: every artifacts row,
 * artifact version row and turn-attachment copy pointing at the old path
 * silently broke (a saved output "disappeared" from the conversation after
 * its folder was renamed).
 *
 * THE CONTRACT (STAGE → REBIND → COMMIT, durable + compensated — the same
 * shape as the governed import pipeline):
 *
 *  1. VALIDATE: containment + destination-not-exists + never into the
 *     moved entry's own subtree + the destination's parent exists.
 *  2. STAGE (disk): the entry is renamed to a temporary sibling
 *     (`.aiv0move_<uuid>` — an instant rename, no copy). The move's
 *     DURABLE state row (DB v30) is written at phase=STAGED.
 *  3. REBIND (ONE Room transaction): artifacts.storageUri,
 *     artifact_versions.storageUri and chat_turns.attachmentsJson copies
 *     are prefix-rewritten from the old path to the new one (LIKE-matched
 *     with an ESCAPED pattern — '%'/'_' in file names are LITERALS, never
 *     wildcards: a move of `folder_1` never touches `folder 1` or
 *     `folder-1%`). The state row advances to phase=REBOUND. On failure
 *     the staging rename is REVERSED (and the reversal VERIFIED) and the
 *     error surfaces — the DB is never left pointing at a path the disk
 *     never moved to.
 *  4. COMMIT (disk): the staged entry is renamed to its final destination.
 *     On failure the rebind is COMPENSATED (rebound back) and the staging
 *     rename is reversed — BOTH VERIFIED before the service ever claims
 *     "restored": a compensation that itself failed leaves the state row
 *     at phase=FAILED and surfaces an explicit "needs manual attention"
 *     outcome, never a silent success. The state row is deleted only when
 *     the move (or its verified compensation) is fully complete.
 *
 * RECOVERY: Room and the filesystem are NOT one transaction — a crash can
 * land between any two phases. [recoverInterruptedMoves] reads the durable
 * rows on every app start and honestly finishes or reverses each
 * interrupted move (see the entity's phase doc).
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
 *  - no atomicity between Room and the filesystem is claimed — the
 *    protocol is RECOVERABLE, which is the honest contract.
 */
class WorkspaceEntryMoveService(
    private val database: AppDatabase,
    private val storage: WorkspaceStoragePort
) {

    /** The phases of the durable move-state row (DB v30). */
    private object Phase {
        const val STAGED = "STAGED"
        const val REBOUND = "REBOUND"
        const val COMMITTED = "COMMITTED"
        const val FAILED = "FAILED"
    }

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
            return@withContext denied(toPath, "مسار غير صالح.")
        }
        if (from == to) {
            return@withContext denied(toPath, "المصدر والوجهة متطابقان.")
        }
        if (to.startsWith("$from/")) {
            return@withContext denied(toPath, "لا يمكن نقل عنصر إلى داخل مجلده الخاص.")
        }
        if (storage.fileExists(projectId, from).not()) {
            return@withContext Outcome.Error(StorageFailure.FileNotFound(fromPath), diagnosticMessage = fromPath)
        }
        if (storage.fileExists(projectId, to)) {
            return@withContext denied(toPath, "الوجهة موجودة بالفعل — رُفض النقل بدل الكتابة فوقها.")
        }
        val toParent = to.substringBeforeLast('/', "")
        if (toParent.isNotBlank() && storage.fileExists(projectId, toParent).not()) {
            return@withContext denied(toParent, "مجلد الوجهة غير موجود.")
        }

        val moveId = "mv_${UUID.randomUUID()}"
        val now = System.currentTimeMillis()

        // ---- 2. STAGE (disk) + the durable state row ----------------------
        val stagingPath = stagingSiblingOf(to)
        when (val staged = storage.moveFile(projectId, from, stagingPath)) {
            is Outcome.Error -> return@withContext Outcome.Error(staged.failure, diagnosticMessage = staged.diagnosticMessage)
            is Outcome.Degraded -> return@withContext denied(toPath, staged.diagnosticMessage)
            is Outcome.Success -> Unit
        }
        recordState(moveId, projectId, from, to, stagingPath, Phase.STAGED, 0, now)

        // ---- 3. REBIND (one transaction; compensated on failure) ----------
        val rebound = runCatching { rebindReferences(projectId, from, to) }
        if (rebound.isFailure) {
            // Reverse the staging rename — the DB still points at `from`
            // and the disk must too. The reversal is VERIFIED before the
            // service claims "restored".
            val reversal = storage.moveFile(projectId, stagingPath, from)
            val restored = reversal is Outcome.Success && storage.fileExists(projectId, from)
            clearState(moveId, restored)
            return@withContext if (restored) {
                denied(
                    toPath,
                    "تعذّر إعادة ربط مراجع المسار في قاعدة البيانات — أُلغي النقل وأُعيد كل شيء كما كان (مُتحقَّق)."
                )
            } else {
                denied(
                    toPath,
                    "تعذّر إعادة ربط المراجع AND تعذّر عكس الترحيل — النقل موقوف في حالة تتطلب انتباهاً يدوياً (الحالة موثقة في سجل النقل)."
                )
            }
        }
        updatePhase(moveId, Phase.REBOUND, rebound.getOrDefault(0))

        // ---- 4. COMMIT (disk) ----------------------------------------------
        val committed = storage.moveFile(projectId, stagingPath, to)
        if (committed !is Outcome.Success) {
            // Compensate: rebind back + reverse the staging rename — then
            // VERIFY BOTH before ever claiming "restored".
            val compensateRebind = runCatching { rebindReferences(projectId, to, from) }
            val reverseStage = storage.moveFile(projectId, stagingPath, from)
            val fromIsBack = storage.fileExists(projectId, from)
            val toIsGone = !storage.fileExists(projectId, to)
            val compensationVerified =
                compensateRebind.isSuccess &&
                    reverseStage is Outcome.Success &&
                    fromIsBack &&
                    toIsGone
            if (compensationVerified) {
                clearState(moveId, true)
            } else {
                markFailed(moveId, projectId, from, to, stagingPath, rebound.getOrDefault(0))
            }
            val message = when (committed) {
                is Outcome.Error -> committed.failure.messageCompat()
                is Outcome.Degraded<*, *> -> committed.diagnosticMessage
                else -> "خطأ غير معروف"
            }
            return@withContext if (compensationVerified) {
                denied(toPath, "تعذّر إتمام النقل على القرص — أُعيد كل شيء كما كان (مُتحقَّق): $message")
            } else {
                denied(
                    toPath,
                    "تعذّر إتمام النقل AND تعذّر تعويضه تحقُّقياً — الحالة موثقة كسجل نقل فاشل يتطلب انتباهاً يدوياً: $message"
                )
            }
        }

        // Success: the completed move's state row is cleared (the table
        // stays empty in steady state — rows are the markers of unfinished
        // moves only).
        clearState(moveId, true)
        Outcome.Success(rebound.getOrDefault(0))
    }

    /**
     * D-FIW-7 continuation — the RECOVERY pass (run at app bootstrap):
     * finishes or reverses every interrupted move recorded in the durable
     * state table, honestly. Returns (recovered, failed) counts for the
     * caller's diagnostics; the FAILED rows stay in the table (visible
     * evidence demanding manual attention — never silently dropped).
     */
    suspend fun recoverInterruptedMoves(): Pair<Int, Int> =
        withContext(Dispatchers.IO) {
            var recovered = 0
            var failed = 0
            val interrupted = runCatching { database.workspaceMoveStateDao().all() }
                .getOrDefault(emptyList())
            for (state in interrupted) {
                val projectId = state.projectId
                val stagedExists = runCatching {
                    storage.fileExists(projectId, state.stagingPath)
                }.getOrDefault(false)
                val toExists = runCatching {
                    storage.fileExists(projectId, state.toPath)
                }.getOrDefault(false)
                val fromExists = runCatching {
                    storage.fileExists(projectId, state.fromPath)
                }.getOrDefault(false)
                when (state.phase) {
                    Phase.STAGED -> {
                        // Crash after the staging rename: the DB still points
                        // at fromPath and the disk holds the entry at the
                        // staging sibling → REVERSE the staging rename.
                        val reversed = when {
                            fromExists -> true // already restored
                            stagedExists ->
                                storage.moveFile(projectId, state.stagingPath, state.fromPath) is Outcome.Success &&
                                    storage.fileExists(projectId, state.fromPath)
                            else -> false
                        }
                        if (reversed) {
                            clearState(state.moveId, true)
                            recovered++
                        } else {
                            markFailed(
                                state.moveId, projectId,
                                state.fromPath, state.toPath, state.stagingPath, state.reboundRows
                            )
                            failed++
                        }
                    }
                    Phase.REBOUND -> {
                        // Crash after the rebind, before the commit: the DB
                        // already points at toPath and the disk holds the
                        // entry at the staging sibling → COMPLETE the move.
                        val completed = when {
                            toExists -> true // already committed (row deletion missed)
                            stagedExists ->
                                storage.moveFile(projectId, state.stagingPath, state.toPath) is Outcome.Success &&
                                    storage.fileExists(projectId, state.toPath)
                            else -> false
                        }
                        if (completed) {
                            clearState(state.moveId, true)
                            recovered++
                        } else {
                            markFailed(
                                state.moveId, projectId,
                                state.fromPath, state.toPath, state.stagingPath, state.reboundRows
                            )
                            failed++
                        }
                    }
                    Phase.COMMITTED -> {
                        // The commit landed; only the row deletion was missed.
                        clearState(state.moveId, true)
                        recovered++
                    }
                    else -> {
                        // FAILED rows stay — visible manual-attention evidence.
                        failed++
                    }
                }
            }
            recovered to failed
        }

    // ------------------------------------------------------------------
    // The durable state row helpers
    // ------------------------------------------------------------------

    private suspend fun recordState(
        moveId: String,
        projectId: Long,
        from: String,
        to: String,
        stagingPath: String,
        phase: String,
        reboundRows: Int,
        now: Long
    ) {
        runCatching {
            database.workspaceMoveStateDao().upsert(
                WorkspaceMoveStateEntity(
                    moveId = moveId,
                    projectId = projectId,
                    fromPath = from,
                    toPath = to,
                    stagingPath = stagingPath,
                    phase = phase,
                    reboundRows = reboundRows,
                    startedAtEpochMs = now,
                    updatedAtEpochMs = now
                )
            )
        }
    }

    private suspend fun updatePhase(moveId: String, phase: String, reboundRows: Int) {
        runCatching {
            database.workspaceMoveStateDao().updatePhase(moveId, phase, reboundRows, System.currentTimeMillis())
        }
    }

    private suspend fun clearState(moveId: String, completed: Boolean) {
        // A completed/compensated move leaves NO row (the table is the
        // unfinished-move marker). When the DB write itself fails the row
        // stays — the recovery pass will resolve it on the next start.
        if (completed) runCatching { database.workspaceMoveStateDao().delete(moveId) }
    }

    private suspend fun markFailed(
        moveId: String,
        projectId: Long,
        from: String,
        to: String,
        stagingPath: String,
        reboundRows: Int
    ) {
        runCatching {
            database.workspaceMoveStateDao().upsert(
                WorkspaceMoveStateEntity(
                    moveId = moveId,
                    projectId = projectId,
                    fromPath = from,
                    toPath = to,
                    stagingPath = stagingPath,
                    phase = Phase.FAILED,
                    reboundRows = reboundRows,
                    startedAtEpochMs = System.currentTimeMillis(),
                    updatedAtEpochMs = System.currentTimeMillis()
                )
            )
        }
    }

    /**
     * The single-transaction reference rebind: artifacts rows, version rows
     * and the turn-attachment copies (decoded + prefix-rewritten + written
     * back). Returns the total number of rebound rows.
     *
     * The SQL prefix matching uses an ESCAPED LIKE pattern — a '%' or '_'
     * inside a file name is a LITERAL, never a wildcard (the §6.2 defect:
     * moving `folder_1` must never touch `folder 1` or `folderX1`).
     */
    private suspend fun rebindReferences(projectId: Long, from: String, to: String): Int {
        val now = System.currentTimeMillis()
        var rebound = 0
        database.withTransaction {
            rebound += database.artifactDao().rebindStorageUriPrefix(
                projectId, from, to, now, escapeLikePattern(from) + "/%", LIKE_ESCAPE
            )
            rebound += database.artifactVersionDao().rebindStorageUriPrefix(
                projectId, from, to, escapeLikePattern(from) + "/%", LIKE_ESCAPE
            )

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
                        // Exact-or-prefix matching IN CODE (no LIKE semantics
                        // at all — '%'/'_' in the path are literals here).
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

    /**
     * The honest error constructor: the user-facing reason rides BOTH the
     * typed failure AND [Outcome.Error.diagnosticMessage] (the field the
     * Files surface actually renders — an empty diagnosticMessage would
     * have shown the user nothing).
     */
    private fun denied(path: String, reason: String): Outcome.Error<StorageFailure> =
        Outcome.Error(
            failure = StorageFailure.AccessDenied(path, reason),
            diagnosticMessage = reason
        )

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

    companion object {
        /** The LIKE escape character of the rebind queries (SQL `ESCAPE '\'). */
        const val LIKE_ESCAPE = "\\"

        /**
         * Escapes the LIKE wildcards inside a path so the pattern matches
         * the path's LITERALS: '%' → '\%', '_' → '\_', '\' → '\\'.
         */
        internal fun escapeLikePattern(path: String): String =
            path.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
    }
}
