package com.example.domain.ports.session

import com.example.domain.core.session.ConversationSession
import com.example.domain.core.session.ConversationSessionId
import com.example.domain.core.session.ConversationSessionWithTurns
import kotlinx.coroutines.flow.Flow

/**
 * ============================================================================
 * CONVERSATION SESSION REPOSITORY — domain-owned persistence port
 * ============================================================================
 *
 * Durable conversation sessions (report gap: "durable Sessions / Session
 * browser / Session retrieval after restart / Resume conversation").
 *
 * The application layer depends on this port; the Room implementation
 * (`RoomConversationSessionRepository`) lives in infrastructure and is
 * injected at the composition root — the domain never references Room.
 *
 * Semantics contract for implementors:
 *  - Sessions are workspace-scoped: every query is keyed by workspaceId.
 *  - REPAIR (defect family 1 — workspace-authorized access): ALL read and
 *    mutation operations are workspace-authorized. An id that belongs to a
 *    DIFFERENT workspace is indistinguishable from "not found" — mutations
 *    targeting it are no-ops. Id-only access can no longer cross workspace
 *    boundaries.
 *  - [observeSessions] emits on every session mutation (bumped aggregates,
 *    renames, deletes) so UI lists stay live.
 *  - [appendTurn] persists the turn AND bumps the session's aggregate
 *    counters (turnCount, totalTokensConsumed, lastActiveAtEpochMs) in one
 *    transaction — ONLY when the session belongs to the given workspace.
 *  - [deleteSession] cascades to the session's turns — ONLY for the owning
 *    workspace.
 */
interface ConversationSessionRepositoryPort {

    /** Live, most-recent-first session list for a workspace. */
    fun observeSessions(workspaceId: String): Flow<List<ConversationSession>>

    /**
     * GAP-14 (Design Closure 2026): live, most-recent-first session list
     * scoped to a project within a workspace. `projectId = null` returns the
     * workspace-scoped (shared) sessions only; a non-null id returns that
     * project's private sessions only. A sibling project's sessions are
     * NEVER returned — project isolation from the service, not raw SQL.
     *
     * Default implementation filters [observeSessions] so in-memory test
     * fakes keep working; the Room implementation delegates to a
     * SQL-predicate DAO query.
     */
    fun observeSessionsForProject(
        workspaceId: String,
        projectId: Long?
    ): Flow<List<ConversationSession>> =
        kotlinx.coroutines.flow.flow {
            observeSessions(workspaceId).collect { sessions ->
                emit(
                    sessions.filter { session ->
                        if (projectId == null) session.projectId == null
                        else session.projectId == projectId
                    }
                )
            }
        }

    /**
     * PHASE 5 (P5-F2, Contract V1.2 §4.2 / §7.3): the SESSION BROWSER scope —
     * the workspace-shared sessions (`projectId == null`) UNION the ACTIVE
     * project's private sessions. A sibling project's sessions are NEVER
     * returned; with `activeProjectId = null` only the workspace-shared
     * sessions are. Unlike [observeSessionsForProject] (which picks ONE of
     * the two scopes) this is the union the browser requires.
     *
     * Default implementation filters [observeSessions] so in-memory test
     * fakes keep working; the Room implementation delegates to the
     * SQL-predicate DAO query.
     */
    fun observeSessionsInBrowserScope(
        workspaceId: String,
        activeProjectId: Long?
    ): Flow<List<ConversationSession>> =
        kotlinx.coroutines.flow.flow {
            observeSessions(workspaceId).collect { sessions ->
                emit(
                    sessions.filter { session ->
                        session.projectId == null || (activeProjectId != null && session.projectId == activeProjectId)
                    }
                )
            }
        }

    /** Live, oldest-first turn list of one session. */
    fun observeTurns(sessionId: ConversationSessionId): Flow<List<com.example.domain.core.session.ConversationTurn>>

    /**
     * Loads one session by id (any workspace — for internal wiring only;
     * authorization decisions MUST use [getSessionForWorkspace]).
     */
    suspend fun getSession(id: ConversationSessionId): ConversationSession?

    /**
     * WORKSPACE-AUTHORIZED load: returns the session only when it belongs to
     * [workspaceId]; a session of another workspace is indistinguishable
     * from nonexistent (authorization boundary, not a leak).
     */
    suspend fun getSessionForWorkspace(
        id: ConversationSessionId,
        workspaceId: String
    ): ConversationSession?

    /**
     * WORKSPACE-AUTHORIZED load with full turn history (for resume) — a
     * session of another workspace returns null.
     */
    suspend fun getSessionWithTurnsForWorkspace(
        id: ConversationSessionId,
        workspaceId: String
    ): ConversationSessionWithTurns?

    /** Creates or updates a session row. */
    suspend fun upsertSession(session: ConversationSession)

    /**
     * WORKSPACE-AUTHORIZED append: persists one durable turn and bumps the
     * session aggregates atomically — ONLY when the session belongs to
     * [workspaceId]; otherwise nothing is written and `false` is returned.
     */
    suspend fun appendTurnForWorkspace(
        turn: com.example.domain.core.session.ConversationTurn,
        workspaceId: String
    ): Boolean

    /**
     * WORKSPACE-AUTHORIZED delete: deletes a session and all of its turns —
     * ONLY when it belongs to [workspaceId]; returns whether anything was
     * deleted.
     */
    suspend fun deleteSessionForWorkspace(
        id: ConversationSessionId,
        workspaceId: String
    ): Boolean

    /**
     * WORKSPACE-AUTHORIZED model pin update — no-op for a session owned by
     * another workspace. CHAT FINAL CLOSURE (§7 model persistence): returns
     * whether the pin ACTUALLY applied, so callers can verify the durable
     * result instead of treating a silent no-op as success.
     */
    suspend fun updateSessionModelForWorkspace(
        id: ConversationSessionId,
        workspaceId: String,
        modelResourceId: String?,
        modelDisplayName: String?
    ): Boolean

    /**
     * WORKSPACE-AUTHORIZED rename — no-op for a session owned by another
     * workspace. Returns whether the rename applied.
     */
    suspend fun renameSessionForWorkspace(
        id: ConversationSessionId,
        workspaceId: String,
        title: String
    ): Boolean

    // ------------------------------------------------------------------
    // FUNCTIONAL CLOSURE (Phase 1 §9/§10): durable conversational timeline
    // events (capability results + approval blocks). Defaults are the honest
    // "not persisted by this implementation" contract so in-memory test fakes
    // keep compiling; the Room implementation persists for real.
    // ------------------------------------------------------------------

    /**
     * WORKSPACE-AUTHORIZED append of one conversational timeline event
     * (capability result / approval block) — writes ONLY when the session
     * belongs to [workspaceId]; returns whether the row was written.
     */
    suspend fun appendTimelineEventForWorkspace(
        event: com.example.domain.core.session.ConversationTimelineEvent,
        workspaceId: String
    ): Boolean = false

    /**
     * Oldest-first timeline events of one session (workspace-authorized: the
     * caller loads the session first and only then asks for its events).
     */
    suspend fun timelineEventsForSession(
        sessionId: ConversationSessionId
    ): List<com.example.domain.core.session.ConversationTimelineEvent> = emptyList()

    /**
     * WORKSPACE-AUTHORIZED + SESSION-BOUND approval-state transition of a
     * persisted approval block (the conversation-visible mirror of the REAL
     * gate decision). The update applies ONLY to the event carrying
     * [approvalId] inside [sessionId] (RESIDUAL CLOSURE: an approvalId that
     * belongs to a different session can never flip that session's block).
     * Returns whether a row was updated.
     */
    suspend fun updateTimelineEventApprovalStateForWorkspace(
        sessionId: ConversationSessionId,
        approvalId: String,
        state: String,
        workspaceId: String
    ): Boolean = false
}
