package com.example.infrastructure.persistence.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.example.infrastructure.persistence.entities.BudgetAllocationEntity
import com.example.infrastructure.persistence.entities.CapabilityChangeEntity
import com.example.infrastructure.persistence.entities.CapabilityEvidenceEntity
import com.example.infrastructure.persistence.entities.CostLedgerEntryEntity
import com.example.infrastructure.persistence.entities.PricingEntryEntity
import com.example.infrastructure.persistence.entities.RadarCapabilityStateEntity
import com.example.infrastructure.persistence.entities.RadarRecommendationEntity
import kotlinx.coroutines.flow.Flow

/**
 * ============================================================================
 * Governance Phase DAOs — Capability Radar + Economic Budget (Room v10)
 * ============================================================================
 */

@Dao
interface CapabilityEvidenceDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(evidence: CapabilityEvidenceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(evidence: List<CapabilityEvidenceEntity>)

    @Query(
        "SELECT * FROM capability_evidence WHERE capabilityKey = :capabilityKey " +
            "AND (:workspaceId IS NULL OR workspaceId IS NULL OR workspaceId = :workspaceId) " +
            "ORDER BY timestampEpochMs DESC LIMIT :limit"
    )
    suspend fun recentForCapability(
        capabilityKey: String,
        workspaceId: String?,
        limit: Int
    ): List<CapabilityEvidenceEntity>

    @Query("SELECT * FROM capability_evidence WHERE executionId = :executionId ORDER BY timestampEpochMs ASC")
    suspend fun forExecution(executionId: String): List<CapabilityEvidenceEntity>

    @Query("SELECT COUNT(*) FROM capability_evidence WHERE capabilityKey = :capabilityKey")
    suspend fun countForCapability(capabilityKey: String): Int

    @Query("DELETE FROM capability_evidence WHERE timestampEpochMs < :epochMs")
    suspend fun pruneOlderThan(epochMs: Long)
}

@Dao
interface RadarCapabilityStateDao {
    @Upsert
    suspend fun upsert(status: RadarCapabilityStateEntity)

    @Upsert
    suspend fun upsertAll(statuses: List<RadarCapabilityStateEntity>)

    @Query(
        "SELECT * FROM radar_capability_states WHERE capabilityKey = :capabilityKey " +
            "AND workspaceId = :workspaceId LIMIT 1"
    )
    suspend fun get(capabilityKey: String, workspaceId: String): RadarCapabilityStateEntity?

    @Query("SELECT * FROM radar_capability_states WHERE workspaceId = :workspaceId")
    suspend fun forWorkspace(workspaceId: String): List<RadarCapabilityStateEntity>

    @Query("SELECT * FROM radar_capability_states WHERE workspaceId = :workspaceId")
    fun observeForWorkspace(workspaceId: String): Flow<List<RadarCapabilityStateEntity>>
}

@Dao
interface CapabilityChangeDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(change: CapabilityChangeEntity)

    @Query(
        "SELECT * FROM capability_changes WHERE " +
            "(:workspaceId IS NULL OR workspaceId IS NULL OR workspaceId = :workspaceId) " +
            "ORDER BY detectedAtEpochMs DESC LIMIT :limit"
    )
    suspend fun recentForWorkspace(workspaceId: String?, limit: Int): List<CapabilityChangeEntity>

    @Query(
        "SELECT * FROM capability_changes WHERE " +
            "(:workspaceId IS NULL OR workspaceId IS NULL OR workspaceId = :workspaceId) " +
            "ORDER BY detectedAtEpochMs DESC LIMIT :limit"
    )
    fun observeForWorkspace(workspaceId: String?, limit: Int): Flow<List<CapabilityChangeEntity>>
}

@Dao
interface RadarRecommendationDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(recommendations: List<RadarRecommendationEntity>)

    @Query(
        "SELECT * FROM radar_recommendations WHERE " +
            "(:workspaceId IS NULL OR workspaceId IS NULL OR workspaceId = :workspaceId) " +
            "AND isDismissed = 0 ORDER BY createdAtEpochMs DESC"
    )
    suspend fun activeForWorkspace(workspaceId: String?): List<RadarRecommendationEntity>

    @Query(
        "SELECT * FROM radar_recommendations WHERE " +
            "(:workspaceId IS NULL OR workspaceId IS NULL OR workspaceId = :workspaceId) " +
            "AND isDismissed = 0 ORDER BY createdAtEpochMs DESC"
    )
    fun observeForWorkspace(workspaceId: String?): Flow<List<RadarRecommendationEntity>>

    @Query("UPDATE radar_recommendations SET isDismissed = 1 WHERE id = :id")
    suspend fun dismiss(id: String)
}

@Dao
interface PricingEntryDao {
    @Upsert
    suspend fun upsert(entry: PricingEntryEntity)

    @Query("SELECT * FROM pricing_entries WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): PricingEntryEntity?

    @Query("SELECT * FROM pricing_entries ORDER BY providerId, scopeType")
    suspend fun all(): List<PricingEntryEntity>

    @Query("SELECT * FROM pricing_entries ORDER BY providerId, scopeType")
    fun observeAll(): Flow<List<PricingEntryEntity>>

    @Query(
        "SELECT * FROM pricing_entries WHERE providerId = :providerId " +
            "AND effectiveFromEpochMs <= :atEpochMs " +
            "AND (effectiveToEpochMs IS NULL OR effectiveToEpochMs >= :atEpochMs)"
    )
    suspend fun effectiveForProvider(providerId: String, atEpochMs: Long): List<PricingEntryEntity>

    @Query("DELETE FROM pricing_entries WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface CostLedgerEntryDao {
    /** ADR-B4 layer 1 (approved 2026-10-14): ABORT, not REPLACE — a
     *  duplicate ledger id must FAIL LOUDLY, never silently replace an
     *  existing financial record (risk ز-4). */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entry: CostLedgerEntryEntity)

    @Query("SELECT * FROM cost_ledger_entries WHERE executionId = :executionId ORDER BY timestampEpochMs ASC")
    suspend fun forExecution(executionId: String): List<CostLedgerEntryEntity>

    @Query(
        "SELECT * FROM cost_ledger_entries WHERE workspaceId = :workspaceId " +
            "ORDER BY timestampEpochMs DESC LIMIT :limit"
    )
    suspend fun recentForWorkspace(workspaceId: String, limit: Int): List<CostLedgerEntryEntity>

    @Query(
        "SELECT * FROM cost_ledger_entries WHERE workspaceId = :workspaceId " +
            "ORDER BY timestampEpochMs DESC"
    )
    fun observeForWorkspace(workspaceId: String): Flow<List<CostLedgerEntryEntity>>

    /** Consumed cost sum for a scope. NULL workspace dimension rows count
     *  toward every scope evaluation that matches the other dimension. */
    @Query(
        "SELECT COALESCE(SUM(costAmountMicro), 0) FROM cost_ledger_entries WHERE " +
            "(CASE WHEN :scopeType = 'WORKSPACE' THEN workspaceId = :scopeId " +
            "      WHEN :scopeType = 'AGENT' THEN agentId = :scopeId " +
            "      WHEN :scopeType = 'TASK' THEN taskId = :scopeId " +
            "      WHEN :scopeType = 'EXECUTION' THEN executionId = :scopeId " +
            "      WHEN :scopeType = 'PROVIDER' THEN providerId = :scopeId " +
            "      WHEN :scopeType = 'SERVICE' THEN serviceId = :scopeId " +
            "      WHEN :scopeType = 'MODEL' THEN modelId = :scopeId " +
            "      ELSE 1 END) " +
            "AND currency = :currency AND costStatus != 'UNKNOWN'"
    )
    suspend fun consumedCostMicro(scopeType: String, scopeId: String, currency: String): Long

    @Query(
        "SELECT COUNT(*) FROM cost_ledger_entries WHERE " +
            "(CASE WHEN :scopeType = 'WORKSPACE' THEN workspaceId = :scopeId " +
            "      WHEN :scopeType = 'AGENT' THEN agentId = :scopeId " +
            "      WHEN :scopeType = 'TASK' THEN taskId = :scopeId " +
            "      WHEN :scopeType = 'EXECUTION' THEN executionId = :scopeId " +
            "      WHEN :scopeType = 'PROVIDER' THEN providerId = :scopeId " +
            "      WHEN :scopeType = 'SERVICE' THEN serviceId = :scopeId " +
            "      WHEN :scopeType = 'MODEL' THEN modelId = :scopeId " +
            "      ELSE 1 END) " +
            "AND currency = :currency AND costStatus = 'UNKNOWN'"
    )
    suspend fun unknownCostRecordCount(scopeType: String, scopeId: String, currency: String): Int

    @Query(
        "SELECT COUNT(*) FROM cost_ledger_entries WHERE " +
            "(CASE WHEN :scopeType = 'WORKSPACE' THEN workspaceId = :scopeId " +
            "      WHEN :scopeType = 'AGENT' THEN agentId = :scopeId " +
            "      WHEN :scopeType = 'TASK' THEN taskId = :scopeId " +
            "      WHEN :scopeType = 'EXECUTION' THEN executionId = :scopeId " +
            "      WHEN :scopeType = 'PROVIDER' THEN providerId = :scopeId " +
            "      WHEN :scopeType = 'SERVICE' THEN serviceId = :scopeId " +
            "      WHEN :scopeType = 'MODEL' THEN modelId = :scopeId " +
            "      ELSE 1 END)"
    )
    suspend fun recordCountForScope(scopeType: String, scopeId: String): Int

    @Query(
        "SELECT COALESCE(SUM(totalTokens), 0) FROM cost_ledger_entries WHERE " +
            "(CASE WHEN :scopeType = 'WORKSPACE' THEN workspaceId = :scopeId " +
            "      WHEN :scopeType = 'AGENT' THEN agentId = :scopeId " +
            "      WHEN :scopeType = 'TASK' THEN taskId = :scopeId " +
            "      WHEN :scopeType = 'EXECUTION' THEN executionId = :scopeId " +
            "      WHEN :scopeType = 'PROVIDER' THEN providerId = :scopeId " +
            "      WHEN :scopeType = 'SERVICE' THEN serviceId = :scopeId " +
            "      WHEN :scopeType = 'MODEL' THEN modelId = :scopeId " +
            "      ELSE 1 END)"
    )
    suspend fun tokensConsumed(scopeType: String, scopeId: String): Long

    @Query(
        "SELECT * FROM cost_ledger_entries WHERE " +
            "(:modelId IS NULL OR modelId = :modelId) " +
            "AND (:providerId IS NULL OR providerId = :providerId) " +
            "ORDER BY timestampEpochMs DESC LIMIT :limit"
    )
    suspend fun recentForIdentity(
        providerId: String?,
        modelId: String?,
        limit: Int
    ): List<CostLedgerEntryEntity>

    // ADR-B2 (approved 2026-10-14): the physical-delete path for the COST
    // LEDGER is REMOVED. Financial records are Class A retention data —
    // immutable, never pruned; archival happens via export, not deletion.
    // (This method had no production caller — removal closes the latent
    // hazard documented as EC-1 in the Stage-0 evidence audit.)

    // ---- D-FIW-4 (FIW Stage 3 + continuation round 2): the ACTUAL-cost
    // dimension aggregates ----
    // Workspace-scoped GROUP BYs over the attribution ledger. The grouping
    // key includes the CURRENCY (a mixed-currency workspace never merges
    // USD + EUR + SDG into one number — the continuation review's §5.3
    // defect) and the sums are SPLIT by cost class: ACTUAL and ESTIMATED
    // keep SEPARATE fields (an estimate never wears the "actual" label —
    // §5.2). KNOWN ACTUAL costs sum; UNKNOWN-cost rows are COUNTED (never
    // summed into a number — a missing amount is evidence, not zero). Rows
    // whose dimension is NULL stay invisible in that dimension (an
    // unattributed row has no model to group under — it is not folded into
    // a fabricated "unknown" bucket that would look like a real identity).

    @Query(
        "SELECT modelId AS dimKey, currency AS currency, COUNT(*) AS entries, " +
            "COALESCE(SUM(CASE WHEN costAmountMicro IS NOT NULL AND costStatus = 'ACTUAL' AND isEstimate = 0 THEN costAmountMicro ELSE 0 END), 0) AS knownCostMicro, " +
            "COALESCE(SUM(CASE WHEN costAmountMicro IS NOT NULL AND (costStatus = 'ESTIMATED' OR isEstimate = 1) THEN costAmountMicro ELSE 0 END), 0) AS estimatedCostMicro, " +
            "SUM(CASE WHEN costAmountMicro IS NOT NULL AND (costStatus = 'ESTIMATED' OR isEstimate = 1) THEN 1 ELSE 0 END) AS estimatedEntries, " +
            "SUM(CASE WHEN costAmountMicro IS NULL OR costStatus = 'UNKNOWN' THEN 1 ELSE 0 END) AS unknownEntries, " +
            "COALESCE(SUM(totalTokens), 0) AS tokens " +
            "FROM cost_ledger_entries WHERE workspaceId = :workspaceId AND modelId IS NOT NULL " +
            "GROUP BY modelId, currency ORDER BY knownCostMicro DESC, currency ASC"
    )
    fun costByModelFlow(workspaceId: String): Flow<List<CostDimensionRow>>

    @Query(
        "SELECT agentId AS dimKey, currency AS currency, COUNT(*) AS entries, " +
            "COALESCE(SUM(CASE WHEN costAmountMicro IS NOT NULL AND costStatus = 'ACTUAL' AND isEstimate = 0 THEN costAmountMicro ELSE 0 END), 0) AS knownCostMicro, " +
            "COALESCE(SUM(CASE WHEN costAmountMicro IS NOT NULL AND (costStatus = 'ESTIMATED' OR isEstimate = 1) THEN costAmountMicro ELSE 0 END), 0) AS estimatedCostMicro, " +
            "SUM(CASE WHEN costAmountMicro IS NOT NULL AND (costStatus = 'ESTIMATED' OR isEstimate = 1) THEN 1 ELSE 0 END) AS estimatedEntries, " +
            "SUM(CASE WHEN costAmountMicro IS NULL OR costStatus = 'UNKNOWN' THEN 1 ELSE 0 END) AS unknownEntries, " +
            "COALESCE(SUM(totalTokens), 0) AS tokens " +
            "FROM cost_ledger_entries WHERE workspaceId = :workspaceId AND agentId IS NOT NULL " +
            "GROUP BY agentId, currency ORDER BY knownCostMicro DESC, currency ASC"
    )
    fun costByAgentFlow(workspaceId: String): Flow<List<CostDimensionRow>>

    @Query(
        "SELECT taskId AS dimKey, currency AS currency, COUNT(*) AS entries, " +
            "COALESCE(SUM(CASE WHEN costAmountMicro IS NOT NULL AND costStatus = 'ACTUAL' AND isEstimate = 0 THEN costAmountMicro ELSE 0 END), 0) AS knownCostMicro, " +
            "COALESCE(SUM(CASE WHEN costAmountMicro IS NOT NULL AND (costStatus = 'ESTIMATED' OR isEstimate = 1) THEN costAmountMicro ELSE 0 END), 0) AS estimatedCostMicro, " +
            "SUM(CASE WHEN costAmountMicro IS NOT NULL AND (costStatus = 'ESTIMATED' OR isEstimate = 1) THEN 1 ELSE 0 END) AS estimatedEntries, " +
            "SUM(CASE WHEN costAmountMicro IS NULL OR costStatus = 'UNKNOWN' THEN 1 ELSE 0 END) AS unknownEntries, " +
            "COALESCE(SUM(totalTokens), 0) AS tokens " +
            "FROM cost_ledger_entries WHERE workspaceId = :workspaceId AND taskId IS NOT NULL " +
            "GROUP BY taskId, currency ORDER BY knownCostMicro DESC, currency ASC"
    )
    fun costByTaskFlow(workspaceId: String): Flow<List<CostDimensionRow>>

    // ------------------------------------------------------------------
    // PHASE 6 (P6-R01 — the P0 closure): the WORKSPACE-SCOPED ACTUAL cost
    // by PROVIDER, over the attribution ledger (`cost_ledger_entries`) —
    // the one cost chain whose rows carry a PROVEN workspace attribution
    // (written with every FIW usage record). The pattern is the
    // costByModel/Agent/Task contract verbatim: (dimKey, currency)-grouped
    // (currencies never merge — §5.3), ACTUAL and ESTIMATED sums in
    // SEPARATE fields (§5.2), UNKNOWN-cost rows COUNTED (never summed — a
    // missing amount is evidence, not zero), and rows whose providerId is
    // NULL stay out of the dimension (an unattributed row has no provider
    // to group under — never a fabricated "unknown" bucket). This feed —
    // NOT the pricing-chain CALCULATED query — is what the Budget
    // Providers & Models section may present as this workspace's cost.
    // ------------------------------------------------------------------
    @Query(
        "SELECT providerId AS dimKey, currency AS currency, COUNT(*) AS entries, " +
            "COALESCE(SUM(CASE WHEN costAmountMicro IS NOT NULL AND costStatus = 'ACTUAL' AND isEstimate = 0 THEN costAmountMicro ELSE 0 END), 0) AS knownCostMicro, " +
            "COALESCE(SUM(CASE WHEN costAmountMicro IS NOT NULL AND (costStatus = 'ESTIMATED' OR isEstimate = 1) THEN costAmountMicro ELSE 0 END), 0) AS estimatedCostMicro, " +
            "SUM(CASE WHEN costAmountMicro IS NOT NULL AND (costStatus = 'ESTIMATED' OR isEstimate = 1) THEN 1 ELSE 0 END) AS estimatedEntries, " +
            "SUM(CASE WHEN costAmountMicro IS NULL OR costStatus = 'UNKNOWN' THEN 1 ELSE 0 END) AS unknownEntries, " +
            "COALESCE(SUM(totalTokens), 0) AS tokens " +
            "FROM cost_ledger_entries WHERE workspaceId = :workspaceId AND providerId IS NOT NULL " +
            "GROUP BY providerId, currency ORDER BY knownCostMicro DESC, currency ASC"
    )
    fun costByProviderFlow(workspaceId: String): Flow<List<CostDimensionRow>>
}

/**
 * D-FIW-4: one dimension's ACTUAL-cost aggregate (see the DAO queries).
 * Continuation round 2: the row is now (dimKey, CURRENCY)-scoped with the
 * ACTUAL and ESTIMATED sums in SEPARATE fields — the display layer never
 * merges currencies and never labels an estimate "actual".
 */
data class CostDimensionRow(
    val dimKey: String,
    /** The currency of THIS aggregate — currencies never merge. */
    val currency: String,
    val entries: Int,
    /** Known ACTUAL cost in micro units (this dimKey + this currency). */
    val knownCostMicro: Long,
    /** Known ESTIMATED cost in micro units (kept separate — §5.2). */
    val estimatedCostMicro: Long,
    /** Rows carrying a known ESTIMATE (counted, not folded into entries). */
    val estimatedEntries: Int,
    val unknownEntries: Int,
    val tokens: Long
)

@Dao
interface BudgetAllocationDao {
    @Upsert
    suspend fun upsert(allocation: BudgetAllocationEntity)

    @Query("SELECT * FROM budget_allocations WHERE scopeType = :scopeType AND scopeId = :scopeId LIMIT 1")
    suspend fun forScope(scopeType: String, scopeId: String): BudgetAllocationEntity?

    @Query("SELECT * FROM budget_allocations WHERE scopeType = :scopeType AND isActive = 1")
    suspend fun forType(scopeType: String): List<BudgetAllocationEntity>

    @Query("SELECT * FROM budget_allocations")
    suspend fun all(): List<BudgetAllocationEntity>

    @Query("SELECT * FROM budget_allocations")
    fun observeAll(): Flow<List<BudgetAllocationEntity>>

    @Query("UPDATE budget_allocations SET isActive = 0, updatedAtEpochMs = :now WHERE scopeType = :scopeType AND scopeId = :scopeId")
    suspend fun deactivate(scopeType: String, scopeId: String, now: Long)
}
