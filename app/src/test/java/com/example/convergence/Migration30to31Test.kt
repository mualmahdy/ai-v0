package com.example.convergence

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.example.infrastructure.persistence.AppDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * ============================================================================
 * Contract AI-V0-SEC-SBX-02 §A6 — MIGRATION_30_TO_31 (approval scope binding)
 * ============================================================================
 * Same discipline as Migration29to30Test: the FROM state is the machine-exported
 * v30 schema, the upgrade runs the REAL production migration, Room's TableInfo
 * validation accepts the end state (31.json ships with this change), and the
 * behaviour is asserted with raw SQL: a pre-v30 approval row survives with every
 * scope column NULL (unbound), a v31 row carries its full scope, and the
 * one-shot consumption UPDATE is a compare-and-set that fires exactly once.
 */
@RunWith(RobolectricTestRunner::class)
class Migration30to31Test {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java
    )

    @Suppress("UNCHECKED_CAST")
    private fun migration(name: String): androidx.room.migration.Migration {
        val field = AppDatabase::class.java.getDeclaredField(name)
        field.isAccessible = true
        return field.get(null) as androidx.room.migration.Migration
    }

    @Test
    fun `30 to 31 migration is schema-valid and approvals carry their scope`() {
        helper.createDatabase(TEST_DB, 30).use { v30 ->
            v30.execSQL(
                "INSERT INTO human_approval_requests (approvalId, executionId, toolName, riskLevel, prompt, " +
                    "justification, requestedAtEpochMs, expiresAtEpochMs, resolution) VALUES " +
                    "('apr_legacy', 'exec_old', 'delete_file', 'HIGH', 'delete?', 'test', 1, 9999999999999, 'APPROVED')"
            )
        }
        helper.runMigrationsAndValidate(TEST_DB, 31, true, migration("MIGRATION_30_TO_31")).use { v31 ->
            // A pre-v31 approval is unbound: every scope column is NULL and the row is intact.
            v31.query(
                "SELECT resolution, principalId, workspaceId, projectId, toolCallId, runId, runnerId, " +
                    "runnerPolicyDigest, contentBinding, manifestDigest, resourceLimits, consumedAtEpochMs, isTokenConsumed " +
                    "FROM human_approval_requests WHERE approvalId = 'apr_legacy'"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("APPROVED", cursor.getString(0))
                for (column in 1..11) assertTrue("column $column should be null", cursor.isNull(column))
                assertEquals(0, cursor.getInt(12))
            }
            // A v31 approval carries its full scope…
            v31.execSQL(
                "INSERT INTO human_approval_requests (approvalId, executionId, toolName, riskLevel, prompt, " +
                    "justification, requestedAtEpochMs, expiresAtEpochMs, resolution, principalId, workspaceId, projectId, " +
                    "toolCallId, runId, runnerId, runnerPolicyDigest, contentBinding, manifestDigest, resourceLimits) VALUES " +
                    "('apr_bound', 'exec_1', 'run_code', 'CRITICAL', 'p', 'j', 1, 9999999999999, 'APPROVED', 'agent', 'ws', 7, " +
                    "'call_1', 'run_1', 'runner', 'digest', 'binding', 'manifest', 'limits')"
            )
            v31.query(
                "SELECT principalId, workspaceId, projectId, toolCallId, runId, runnerId, runnerPolicyDigest, " +
                    "contentBinding, manifestDigest, resourceLimits FROM human_approval_requests WHERE approvalId = 'apr_bound'"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("agent", cursor.getString(0))
                assertEquals("ws", cursor.getString(1))
                assertEquals(7L, cursor.getLong(2))
                assertEquals(listOf("call_1", "run_1", "runner", "digest", "binding", "manifest", "limits"), (3..9).map { cursor.getString(it) })
            }
            // …and the one-shot consumption is a compare-and-set: exactly one UPDATE affects the row.
            val sql = "UPDATE human_approval_requests SET isTokenConsumed = 1, consumedAtEpochMs = ? " +
                "WHERE approvalId = 'apr_bound' AND isTokenConsumed = 0"
            assertEquals(1, v31.compileStatement(sql).use { it.bindLong(1, 555L); it.executeUpdateDelete() })
            assertEquals(0, v31.compileStatement(sql).use { it.bindLong(1, 556L); it.executeUpdateDelete() })
            v31.query("SELECT consumedAtEpochMs, isTokenConsumed FROM human_approval_requests WHERE approvalId = 'apr_bound'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(555L, cursor.getLong(0))
                assertEquals(1, cursor.getInt(1))
            }
            v31.query("SELECT isTokenConsumed FROM human_approval_requests WHERE approvalId = 'apr_legacy'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertFalse(cursor.getInt(0) == 1)
            }
        }
    }

    companion object {
        private const val TEST_DB = "migration30to31-test.db"
    }
}
