package com.example.infrastructure.persistence.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.infrastructure.persistence.entities.ArtifactEntity
import com.example.infrastructure.persistence.entities.AuditEventEntity
import com.example.infrastructure.persistence.entities.ProjectDependencyEntity
import com.example.infrastructure.persistence.entities.ProjectSnapshotEntity

/**
 * ============================================================================
 * DB v16 DAOs — REPAIR ORDER §7/§24/§26/§30
 * ============================================================================
 * Every query here is SCOPE-AWARE: cross-scope reads are impossible by
 * construction (workspace/project predicates in SQL, not in callers).
 */

@Dao
interface ArtifactDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(artifact: ArtifactEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(artifacts: List<ArtifactEntity>)

    /** WORKSPACE-AUTHORIZED load (project filter optional). */
    @Query(
        "SELECT * FROM artifacts WHERE workspaceId = :workspaceId " +
                "AND (:projectId IS NULL OR projectId = :projectId) " +
                "ORDER BY updatedAtEpochMs DESC LIMIT :limit"
    )
    suspend fun forWorkspace(workspaceId: String, projectId: Long? = null, limit: Int = 200): List<ArtifactEntity>

    /** PROJECT-PRIVATE load — a sibling project's artifacts are invisible. */
    @Query("SELECT * FROM artifacts WHERE projectId = :projectId ORDER BY updatedAtEpochMs DESC LIMIT :limit")
    suspend fun forProject(projectId: Long, limit: Int = 200): List<ArtifactEntity>

    /** APPLICATION-scoped artifacts (workspaceId IS NULL). */
    @Query("SELECT * FROM artifacts WHERE workspaceId IS NULL ORDER BY updatedAtEpochMs DESC LIMIT :limit")
    suspend fun forApplication(limit: Int = 200): List<ArtifactEntity>

    @Query("SELECT * FROM artifacts WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): ArtifactEntity?

    /** WORKSPACE-AUTHORIZED single load. */
    @Query("SELECT * FROM artifacts WHERE id = :id AND workspaceId = :workspaceId LIMIT 1")
    suspend fun byIdForWorkspace(id: String, workspaceId: String): ArtifactEntity?

    /** PROJECT-AUTHORIZED single load (cross-project = NOT FOUND). */
    @Query("SELECT * FROM artifacts WHERE id = :id AND projectId = :projectId LIMIT 1")
    suspend fun byIdForProject(id: String, projectId: Long): ArtifactEntity?

    @Query("DELETE FROM artifacts WHERE id = :id")
    suspend fun deleteById(id: String)

    /**
     * FIW Stage 1 (v29): the session-restore join — every artifact produced
     * inside one WORKSPACE-AUTHORIZED session (another workspace's session
     * artifact is NOT FOUND). Ordered oldest-first so the assistant-entry
     * attachment mirrors render chronologically.
     */
    @Query(
        "SELECT * FROM artifacts WHERE sessionId = :sessionId " +
                "AND workspaceId = :workspaceId ORDER BY createdAtEpochMs ASC"
    )
    suspend fun forSessionTurns(workspaceId: String, sessionId: String): List<ArtifactEntity>

    @Query("DELETE FROM artifacts WHERE projectId = :projectId")
    suspend fun deleteForProject(projectId: Long)

    /** CLOSURE P1 (transfer): identity-preserving workspace rebind for a
     *  project's artifacts (inside the verified-move transaction). */
    @Query("UPDATE artifacts SET workspaceId = :targetWorkspaceId WHERE projectId = :projectId")
    suspend fun rebindWorkspaceForProject(projectId: Long, targetWorkspaceId: String)

    @Query("DELETE FROM artifacts WHERE workspaceId = :workspaceId")
    suspend fun deleteForWorkspace(workspaceId: String)

    @Query("SELECT COUNT(*) FROM artifacts WHERE workspaceId = :workspaceId")
    suspend fun countForWorkspace(workspaceId: String): Int

    /** ID-collision check for import idempotency. */
    @Query("SELECT COUNT(*) FROM artifacts WHERE id = :id")
    suspend fun countById(id: String): Int

    /**
     * D-FIW-8 (Execution Center): the artifacts one execution/task produced
     * (workspace-AUTHORIZED — another workspace's artifact is NOT FOUND).
     * Covers rows written by the save-assistant-result path (executionId,
     * v29 turnId path) and the governed file-registration path (taskId).
     * Query-only — no schema change (both columns pre-exist).
     */
    @Query(
        "SELECT * FROM artifacts WHERE workspaceId = :workspaceId " +
            "AND ((executionId IS NOT NULL AND executionId = :executionId) " +
            "     OR (taskId IS NOT NULL AND taskId = :taskId)) " +
            "ORDER BY createdAtEpochMs ASC"
    )
    suspend fun forExecutionOrTask(workspaceId: String, executionId: String, taskId: String): List<ArtifactEntity>

    /**
     * D-FIW-7 (FIW Stage 2 + continuation round 2): reference-rebinding for
     * a sandbox rename/move — every artifact of the project whose storageUri
     * is the moved path OR lives under it is repointed to the new path
     * (prefix-rewritten). The row's bytes/hash are NOT touched (a pointer
     * fix, not a content edit); the updatedAt stamp records the rebind.
     *
     * The prefix match uses an ESCAPED LIKE pattern (§6.2): '%' and '_' in
     * file names are LITERALS, never wildcards — moving `folder_1` never
     * touches `folder 1`/`folderX1`/`fold%r`. The caller passes the
     * pre-escaped `fromLike` pattern (escaped-from + "/%") and the escape
     * character; the substr rewrite still measures the RAW fromPath.
     */
    @Query(
        "UPDATE artifacts SET storageUri = :toPath || substr(storageUri, length(:fromPath) + 1), " +
            "updatedAtEpochMs = :now WHERE projectId = :projectId " +
            "AND (storageUri = :fromPath OR storageUri LIKE :fromLike ESCAPE :escape)"
    )
    suspend fun rebindStorageUriPrefix(
        projectId: Long,
        fromPath: String,
        toPath: String,
        now: Long,
        fromLike: String,
        escape: String
    ): Int

    /** CLOSURE §8 (versioning): the artifact's current version pointer. */
    @Query("UPDATE artifacts SET currentVersion = :version, storageUri = :storageUri, sizeBytes = :sizeBytes, contentHash = :contentHash, updatedAtEpochMs = :now WHERE id = :id")
    suspend fun advanceVersion(id: String, version: Int, storageUri: String, sizeBytes: Long, contentHash: String?, now: Long)

    @Query("UPDATE artifacts SET indexingState = :state, updatedAtEpochMs = :now WHERE id = :id")
    suspend fun updateIndexingState(id: String, state: String, now: Long)

    /**
     * PHASE 5 (P5-F3, Contract V1.2 §4.3.5): one page of the artifacts OWNED by
     * exactly (workspaceId, projectId) — both predicates are mandatory (never
     * nullable). STABLE order (updatedAtEpochMs DESC, id ASC) with a keyset
     * cursor: the next page starts strictly after (beforeUpdatedAt, afterId).
     * With a null cursor the whole ordering is returned from the top.
     */
    @Query(
        "SELECT * FROM artifacts WHERE workspaceId = :workspaceId AND projectId = :projectId " +
            "AND (:beforeUpdatedAt IS NULL OR updatedAtEpochMs < :beforeUpdatedAt " +
            "     OR (updatedAtEpochMs = :beforeUpdatedAt AND id > :afterId)) " +
            "ORDER BY updatedAtEpochMs DESC, id ASC LIMIT :limit"
    )
    suspend fun forProjectPage(
        workspaceId: String,
        projectId: Long,
        beforeUpdatedAt: Long?,
        afterId: String?,
        limit: Int
    ): List<ArtifactEntity>

    /** PHASE 5 (P5-F3): exactly-owned single load — (workspaceId, projectId) both mandatory. */
    @Query("SELECT * FROM artifacts WHERE id = :id AND workspaceId = :workspaceId AND projectId = :projectId LIMIT 1")
    suspend fun byIdForProjectInWorkspace(id: String, workspaceId: String, projectId: Long): ArtifactEntity?

    /** Global browser search — respects scope predicates, never bypasses them. */
    @Query(
        "SELECT * FROM artifacts WHERE (:workspaceId IS NULL OR workspaceId = :workspaceId) " +
                "AND (:projectId IS NULL OR projectId = :projectId) " +
                "AND (:nameContains IS NULL OR name LIKE '%' || :nameContains || '%') " +
                "ORDER BY updatedAtEpochMs DESC LIMIT :limit"
    )
    suspend fun search(
        workspaceId: String? = null,
        projectId: Long? = null,
        nameContains: String? = null,
        limit: Int = 200
    ): List<ArtifactEntity>
}

/**
 * CLOSURE §8 (DB v20) — append-only artifact version history.
 */
@Dao
interface ArtifactVersionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(version: com.example.infrastructure.persistence.entities.ArtifactVersionEntity)

    @Query("SELECT * FROM artifact_versions WHERE artifactId = :artifactId ORDER BY version ASC")
    suspend fun forArtifact(artifactId: String): List<com.example.infrastructure.persistence.entities.ArtifactVersionEntity>

    @Query("SELECT * FROM artifact_versions WHERE artifactId = :artifactId AND version = :version LIMIT 1")
    suspend fun byArtifactAndVersion(artifactId: String, version: Int): com.example.infrastructure.persistence.entities.ArtifactVersionEntity?

    @Query("SELECT MAX(version) FROM artifact_versions WHERE artifactId = :artifactId")
    suspend fun maxVersion(artifactId: String): Int?

    @Query("DELETE FROM artifact_versions WHERE artifactId = :artifactId")
    suspend fun deleteForArtifact(artifactId: String)

    @Query("DELETE FROM artifact_versions WHERE artifactId IN (SELECT id FROM artifacts WHERE projectId = :projectId)")
    suspend fun deleteForProject(projectId: Long)

    /**
     * D-FIW-7 (FIW Stage 2 + continuation round 2): the version history's
     * pointer fix for a rename/move — version rows of the PROJECT's artifacts
     * whose storageUri is the moved path or lives under it are repointed
     * (same prefix rewrite as the artifacts rebind). Bytes/hashes are
     * untouched: this is a path POINTER fix, not a history rewrite — the
     * version chain stays append-only in content and order.
     *
     * The prefix match uses an ESCAPED LIKE pattern (§6.2) — '%'/'_' inside
     * file names are LITERALS, never wildcards.
     */
    @Query(
        "UPDATE artifact_versions SET storageUri = :toPath || substr(storageUri, length(:fromPath) + 1) " +
            "WHERE artifactId IN (SELECT id FROM artifacts WHERE projectId = :projectId) " +
            "AND (storageUri = :fromPath OR storageUri LIKE :fromLike ESCAPE :escape)"
    )
    suspend fun rebindStorageUriPrefix(
        projectId: Long,
        fromPath: String,
        toPath: String,
        fromLike: String,
        escape: String
    ): Int
}

@Dao
interface ProjectDependencyDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(dependency: ProjectDependencyEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(dependencies: List<ProjectDependencyEntity>)

    @Query("SELECT * FROM project_dependencies WHERE projectId = :projectId")
    suspend fun forProject(projectId: Long): List<ProjectDependencyEntity>

    @Query("SELECT COUNT(*) FROM project_dependencies WHERE projectId = :projectId AND requirement = 'REQUIRED' AND status != 'RESOLVED'")
    suspend fun unresolvedRequiredCount(projectId: Long): Int

    @Query("DELETE FROM project_dependencies WHERE projectId = :projectId")
    suspend fun deleteForProject(projectId: Long)

    @Query("DELETE FROM project_dependencies WHERE projectId = :projectId AND type = :type AND `key` = :key")
    suspend fun deleteOne(projectId: Long, type: String, key: String)
}

@Dao
interface ProjectSnapshotDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(snapshot: ProjectSnapshotEntity)

    @Query("SELECT * FROM project_snapshots WHERE projectId = :projectId ORDER BY createdAtEpochMs DESC")
    suspend fun forProject(projectId: Long): List<ProjectSnapshotEntity>

    /** CLOSURE §4.4 (restore): bare-id lookup for snapshot restore. */
    @Query("SELECT * FROM project_snapshots WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): ProjectSnapshotEntity?

    @Query("SELECT * FROM project_snapshots WHERE id = :id AND projectId = :projectId LIMIT 1")
    suspend fun byIdForProject(id: String, projectId: Long): ProjectSnapshotEntity?

    @Query("DELETE FROM project_snapshots WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM project_snapshots WHERE projectId = :projectId")
    suspend fun deleteForProject(projectId: Long)

    @Query("SELECT COUNT(*) FROM project_snapshots WHERE projectId = :projectId")
    suspend fun countForProject(projectId: Long): Int
}

@Dao
interface AuditEventDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: AuditEventEntity): Long

    @Query("SELECT * FROM audit_events ORDER BY occurredAtEpochMs DESC LIMIT :limit")
    suspend fun recent(limit: Int = 100): List<AuditEventEntity>

    /**
     * GAP-24 (Design Closure 2026, ADR-8): live unscoped stream — the
     * unified audit reader in RoomTelemetryRepository combines this with
     * `audit_trail` so BOTH audit tables feed the activity feed (previously
     * this table had zero readers while its richer sibling fed nothing).
     */
    @Query("SELECT * FROM audit_events ORDER BY occurredAtEpochMs DESC LIMIT :limit")
    fun observeRecent(limit: Int = 100): kotlinx.coroutines.flow.Flow<List<AuditEventEntity>>

    @Query("SELECT * FROM audit_events WHERE workspaceId = :workspaceId ORDER BY occurredAtEpochMs DESC LIMIT :limit")
    suspend fun forWorkspace(workspaceId: String, limit: Int = 100): List<AuditEventEntity>

    @Query("SELECT * FROM audit_events WHERE workspaceId = :workspaceId ORDER BY occurredAtEpochMs DESC LIMIT :limit")
    fun observeForWorkspace(workspaceId: String, limit: Int = 100): kotlinx.coroutines.flow.Flow<List<AuditEventEntity>>

    @Query("SELECT * FROM audit_events WHERE projectId = :projectId ORDER BY occurredAtEpochMs DESC LIMIT :limit")
    suspend fun forProject(projectId: Long, limit: Int = 100): List<AuditEventEntity>

    @Query("SELECT * FROM audit_events WHERE action = :action ORDER BY occurredAtEpochMs DESC LIMIT :limit")
    suspend fun forAction(action: String, limit: Int = 100): List<AuditEventEntity>

    @Query("SELECT COUNT(*) FROM audit_events WHERE workspaceId = :workspaceId")
    suspend fun countForWorkspace(workspaceId: String): Int
}
