package com.example.infrastructure.persistence.entities

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

/**
 * ============================================================================
 * WorkspaceMoveStateEntity — D-FIW-7 (continuation round 2: RECOVERABLE
 * moves — DB v30)
 * ============================================================================
 *
 * The DURABLE record of an in-flight sandbox move, written by
 * [com.example.application.usecases.WorkspaceEntryMoveService]:
 *
 *   STAGE (disk rename to a .aiv0move_ sibling) → REBIND (one Room
 *   transaction) → COMMIT (disk rename to the destination).
 *
 * Room and the filesystem are NOT one transaction — a crash can land
 * between any two phases. This row says WHICH phase the move reached so
 * [WorkspaceEntryMoveService.recoverInterruptedMoves] can finish or
 * reverse it honestly on the next app start:
 *
 *  - phase = STAGED   → crash after the staging rename. The DB still
 *                      points at `fromPath` and the disk holds the entry at
 *                      `stagingPath` → recovery REVERSES the staging
 *                      rename (back to fromPath) — the world is exactly as
 *                      it was before the move.
 *  - phase = REBOUND → crash after the DB rebind, before the commit rename.
 *                      The DB points at `toPath` (references already
 *                      rewritten) and the disk still holds the entry at
 *                      `stagingPath` → recovery COMPLETES the move (the
 *                      staged entry is renamed to toPath). The DB rows and
 *                      the disk then agree.
 *  - phase = COMMITTED→ crash after the commit rename but before the state
 *                      row's deletion → recovery just clears the row (the
 *                      move fully succeeded).
 *
 * Rows are DELETED on every completed (or compensated) move — the table is
 * empty in steady state; a row is the honest marker of an UNFINISHED move.
 */
@Entity(tableName = "workspace_move_states")
data class WorkspaceMoveStateEntity(
    @PrimaryKey
    val moveId: String,
    val projectId: Long,
    /** The move's original (pre-staging) path — the DB's pre-move truth. */
    val fromPath: String,
    /** The intended final destination path. */
    val toPath: String,
    /** The staging sibling (.aiv0move_…) holding the entry mid-move. */
    val stagingPath: String,
    /** STAGED | REBOUND | COMMITTED (see the class doc). */
    val phase: String,
    /** References rebound so far (0 while STAGED). */
    val reboundRows: Int,
    val startedAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

/** D-FIW-7 continuation — the durable move-state accessor. */
@Dao
interface WorkspaceMoveStateDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: WorkspaceMoveStateEntity)

    @Query("SELECT * FROM workspace_move_states WHERE projectId = :projectId ORDER BY startedAtEpochMs ASC")
    suspend fun forProject(projectId: Long): List<WorkspaceMoveStateEntity>

    @Query("SELECT * FROM workspace_move_states ORDER BY startedAtEpochMs ASC")
    suspend fun all(): List<WorkspaceMoveStateEntity>

    @Query("SELECT * FROM workspace_move_states WHERE moveId = :moveId LIMIT 1")
    suspend fun byId(moveId: String): WorkspaceMoveStateEntity?

    @Query("DELETE FROM workspace_move_states WHERE moveId = :moveId")
    suspend fun delete(moveId: String)

    @Query("UPDATE workspace_move_states SET phase = :phase, reboundRows = :reboundRows, updatedAtEpochMs = :now WHERE moveId = :moveId")
    suspend fun updatePhase(moveId: String, phase: String, reboundRows: Int, now: Long)

    @Query("DELETE FROM workspace_move_states")
    suspend fun clear()
}
