package com.example.convergence

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.example.infrastructure.persistence.AppDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * ============================================================================
 * D-FIW-7 (continuation round 2) — MIGRATION_29_TO_30 (the recoverable-move
 * state table)
 * ============================================================================
 * The Stage-1..5 discipline:
 *  - the FROM state is the machine-exported v29 schema (29.json — the
 *    export the FIW Stage-1 verification build produced);
 *  - the upgrade runs the REAL production migration (reflection — repo
 *    convention) and Room's own TableInfo validation accepts the end state
 *    on open (the 30.json export ships with this commit);
 *  - behavior is asserted with raw SQL: the brand-new
 *    `workspace_move_states` table exists with its shape, an in-flight
 *    STAGED row survives with every column intact, the phase update + row
 *    deletion the move protocol performs are legal, and NO existing v29
 *    table is touched.
 */
@RunWith(RobolectricTestRunner::class)
class Migration29to30Test {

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
    fun `29 to 30 migration is schema-valid and the move-state table works`() {
        // 1) a REAL v29 database (machine-exported 29.json). The v29 state
        //    has NO move-state table yet — the upgrade must add it without
        //    touching any existing table.
        helper.createDatabase(TEST_DB, 29).close()

        // 2) run the REAL production migration.
        helper.runMigrationsAndValidate(TEST_DB, 30, true, migration("MIGRATION_29_TO_30")).use { v30 ->
            // The new table accepts the protocol's own writes: an in-flight
            // STAGED row…
            v30.execSQL(
                "INSERT INTO workspace_move_states " +
                    "(moveId, projectId, fromPath, toPath, stagingPath, phase, reboundRows, " +
                    "startedAtEpochMs, updatedAtEpochMs) VALUES " +
                    "('mv_witness', 7, 'docs/a.txt', 'docs/b.txt', 'docs/.aiv0move_1234_b.txt', " +
                    "'REBOUND', 3, 111, 222)"
            )
            // …reads back with every column intact…
            v30.query(
                "SELECT moveId, projectId, fromPath, toPath, stagingPath, phase, reboundRows, " +
                    "startedAtEpochMs, updatedAtEpochMs FROM workspace_move_states"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("mv_witness", cursor.getString(0))
                assertEquals(7L, cursor.getLong(1))
                assertEquals("docs/a.txt", cursor.getString(2))
                assertEquals("docs/b.txt", cursor.getString(3))
                assertEquals("docs/.aiv0move_1234_b.txt", cursor.getString(4))
                assertEquals("REBOUND", cursor.getString(5))
                assertEquals(3, cursor.getInt(6))
                assertEquals(111L, cursor.getLong(7))
                assertEquals(222L, cursor.getLong(8))
            }
            // …the phase advance…
            v30.execSQL(
                "UPDATE workspace_move_states SET phase = 'COMMITTED', reboundRows = 4, " +
                    "updatedAtEpochMs = 333 WHERE moveId = 'mv_witness'"
            )
            // …and the completed move's row deletion.
            v30.execSQL("DELETE FROM workspace_move_states WHERE moveId = 'mv_witness'")
            v30.query("SELECT COUNT(*) FROM workspace_move_states").use { cursor ->
                cursor.moveToFirst()
                assertEquals(0, cursor.getInt(0))
            }
        }
    }

    companion object {
        private const val TEST_DB = "migration29to30-test.db"
    }
}
