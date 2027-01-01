package com.example.infrastructure.persistence.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.infrastructure.persistence.entities.HumanApprovalRequestEntity

/**
 * P1-15 / audit 2026 §17: DAO for the DURABLE human approval store.
 */
@Dao
interface HumanApprovalRequestDao {

    @Query("SELECT * FROM human_approval_requests WHERE approvalId = :approvalId LIMIT 1")
    suspend fun find(approvalId: String): HumanApprovalRequestEntity?

    @Query(
        "SELECT * FROM human_approval_requests WHERE executionId = :executionId " +
            "AND toolName = :toolName AND resolution = 'PENDING' LIMIT 1"
    )
    suspend fun findPendingFor(executionId: String, toolName: String): HumanApprovalRequestEntity?

    /** REPAIR ORDER §3B/§2.2 — the approval SURFACE query: all pending requests. */
    @Query("SELECT * FROM human_approval_requests WHERE resolution = 'PENDING' ORDER BY requestedAtEpochMs DESC LIMIT :limit")
    suspend fun findPending(limit: Int = 50): List<HumanApprovalRequestEntity>

    /**
     * GAP-02 (Design Closure 2026, ADR-2c): the token TRANSPORT query —
     * APPROVED, unconsumed, unexpired request for (executionId, toolName).
     */
    @Query(
        "SELECT * FROM human_approval_requests WHERE executionId = :executionId " +
            "AND toolName = :toolName AND resolution = 'APPROVED' AND isTokenConsumed = 0 " +
            "AND expiresAtEpochMs > :nowEpochMs ORDER BY resolvedAtEpochMs DESC LIMIT 1"
    )
    suspend fun findApprovedFor(executionId: String, toolName: String, nowEpochMs: Long): HumanApprovalRequestEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: HumanApprovalRequestEntity)

    @Query(
        "UPDATE human_approval_requests SET resolution = :resolution, resolvedBy = :resolvedBy, " +
            "resolvedAtEpochMs = :resolvedAtEpochMs WHERE approvalId = :approvalId"
    )
    suspend fun resolve(approvalId: String, resolution: String, resolvedBy: String, resolvedAtEpochMs: Long)

    /** Compare-and-set on PENDING: 1 when this call applied the decision, 0 when it was already resolved. */
    @Query(
        "UPDATE human_approval_requests SET resolution = :resolution, resolvedBy = :resolvedBy, " +
            "resolvedAtEpochMs = :resolvedAtEpochMs WHERE approvalId = :approvalId AND resolution = 'PENDING' " +
            "AND expiresAtEpochMs >= :resolvedAtEpochMs"
    )
    suspend fun resolveIfPending(approvalId: String, resolution: String, resolvedBy: String, resolvedAtEpochMs: Long): Int

    @Query(
        "UPDATE human_approval_requests SET resolution = 'EXPIRED', resolvedBy = 'system:ttl', " +
            "resolvedAtEpochMs = :nowEpochMs WHERE resolution = 'PENDING' AND expiresAtEpochMs < :nowEpochMs"
    )
    suspend fun expireStale(nowEpochMs: Long): Int

    /** ONE-SHOT compare-and-set: affects a row only while the token is unconsumed; 1 = this caller consumed it. */
    @Query("UPDATE human_approval_requests SET isTokenConsumed = 1, consumedAtEpochMs = :consumedAtEpochMs WHERE approvalId = :approvalId AND isTokenConsumed = 0")
    suspend fun markTokenConsumed(approvalId: String, consumedAtEpochMs: Long): Int

    @Query("SELECT COUNT(*) FROM human_approval_requests WHERE approvalId = :approvalId AND isTokenConsumed = 1")
    suspend fun isTokenConsumed(approvalId: String): Int

    @Query("SELECT COUNT(*) FROM human_approval_requests")
    suspend fun countAll(): Int

    /** CLOSURE §10 (Governance Center): the FULL decision history. */
    @Query("SELECT * FROM human_approval_requests ORDER BY requestedAtEpochMs DESC LIMIT :limit")
    suspend fun recentHistory(limit: Int = 200): List<HumanApprovalRequestEntity>

    /**
     * D-FIW-8 (Execution Center): EVERY approval of one execution — pending
     * first (by request time), then the resolved history. The executionId
     * index already exists (P1-15); query-only, no schema change.
     */
    @Query(
        "SELECT * FROM human_approval_requests WHERE executionId = :executionId " +
            "ORDER BY (resolution = 'PENDING') DESC, requestedAtEpochMs ASC"
    )
    suspend fun forExecution(executionId: String): List<HumanApprovalRequestEntity>
}
