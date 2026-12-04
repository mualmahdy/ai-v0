package com.example.rctevd

import com.example.domain.core.Outcome
import com.example.domain.core.storage.StorageFailure
import com.example.domain.core.storage.WorkspaceFileEntry
import com.example.domain.ports.storage.WorkspaceStoragePort
import com.example.infrastructure.skills.CleanArchitectureScaffolderSkill
import com.example.infrastructure.skills.SecurityAuditorSkill
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ============================================================================
 * RCTEVD المرحلة السابعة — صدق نتائج المهارات
 * ============================================================================
 *
 * CleanArchitectureScaffolderSkill must NEVER report full success when
 * writes failed — per-file results with an honest full/partial/failed
 * verdict (previously even 0/3 files written returned "تم بنجاح").
 * SecurityAuditorSkill must describe itself as a limited heuristic scan —
 * never a comprehensive audit that declares the project safe.
 */
class SkillHonestyTest {

    /**
     * Scripted storage: writes to paths matching [failPaths] fail with an
     * explicit error; everything else succeeds (mirrors the port contract).
     */
    private class ScriptedStorage(private val failPaths: Set<String> = emptySet()) : WorkspaceStoragePort {
        val written = mutableListOf<String>()

        override suspend fun readFile(projectId: Long, relativePath: String): Outcome<String, StorageFailure> =
            Outcome.Error(StorageFailure.FileNotFound(relativePath))

        override suspend fun readFileBytes(projectId: Long, relativePath: String): Outcome<ByteArray, StorageFailure> =
            Outcome.Error(StorageFailure.FileNotFound(relativePath))

        override suspend fun writeFile(projectId: Long, relativePath: String, content: String): Outcome<Unit, StorageFailure> =
            if (relativePath in failPaths) {
                Outcome.Error(StorageFailure.AccessDenied(relativePath, "write rejected (scripted failure)"))
            } else {
                written.add(relativePath)
                Outcome.Success(Unit)
            }

        override suspend fun moveFile(projectId: Long, fromPath: String, toPath: String): Outcome<Unit, StorageFailure> =
            Outcome.Error(StorageFailure.FileNotFound(fromPath))

        override suspend fun copyFile(projectId: Long, fromPath: String, toPath: String): Outcome<Unit, StorageFailure> =
            Outcome.Error(StorageFailure.FileNotFound(fromPath))

        override suspend fun deleteFile(projectId: Long, relativePath: String): Outcome<Unit, StorageFailure> =
            Outcome.Error(StorageFailure.FileNotFound(relativePath))

        override suspend fun listFiles(projectId: Long, subDirectory: String?): Outcome<List<WorkspaceFileEntry>, StorageFailure> =
            Outcome.Success(emptyList())

        override suspend fun fileExists(projectId: Long, relativePath: String): Boolean = false
    }

    // ------------------------------------------------------------------
    // CleanArchitectureScaffolderSkill — honest partial results
    // ------------------------------------------------------------------

    @Test
    fun `all files written - full success names every file`() = runBlocking {
        val storage = ScriptedStorage()
        val skill = CleanArchitectureScaffolderSkill(storage, projectIdProvider = { 7L })

        val result = skill.execute(mapOf("moduleName" to "inventory"))

        assertTrue("3/3 writes must be a full Success", result is Outcome.Success)
        assertEquals(3, storage.written.size)
        assertTrue((result as Outcome.Success).value.contains("3/3"))
    }

    @Test
    fun `a failed write is never a full success - honest partial verdict`() = runBlocking {
        val storage = ScriptedStorage(
            failPaths = setOf(
                "src/main/java/com/example/inventory/domain/models/DomainModel.kt"
            )
        )
        val skill = CleanArchitectureScaffolderSkill(storage, projectIdProvider = { 7L })

        val result = skill.execute(mapOf("moduleName" to "inventory"))

        assertTrue("2/3 writes must be Degraded — never a full Success", result is Outcome.Degraded)
        val degraded = result as Outcome.Degraded
        assertEquals(2, storage.written.size)
        assertTrue(
            "the partial report names the FAILED file with its reason",
            degraded.partialValue?.contains("DomainModel.kt") == true
        )
        assertFalse(
            "the partial verdict never claims full success",
            degraded.partialValue?.contains("بنجاح كامل") == true
        )
    }

    @Test
    fun `zero files written is an explicit failure - no fake success`() = runBlocking {
        val storage = ScriptedStorage(
            failPaths = setOf(
                "src/main/java/com/example/inventory/domain/models/DomainModel.kt",
                "src/main/java/com/example/inventory/domain/ports/InventoryRepositoryPort.kt",
                "src/main/java/com/example/inventory/application/usecases/GetInventoryUseCase.kt"
            )
        )
        val skill = CleanArchitectureScaffolderSkill(storage, projectIdProvider = { 7L })

        val result = skill.execute(mapOf("moduleName" to "inventory"))

        assertTrue("0/3 writes must be an Error — never a Success", result is Outcome.Error)
        assertEquals(0, storage.written.size)
        assertTrue(
            "the failure names every failed file",
            (result as Outcome.Error).failure.contains("DomainModel.kt")
        )
    }

    @Test
    fun `no project context is an explicit honest rejection`() = runBlocking {
        val storage = ScriptedStorage()
        val skill = CleanArchitectureScaffolderSkill(storage, projectIdProvider = { null })

        val result = skill.execute(mapOf("moduleName" to "inventory"))

        assertTrue(result is Outcome.Error)
        assertTrue((result as Outcome.Error).failure.contains("PROJECT_CONTEXT_REQUIRED"))
        assertEquals(0, storage.written.size)
    }

    // ------------------------------------------------------------------
    // SecurityAuditorSkill — a limited heuristic scan, honestly labeled
    // ------------------------------------------------------------------

    @Test
    fun `the security report labels itself as a limited heuristic scan`() = runBlocking {
        val skill = SecurityAuditorSkill()

        val result = skill.execute(mapOf("content" to "val x = 1"))

        assertTrue(result is Outcome.Success)
        val report = (result as Outcome.Success).value
        assertTrue(
            "the report must describe itself as a limited heuristic scan",
            report.contains("استدلالي محدود")
        )
        assertTrue(
            "the report must state its limitations explicitly",
            report.contains("حدود هذا الفحص")
        )
    }

    @Test
    fun `no pattern match never claims the project is secure`() = runBlocking {
        val skill = SecurityAuditorSkill()

        val result = skill.execute(mapOf("content" to "fun add(a: Int, b: Int) = a + b"))

        assertTrue(result is Outcome.Success)
        val report = (result as Outcome.Success).value
        assertFalse(
            "a pattern miss must never claim the code is secure",
            report.contains("آمنة") && !report.contains("لا يعني")
        )
    }

    @Test
    fun `an actual secret pattern is still detected with the honest framing`() = runBlocking {
        val skill = SecurityAuditorSkill()

        val result = skill.execute(
            mapOf("content" to "val apiKey = \"sk-1234567890abcdefghij\"")
        )

        assertTrue(result is Outcome.Success)
        val report = (result as Outcome.Success).value
        assertTrue("the secret pattern is still detected", report.contains("مفتاح"))
        assertTrue(
            "and the report is still framed as a limited scan",
            report.contains("استدلالي محدود")
        )
    }
}
