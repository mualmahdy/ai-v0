package com.example.infrastructure.persistence.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

import com.example.infrastructure.persistence.entities.ChatTimelineEventEntity
import com.example.infrastructure.persistence.entities.ConversationSessionEntity
import com.example.infrastructure.persistence.entities.ConversationTurnEntity
import com.example.infrastructure.persistence.entities.WorkflowDefinitionEntity
import kotlinx.coroutines.flow.Flow

/**
 * ============================================================================
 * DURABLE CONVERSATION SESSION DAOs — DB v13
 * ============================================================================
 */
@Dao
interface ConversationSessionDao {

    @Query("SELECT * FROM chat_sessions WHERE workspaceId = :workspaceId ORDER BY lastActiveAtEpochMs DESC")
    fun forWorkspace(workspaceId: String): Flow<List<ConversationSessionEntity>>

    /**
     * REPAIR ORDER §5/§15 (DB v16): project-filtered session list.
     * projectId = null → workspace-scoped sessions only;
     * projectId non-null → that project's private sessions only.
     * A sibling project's sessions are NEVER returned (SQL predicate).
     */
    @Query(
        "SELECT * FROM chat_sessions WHERE workspaceId = :workspaceId " +
                "AND ((:projectId IS NULL AND projectId IS NULL) OR projectId = :projectId) " +
                "ORDER BY lastActiveAtEpochMs DESC"
    )
    fun forWorkspaceAndProject(workspaceId: String, projectId: Long?): Flow<List<ConversationSessionEntity>>

    @Query(
        "SELECT * FROM chat_sessions WHERE workspaceId = :workspaceId " +
                "AND ((:projectId IS NULL AND projectId IS NULL) OR projectId = :projectId) " +
                "ORDER BY lastActiveAtEpochMs DESC"
    )
    suspend fun forWorkspaceAndProjectOnce(workspaceId: String, projectId: Long?): List<ConversationSessionEntity>

    /**
     * PHASE 5 (P5-F2, Contract V1.2 §4.2 / §7.3): the SESSION BROWSER scope —
     * "workspaceId = :workspaceId AND (projectId IS NULL OR projectId = :activeProjectId)".
     * Workspace-shared sessions UNION the active project's private sessions;
     * a sibling project's sessions are NEVER returned (SQL predicate). With
     * `activeProjectId = NULL` the second disjunct is never true, so the
     * result is exactly the workspace-shared sessions (§4.2 "no active
     * project" rule) — one query, no null-widening. Query-only.
     */
    @Query(
        "SELECT * FROM chat_sessions WHERE workspaceId = :workspaceId " +
                "AND (projectId IS NULL OR projectId = :activeProjectId) " +
                "ORDER BY lastActiveAtEpochMs DESC"
    )
    fun forWorkspaceAndActiveProject(workspaceId: String, activeProjectId: Long?): Flow<List<ConversationSessionEntity>>

    @Query(
        "SELECT * FROM chat_sessions WHERE workspaceId = :workspaceId " +
                "AND (projectId IS NULL OR projectId = :activeProjectId) " +
                "ORDER BY lastActiveAtEpochMs DESC"
    )
    suspend fun forWorkspaceAndActiveProjectOnce(workspaceId: String, activeProjectId: Long?): List<ConversationSessionEntity>

    @Query("SELECT * FROM chat_sessions WHERE sessionId = :id LIMIT 1")
    suspend fun byId(id: String): ConversationSessionEntity?

    /** WORKSPACE-AUTHORIZED load (defect family 1): another workspace's
     *  session is indistinguishable from nonexistent. */
    @Query("SELECT * FROM chat_sessions WHERE sessionId = :id AND workspaceId = :workspaceId LIMIT 1")
    suspend fun byIdAndWorkspace(id: String, workspaceId: String): ConversationSessionEntity?

    /** REPAIR ORDER §11: rebind sessions to a project (clone/move/import, inside transactions). */
    @Query("UPDATE chat_sessions SET projectId = :projectId WHERE sessionId IN (:ids)")
    suspend fun reassignProject(ids: List<String>, projectId: Long?)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(session: ConversationSessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(sessions: List<ConversationSessionEntity>)

    /** REPAIR ORDER §11: project-scoped cascade for clone/move/delete. */
    @Query("SELECT * FROM chat_sessions WHERE projectId = :projectId ORDER BY lastActiveAtEpochMs DESC")
    suspend fun forProject(projectId: Long): List<ConversationSessionEntity>

    @Query("DELETE FROM chat_sessions WHERE projectId = :projectId")
    suspend fun deleteForProject(projectId: Long)

    /** CLOSURE P1 (transfer): identity-preserving workspace rebind for a
     *  project's private sessions (inside the verified-move transaction). */
    @Query("UPDATE chat_sessions SET workspaceId = :targetWorkspaceId WHERE projectId = :projectId")
    suspend fun rebindWorkspaceForProject(projectId: Long, targetWorkspaceId: String)

    @Query("UPDATE chat_sessions SET modelResourceId = :modelId, modelDisplayName = :modelDisplayName, lastActiveAtEpochMs = :now WHERE sessionId = :id")
    suspend fun updateModel(id: String, modelId: String?, modelDisplayName: String?, now: Long)

    /** WORKSPACE-AUTHORIZED model pin — only the owning workspace's row.
     *  CHAT FINAL CLOSURE (§7): returns the changed-row count so the update
     *  is VERIFIABLE (a silent no-op is distinguishable from success). */
    @Query("UPDATE chat_sessions SET modelResourceId = :modelId, modelDisplayName = :modelDisplayName, lastActiveAtEpochMs = :now WHERE sessionId = :id AND workspaceId = :workspaceId")
    suspend fun updateModelForWorkspace(id: String, workspaceId: String, modelId: String?, modelDisplayName: String?, now: Long): Int

    @Query("UPDATE chat_sessions SET title = :title, lastActiveAtEpochMs = :now WHERE sessionId = :id")
    suspend fun rename(id: String, title: String, now: Long)

    /** WORKSPACE-AUTHORIZED rename — only the owning workspace's row. */
    @Query("UPDATE chat_sessions SET title = :title, lastActiveAtEpochMs = :now WHERE sessionId = :id AND workspaceId = :workspaceId")
    suspend fun renameForWorkspace(id: String, workspaceId: String, title: String, now: Long): Int

    /**
     * Atomically bumps session aggregates after a turn append (transactional
     * with the turn insert — see ConversationTurnDao.appendTurnAndBump).
     */
    @Query("UPDATE chat_sessions SET turnCount = turnCount + 1, totalTokensConsumed = totalTokensConsumed + :tokens, lastActiveAtEpochMs = :now WHERE sessionId = :id")
    suspend fun bumpAggregates(id: String, tokens: Int, now: Long)

    @Query("DELETE FROM chat_sessions WHERE sessionId = :id")
    suspend fun delete(id: String)

    /** WORKSPACE-AUTHORIZED delete — only the owning workspace's row. */
    @Query("DELETE FROM chat_sessions WHERE sessionId = :id AND workspaceId = :workspaceId")
    suspend fun deleteForWorkspace(id: String, workspaceId: String): Int

    @Query("SELECT COUNT(*) FROM chat_sessions WHERE workspaceId = :workspaceId")
    suspend fun countForWorkspace(workspaceId: String): Int
}

@Dao
interface ConversationTurnDao {

    @Query("SELECT * FROM chat_turns WHERE sessionId = :sessionId ORDER BY createdAtEpochMs ASC")
    fun forSession(sessionId: String): Flow<List<ConversationTurnEntity>>

    @Query("SELECT * FROM chat_turns WHERE sessionId = :sessionId ORDER BY createdAtEpochMs ASC")
    suspend fun forSessionOnce(sessionId: String): List<ConversationTurnEntity>

    /** CLOSURE P1 (transfer): all turns of a set of sessions (package export). */
    @Query("SELECT * FROM chat_turns WHERE sessionId IN (:sessionIds) ORDER BY createdAtEpochMs ASC")
    suspend fun forSessionsOnce(sessionIds: List<String>): List<ConversationTurnEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(turn: ConversationTurnEntity)

    /** CLOSURE P1 (transfer): bulk turn import inside the import transaction. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(turns: List<ConversationTurnEntity>)

    @Query("DELETE FROM chat_turns WHERE sessionId = :sessionId")
    suspend fun deleteForSession(sessionId: String)

    /** CLOSURE P1 (transfer): turn cascade for a project's sessions (move/replace cleanup). */
    @Query("DELETE FROM chat_turns WHERE sessionId IN (SELECT sessionId FROM chat_sessions WHERE projectId = :projectId)")
    suspend fun deleteForProjectSessions(projectId: Long)

    /** CLOSURE P1 (transfer): identity-preserving workspace rebind for a project's sessions' turns. */
    @Query("UPDATE chat_turns SET sessionId = :newSessionId WHERE sessionId = :oldSessionId")
    suspend fun reassignSession(oldSessionId: String, newSessionId: String)
}

/**
 * ============================================================================
 * CONVERSATIONAL TIMELINE EVENTS DAO — DB v19 (FUNCTIONAL CLOSURE Phase 1 §9)
 * ============================================================================
 */
@Dao
interface ChatTimelineEventDao {

    /** Oldest-first timeline events of one session (merged with turns on reopen). */
    @Query("SELECT * FROM chat_timeline_events WHERE sessionId = :sessionId ORDER BY createdAtEpochMs ASC")
    suspend fun forSessionOnce(sessionId: String): List<ChatTimelineEventEntity>

    /** CLOSURE P1 (transfer): all timeline events of a set of sessions (package export). */
    @Query("SELECT * FROM chat_timeline_events WHERE sessionId IN (:sessionIds) ORDER BY createdAtEpochMs ASC")
    suspend fun forSessionsOnce(sessionIds: List<String>): List<ChatTimelineEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: ChatTimelineEventEntity)

    /** CLOSURE P1 (transfer): bulk timeline import inside the import transaction. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(events: List<ChatTimelineEventEntity>)

    /**
     * Approval-state transition (the conversation-visible mirror of the REAL
     * gate decision) — keyed by the approval's own id AND its ORIGINATING
     * session (RESIDUAL CLOSURE: a wrong/colliding approvalId belonging to
     * ANOTHER session can never flip this session's block). Returns the
     * number of updated rows (0 = no such (session, approvalId) event).
     */
    @Query(
        "UPDATE chat_timeline_events SET approvalState = :state, isSuccessful = :isSuccessful " +
                "WHERE sessionId = :sessionId AND approvalId = :approvalId"
    )
    suspend fun updateApprovalState(
        sessionId: String,
        approvalId: String,
        state: String,
        isSuccessful: Boolean
    ): Int

    @Query("DELETE FROM chat_timeline_events WHERE sessionId = :sessionId")
    suspend fun deleteForSession(sessionId: String)

    /** CLOSURE P1 (transfer): timeline cascade for a project's sessions (move/replace cleanup). */
    @Query("DELETE FROM chat_timeline_events WHERE sessionId IN (SELECT sessionId FROM chat_sessions WHERE projectId = :projectId)")
    suspend fun deleteForProjectSessions(projectId: Long)

    /** Existence check for the idempotent append (no duplicate blocks). */
    @Query("SELECT COUNT(*) FROM chat_timeline_events WHERE eventId = :eventId")
    suspend fun countById(eventId: String): Int
}

/**
 * ============================================================================
 * WORKFLOW LIBRARY DAO — DB v13 (user-authored workflow assets)
 * ============================================================================
 */
@Dao
interface WorkflowDefinitionDao {

    @Query("SELECT * FROM workflow_definitions WHERE workspaceId = :workspaceId ORDER BY updatedAtEpochMs DESC")
    fun forWorkspace(workspaceId: String): Flow<List<WorkflowDefinitionEntity>>

    @Query("SELECT * FROM workflow_definitions WHERE workflowId = :id LIMIT 1")
    suspend fun byId(id: String): WorkflowDefinitionEntity?

    /** WORKSPACE-AUTHORIZED load (defect family 1): another workspace's
     *  definition is indistinguishable from nonexistent. */
    @Query("SELECT * FROM workflow_definitions WHERE workflowId = :id AND workspaceId = :workspaceId LIMIT 1")
    suspend fun byIdAndWorkspace(id: String, workspaceId: String): WorkflowDefinitionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(definition: WorkflowDefinitionEntity)

    @Query("UPDATE workflow_definitions SET runCount = runCount + 1, lastRunAtEpochMs = :now WHERE workflowId = :id")
    suspend fun recordRun(id: String, now: Long)

    /** WORKSPACE-AUTHORIZED run recording — only the owning workspace's row. */
    @Query("UPDATE workflow_definitions SET runCount = runCount + 1, lastRunAtEpochMs = :now WHERE workflowId = :id AND workspaceId = :workspaceId")
    suspend fun recordRunForWorkspace(id: String, workspaceId: String, now: Long)

    @Query("DELETE FROM workflow_definitions WHERE workflowId = :id")
    suspend fun delete(id: String)

    /** WORKSPACE-AUTHORIZED delete — only the owning workspace's row. */
    @Query("DELETE FROM workflow_definitions WHERE workflowId = :id AND workspaceId = :workspaceId")
    suspend fun deleteForWorkspace(id: String, workspaceId: String): Int

    @Query("SELECT COUNT(*) FROM workflow_definitions WHERE workspaceId = :workspaceId")
    suspend fun countForWorkspace(workspaceId: String): Int
}
