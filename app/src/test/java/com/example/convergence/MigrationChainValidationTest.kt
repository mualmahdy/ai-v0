package com.example.convergence

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.infrastructure.persistence.AppDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * ============================================================================
 * GAP-01 / GAP-18 (Design Closure 2026, ADR-1) — Migration Chain Identity Test
 * ============================================================================
 *
 * WHAT THIS PROVES
 * ----------------
 * That a real upgrading device survives the full migration path: the raw
 * SQLite database is migrated by the REAL production Migration objects and
 * then validated by ROOM ITSELF (RoomOpenHelper.onUpgrade →
 * onValidateSchema → TableInfo comparison). If the post-migration schema
 * does not match the entity-declared schema — column affinity, NOT NULL,
 * default values, primary keys or indices — Room throws
 * `IllegalStateException: Migration didn't properly handle ...` and this
 * test fails. This is the exact mechanism that crashed upgraded devices
 * before GAP-01 was fixed, so it is the acceptance test for the fix.
 *
 * WHY NOT MigrationTestHelper
 * ---------------------------
 * MigrationTestHelper needs an exported schema JSON for EVERY version
 * (1.json … 16.json). exportSchema was `false` from the first commit, so
 * historical JSONs were never produced and cannot be honestly regenerated
 * without recompiling fifteen historical revisions. This test achieves the
 * SAME guarantee (Room's own validation of the end state) using:
 *   - the v1 schema reconstructed from git history (commit c7d61a1 —
 *     the v1 entity definitions, i.e. what a v1 device actually had), and
 *   - the REAL migration objects, applied by Room's own open path.
 *
 * PATHS COVERED
 * -------------
 *  1. v1  → v16 : the full 15-step chain (any historically shipped device).
 *  2. v15 → v16 : the last step only (the concrete upgrade the Design
 *     Closure called out as the P0 risk).
 *
 * Both paths also assert DATA SURVIVAL (no destructive migration, no row
 * loss) and the GAP-01 reconciliation indices.
 */
@RunWith(RobolectricTestRunner::class)
class MigrationChainValidationTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext<Context>()
    }

    // ------------------------------------------------------------------
    // Real production migrations (via reflection — repo convention, see
    // Migration15to16Test). ALL_MIGRATIONS is a private companion field of
    // AppDatabase; Kotlin compiles it to a static field.
    // ------------------------------------------------------------------
    @Suppress("UNCHECKED_CAST")
    private fun allMigrations(): Array<Migration> {
        val field = AppDatabase::class.java.getDeclaredField("ALL_MIGRATIONS")
        field.isAccessible = true
        return field.get(null) as Array<Migration>
    }

    /**
     * The v1 schema exactly as a v1 device had it (git c7d61a1): four
     * tables — projects, sessions, memory_records, execution_logs — with
     * Room-generated semantics (columns, NOT NULL, PKs). No indices: the
     * v1 entities declared none.
     */
    private fun createV1Schema(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS projects (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                name TEXT NOT NULL,
                description TEXT,
                rootPath TEXT NOT NULL,
                createdAtEpochMs INTEGER NOT NULL,
                updatedAtEpochMs INTEGER NOT NULL,
                isArchived INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS sessions (
                sessionId TEXT NOT NULL PRIMARY KEY,
                projectId INTEGER NOT NULL,
                title TEXT NOT NULL,
                assignedAgentId TEXT NOT NULL,
                activeModelId TEXT NOT NULL,
                createdAtEpochMs INTEGER NOT NULL,
                updatedAtEpochMs INTEGER NOT NULL,
                totalTokensConsumed INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS memory_records (
                id TEXT NOT NULL PRIMARY KEY,
                text TEXT NOT NULL,
                vectorDimension INTEGER NOT NULL,
                vectorJson TEXT NOT NULL,
                source TEXT NOT NULL,
                confidence REAL NOT NULL,
                createdAtEpochMs INTEGER NOT NULL,
                lastAccessedEpochMs INTEGER NOT NULL,
                accessCount INTEGER NOT NULL,
                isArchived INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS execution_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                executionId TEXT NOT NULL,
                sessionId TEXT NOT NULL,
                eventType TEXT NOT NULL,
                payloadJson TEXT NOT NULL,
                timestampEpochMs INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    /**
     * Rows that must SURVIVE the whole chain (proves migrations are not
     * destructive and the v15→v16 lifecycle backfill behaves).
     */
    private fun seedV1Data(db: SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT INTO projects (name, description, rootPath, createdAtEpochMs, updatedAtEpochMs, isArchived) " +
                "VALUES ('GapActive', null, 'gap/active', 100, 111, 0)"
        )
        db.execSQL(
            "INSERT INTO projects (name, description, rootPath, createdAtEpochMs, updatedAtEpochMs, isArchived) " +
                "VALUES ('GapArchived', null, 'gap/archived', 100, 222, 1)"
        )
        db.execSQL(
            "INSERT INTO memory_records (id, text, vectorDimension, vectorJson, source, confidence, createdAtEpochMs, lastAccessedEpochMs, accessCount, isArchived) " +
                "VALUES ('mem1', 'gap memory', 2, '[0.1,0.9]', 'TEST', 0.9, 100, 100, 1, 0)"
        )
        db.execSQL(
            "INSERT INTO execution_logs (executionId, sessionId, eventType, payloadJson, timestampEpochMs) " +
                "VALUES ('exec1', 'sess1', 'TASK_STARTED', '{}', 100)"
        )
        db.execSQL(
            "INSERT INTO execution_logs (executionId, sessionId, eventType, payloadJson, timestampEpochMs) " +
                "VALUES ('exec1', 'sess1', 'TASK_COMPLETED', '{}', 200)"
        )
    }

    /**
     * Creates a raw FILE database seeded with the v1 schema + data, then
     * applies migrations 1→[targetVersion] manually (bypassing Room's open
     * path) and stamps user_version. The next Room open then performs ONLY
     * the remaining step(s) and — critically — runs Room's real migration
     * validation on the result.
     */
    private fun createRawDatabaseUpgradedTo(dbName: String, targetVersion: Int): Context {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        createV1Schema(db)
                        seedV1Data(db)
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        // Handled manually below — Room performs the real upgrade.
                    }
                })
                .build()
        )
        helper.writableDatabase.use { db ->
            val migrations = allMigrations()
                .filter { it.endVersion <= targetVersion }
                .sortedBy { it.startVersion }
            migrations.forEach { it.migrate(db) }
            db.execSQL("PRAGMA user_version = $targetVersion")
        }
        helper.close()
        return context
    }

    // ------------------------------------------------------------------
    // PATH 1: v1 → v16 (the full chain — any historically shipped device)
    // ------------------------------------------------------------------

    @Test
    fun `full upgrade chain v1 to v16 passes Room's own schema validation`() {
        // Seed a file database that IS a v1 database (only v1 tables + data).
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name("gap01-v1.db")
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        createV1Schema(db)
                        seedV1Data(db)
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        // Room performs the real upgrade below.
                    }
                })
                .build()
        )
        helper.writableDatabase.close()
        helper.close()

        // Open with Room + ALL real migrations: runs 1→2→…→16 inside
        // RoomOpenHelper.onUpgrade, then onValidateSchema compares the
        // resulting schema with the entity-declared schema. Any mismatch
        // (column/NOT NULL/default/PK/index) throws
        // IllegalStateException("Migration didn't properly handle: ...").
        val room = Room.databaseBuilder(context, AppDatabase::class.java, "gap01-v1.db")
            .addMigrations(*allMigrations())
            .allowMainThreadQueries()
            .build()
        val db = room.openHelper.writableDatabase // <-- the real upgrade happens here

        try {
            // Version converged to 19 (v16→v17 drops the three dead GAP-08
            // tables; v17→v18 adds chat_turns.attachmentsJson — Task 2 §16;
            // v18→v19 adds chat_turns.sourcesJson + chat_timeline_events —
            // FUNCTIONAL CLOSURE Phase 1 §9).
            db.query("PRAGMA user_version").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(31, c.getInt(0)) // v31: approval scope binding columns
            }

            // STAGE 2 (v25): the pricing/metering/itemized-cost group exists
            // after the full chain, with its seed reference data and all
            // eighteen immutability triggers.
            for (table in listOf(
                "unit_definition", "metric_definition", "pricing_profile", "pricing_profile_version",
                "pricing_component", "pricing_tier", "usage_record", "usage_measurement",
                "cost_calculation", "cost_calculation_input", "cost_calculation_line", "cost_calculation_line_input"
            )) {
                db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='" + table + "'").use { c ->
                    assertTrue("Stage-2 table " + table + " must exist after the full chain", c.moveToFirst())
                }
            }
            db.query("SELECT COUNT(*) FROM metric_definition").use { c ->
                assertTrue(c.moveToFirst()); assertEquals("seed metrics present", 4, c.getInt(0))
            }
            db.query(
                "SELECT COUNT(*) FROM sqlite_master WHERE type='trigger' AND tbl_name IN " +
                    "('pricing_profile_version','pricing_component','pricing_tier','usage_record'," +
                    "'usage_measurement','cost_calculation','cost_calculation_input'," +
                    "'cost_calculation_line','cost_calculation_line_input')"
            ).use { c ->
                assertTrue(c.moveToFirst()); assertEquals("18 Stage-2 immutability triggers", 18, c.getInt(0))
            }

            // STAGE 3 (v26): the reconciliation/billing/FX/entitlement group
            // exists after the full chain, with the seventeen G03/G04/ADR-B2
            // triggers (immutability + finality machine + draft guards).
            for (table in listOf(
                "currency_conversion_rule", "provider_billing_record", "reconciliation_record",
                "reconciliation_inclusion", "reconciliation_adjustment",
                "entitlement_record", "entitlement_consumption"
            )) {
                db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='" + table + "'").use { c ->
                    assertTrue("Stage-3 table " + table + " must exist after the full chain", c.moveToFirst())
                }
            }
            db.query(
                "SELECT COUNT(*) FROM sqlite_master WHERE type='trigger' AND tbl_name IN " +
                    "('currency_conversion_rule','provider_billing_record','reconciliation_record'," +
                    "'reconciliation_inclusion','reconciliation_adjustment','entitlement_consumption')"
            ).use { c ->
                assertTrue(c.moveToFirst())
                // 18 = the seventeen Stage-3 triggers PLUS the Stage-4
                // finalize guard that lives on reconciliation_record (I-35).
                assertEquals("17 Stage-3 triggers + the Stage-4 finalize guard", 18, c.getInt(0))
            }

            // STAGE 4 (v27): the evidence & sources network — the acquisition
            // chain, canonical model registry, observation domain, metric
            // relations, resource constraints, evidence + the 12 typed link
            // tables, with the seventeen Stage-4 triggers (evidence/observation
            // immutability, provider coherence, cycle guards, and the
            // PRIMARY-evidence-at-authorization guard family I-35).
            for (table in listOf(
                "provider", "provider_integration", "provider_scope_node",
                "provider_capability_manifest", "capability_statement",
                "credential_reference", "credential_binding", "access_context",
                "acquisition_run", "model", "provider_model_record",
                "model_identity_match", "model_offering", "request_operation",
                "provider_request_attempt", "freshness_policy", "metric_relationship",
                "resource_constraint", "observation", "evidence",
                "currency_conversion_rule_evidence", "entitlement_evidence",
                "metric_relationship_evidence", "model_identity_match_evidence",
                "observation_evidence", "pricing_component_evidence",
                "pricing_profile_evidence", "pricing_profile_version_evidence",
                "provider_billing_record_evidence", "reconciliation_evidence",
                "resource_constraint_evidence", "usage_record_evidence"
            )) {
                db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='" + table + "'").use { c ->
                    assertTrue("Stage-4 table " + table + " must exist after the full chain", c.moveToFirst())
                }
            }
            db.query(
                "SELECT COUNT(*) FROM sqlite_master WHERE type='trigger' AND name IN " +
                    "('trg_provider_scope_no_cycle_insert','trg_provider_scope_no_cycle_update'," +
                    "'trg_manifest_provider_integration_insert','trg_acquisition_provider_integration_insert'," +
                    "'trg_observation_subject_provider_insert','trg_credential_binding_provider_match_insert'," +
                    "'trg_credential_binding_provider_match_update','trg_attempt_context_offering_provider_insert'," +
                    "'trg_attempt_credential_context_insert','trg_no_update_evidence','trg_no_delete_evidence'," +
                    "'trg_no_update_observation','trg_no_delete_observation','trg_finalize_requires_primary_evidence'," +
                    "'trg_match_verified_requires_primary_evidence'," +
                    "'trg_metric_relation_active_requires_primary_evidence'," +
                    "'trg_resource_constraint_active_requires_primary_evidence')"
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("17 Stage-4 triggers (I-32/I-35 families, by name — reconciliation_record also carries the Stage-3 G04 family)", 17, c.getInt(0))
            }

            // STAGE 5 (v28): the derived-state projection + the G05 policy
            // freeze — the second Phase-4 increment. The four tables and
            // their four triggers (the two unique-active guards with the
            // seven CASE arms, the defensive subject guard, and the G05
            // governing-version freeze) complete the cumulative chain.
            for (table in listOf(
                "current_resource_state", "current_resource_state_source",
                "scope_internal_dimension", "scope_custom_dimension"
            )) {
                db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='" + table + "'").use { c ->
                    assertTrue("Stage-5 table " + table + " must exist after the full chain", c.moveToFirst())
                }
            }
            db.query(
                "SELECT COUNT(*) FROM sqlite_master WHERE type='trigger' AND name IN " +
                    "('trg_current_state_unique_active_insert','trg_current_state_unique_active_update'," +
                    "'trg_current_state_subject_provider_insert'," +
                    "'trg_budget_policy_version_freeze_when_governing')"
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("the four Stage-5 triggers (incl. the G05 freeze)", 4, c.getInt(0))
            }

            // FIW Stage 1 (v29 — the result→artifact linkage): the additive
            // column and its covering index exist after the full chain.
            db.query("PRAGMA table_info(artifacts)").use { c ->
                var found = false
                while (c.moveToNext()) {
                    if (c.getString(c.getColumnIndexOrThrow("name")) == "turnId") found = true
                }
                assertTrue("the v29 turnId column exists after the full chain", found)
            }
            db.query(
                "SELECT COUNT(*) FROM sqlite_master WHERE type='index' AND name='index_artifacts_sessionId_turnId'"
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("the v29 (sessionId, turnId) covering index", 1, c.getInt(0))
            }

            // G10 cumulative integrity: the migrated database passes
            // SQLite's own consistency self-check — no index corruption,
            // no orphaned pages across the whole v1→v28 path.
            db.query("PRAGMA integrity_check").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("integrity_check must report ok after the full chain", "ok", c.getString(0))
            }

            // Room accepted the migrated schema: it wrote its identity hash.
            db.query("SELECT identity_hash FROM room_master_table").use { c ->
                assertTrue("room_master_table must contain the identity hash after validation", c.moveToFirst())
                assertTrue(c.getString(0).isNotBlank())
            }

            // The legacy sessions remnant was dropped by MIGRATION_11_TO_12.
            db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='sessions'").use { c ->
                assertFalse("legacy sessions table must be dropped", c.moveToFirst())
            }

            // GAP-01 reconciliation indices exist on the migrated database.
            for (indexName in listOf(
                "index_tasks_projectId",
                "index_knowledge_documents_projectId",
                "index_memory_records_workspaceId",
                "index_tool_audit_log_callerAgentId"
            )) {
                db.query("SELECT name FROM sqlite_master WHERE type='index' AND name='$indexName'").use { c ->
                    assertTrue("$indexName must exist after the full chain", c.moveToFirst())
                }
            }

            // DATA SURVIVAL: nothing was destroyed across 15 migrations.
            db.query("SELECT COUNT(*) FROM projects").use { c ->
                assertTrue(c.moveToFirst()); assertEquals(2, c.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM memory_records").use { c ->
                assertTrue(c.moveToFirst()); assertEquals(1, c.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM execution_logs").use { c ->
                assertTrue(c.moveToFirst()); assertEquals(2, c.getInt(0))
            }

            // v15→v16 lifecycle backfill: isArchived=1 → lifecycleState='ARCHIVED'
            // (with archivedAtEpochMs backfilled from updatedAtEpochMs).
            db.query(
                "SELECT lifecycleState, archivedAtEpochMs FROM projects WHERE name='GapArchived'"
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("ARCHIVED", c.getString(0))
                assertEquals(222L, c.getLong(1))
            }
            db.query(
                "SELECT lifecycleState, archivedAtEpochMs FROM projects WHERE name='GapActive'"
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("ACTIVE", c.getString(0))
                assertTrue(c.isNull(1))
            }

            // Memory content survived intact (text + vector).
            db.query("SELECT text, vectorJson, confidence FROM memory_records WHERE id='mem1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("gap memory", c.getString(0))
                assertEquals("[0.1,0.9]", c.getString(1))
                assertEquals(0.9f, c.getFloat(2), 0.0001f)
            }

            // v23 (STAGE 1, approved 2026-10-14): the accounting budget core
            // exists on the fully-migrated database with ALL ten protections
            // (upgraded devices get the triggers from MIGRATION_22_TO_23 —
            // fresh installs get them from the onCreate callback).
            for (table in listOf(
                "scope_descriptor", "budget_policy", "budget_period",
                "budget_hold", "budget_ledger_entry", "budget_hold_settlement"
            )) {
                db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='$table'").use { c ->
                    assertTrue("budget core table $table must exist after the full chain", c.moveToFirst())
                }
            }
            // Build-fix 2026-10-16 (first real execution on the full chain):
            // one of the ten trigger names (trg_hold_settlement_currency_insert)
            // does NOT match the old `LIKE 'trg_budget%'` pattern — the count
            // query saw 9 and failed while all ten triggers existed
            // (Migration22to23Test's explicit-name assertion passes on the
            // same DDL). Assert the exact ten names instead of a pattern.
            for (triggerName in listOf(
                "trg_budget_period_currency_via_policy_insert",
                "trg_budget_hold_currency_insert",
                "trg_budget_ledger_currency_insert",
                "trg_hold_settlement_currency_insert",
                "trg_budget_policy_no_self_scope_insert",
                "trg_budget_policy_no_self_scope_update",
                "trg_budget_hold_settlement_amount_insert",
                "trg_budget_period_limit_immutable_after_posting",
                "trg_budget_ledger_no_update_posted",
                "trg_budget_ledger_no_delete"
            )) {
                db.query("SELECT name FROM sqlite_master WHERE type='trigger' AND name='$triggerName'").use { c ->
                    assertTrue("budget trigger $triggerName must exist after the full chain", c.moveToFirst())
                }
            }
            // v24: budget_allocations.allocatedAmountMicro is nullable on the
            // upgraded database (NF-2 fix — UNKNOWN stays UNKNOWN).
            db.query("PRAGMA table_info(budget_allocations)").use { c ->
                var found = false
                while (c.moveToNext()) {
                    if (c.getString(1) == "allocatedAmountMicro") {
                        found = true
                        assertEquals("allocatedAmountMicro must be nullable after v24", 0, c.getInt(3))
                    }
                }
                assertTrue("allocatedAmountMicro column must exist", found)
            }
        } finally {
            room.close()
        }
    }

    // ------------------------------------------------------------------
    // PATH 2: v15 → v16 (the concrete P0 upgrade scenario from the audit)
    // ------------------------------------------------------------------

    @Test
    fun `v15 to v16 upgrade passes Room's own schema validation`() {
        createRawDatabaseUpgradedTo("gap01-v15.db", 15)

        val room = Room.databaseBuilder(context, AppDatabase::class.java, "gap01-v15.db")
            .addMigrations(*allMigrations())
            .allowMainThreadQueries()
            .build()
        // Runs ONLY MIGRATION_15_TO_16, then validates the end state.
        val db = room.openHelper.writableDatabase

        try {
            db.query("PRAGMA user_version").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(31, c.getInt(0)) // v31: approval scope binding columns
            }
            // Validation accepted → identity hash written.
            db.query("SELECT identity_hash FROM room_master_table").use { c ->
                assertTrue(c.moveToFirst())
                assertTrue(c.getString(0).isNotBlank())
            }
            // The missing tool_audit_log index was reconciled by 15→16.
            db.query(
                "SELECT name FROM sqlite_master WHERE type='index' AND name='index_tool_audit_log_callerAgentId'"
            ).use { c ->
                assertTrue("callerAgentId index must be reconciled by 15→16", c.moveToFirst())
            }
            // Data still intact.
            db.query("SELECT COUNT(*) FROM projects").use { c ->
                assertTrue(c.moveToFirst()); assertEquals(2, c.getInt(0))
            }
            db.query(
                "SELECT lifecycleState FROM projects WHERE name='GapArchived'"
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("ARCHIVED", c.getString(0))
            }
            db.query("SELECT COUNT(*) FROM execution_logs").use { c ->
                assertTrue(c.moveToFirst()); assertEquals(2, c.getInt(0))
            }
        } finally {
            room.close()
        }
    }

    // ------------------------------------------------------------------
    // PATH 3: fresh install parity — the schema Room CREATES for a new
    // device must itself validate (guards the @ColumnInfo defaultValue
    // annotations added by GAP-01 against typos: a fresh open runs the
    // same TableInfo comparison via checkIdentity).
    // ------------------------------------------------------------------

    @Test
    fun `fresh v16 database opens and validates cleanly`() {
        val room = Room.databaseBuilder(context, AppDatabase::class.java, "gap01-fresh.db")
            .addMigrations(*allMigrations())
            .allowMainThreadQueries()
            .build()
        val db = room.openHelper.writableDatabase
        try {
            db.query("PRAGMA user_version").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(31, c.getInt(0)) // v31: approval scope binding columns
            }
            db.query("SELECT identity_hash FROM room_master_table").use { c ->
                assertTrue(c.moveToFirst())
                assertTrue(c.getString(0).isNotBlank())
            }
        } finally {
            room.close()
        }
    }
}
