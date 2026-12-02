package com.example.convergence

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.domain.core.session.TurnAttachment
import com.example.infrastructure.persistence.AppDatabase
import com.example.infrastructure.persistence.TurnAttachmentJsonCodec
import com.example.infrastructure.persistence.entities.ArtifactEntity
import com.example.infrastructure.persistence.entities.ArtifactVersionEntity
import com.example.infrastructure.persistence.entities.ConversationSessionEntity
import com.example.infrastructure.persistence.entities.ConversationTurnEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.ConcurrentHashMap

/**
 * ============================================================================
 * WorkspaceEntryMoveServiceTest — D-FIW-7 (FIW Stage 2 acceptance: the
 * reference-rebinding move)
 * ============================================================================
 *
 * Over REAL in-memory Room + a directory-aware in-memory storage port:
 *
 *  - a FOLDER move rebinds every recorded reference that lives under the
 *    moved prefix: artifacts.storageUri, artifact_versions.storageUri and
 *    the chat_turns.attachmentsJson copies — while a foreign project's
 *    same-path rows and untouched-path rows stay exactly as they were;
 *  - a single FILE move rebinds the exact reference;
 *  - destination-exists / into-own-subtree are refused with NOTHING
 *    touched (disk or DB);
 *  - a COMMIT-phase disk failure is COMPENSATED: the rebind is rolled
 *    back and the entry stays at its original path.
 */
@RunWith(RobolectricTestRunner::class)
class WorkspaceEntryMoveServiceTest {

    /** Directory-aware in-memory port: prefix moves, prefix existence. */
    private class FakeDirectoryAwareStorage : com.example.domain.ports.storage.WorkspaceStoragePort {
        private val files = ConcurrentHashMap<String, String>()
        private val dirs = ConcurrentHashMap<String, Boolean>() // directory markers
        /** When non-null, moveFile to THIS destination fails (commit-phase probe). */
        var failMoveTo: String? = null

        private fun key(projectId: Long, path: String) = "$projectId/$path"

        private fun keysUnder(projectId: Long, prefix: String): List<String> =
            files.keys.filter { it.startsWith("$projectId/$prefix/") }

        override suspend fun readFile(projectId: Long, relativePath: String): com.example.domain.core.Outcome<String, com.example.domain.core.storage.StorageFailure> {
            val content = files[key(projectId, relativePath)]
            return if (content == null) com.example.domain.core.Outcome.Error(com.example.domain.core.storage.StorageFailure.FileNotFound(relativePath))
            else com.example.domain.core.Outcome.Success(content)
        }

        override suspend fun readFileBytes(projectId: Long, relativePath: String): com.example.domain.core.Outcome<ByteArray, com.example.domain.core.storage.StorageFailure> =
            when (val read = readFile(projectId, relativePath)) {
                is com.example.domain.core.Outcome.Success -> com.example.domain.core.Outcome.Success(read.value.toByteArray(Charsets.UTF_8))
                is com.example.domain.core.Outcome.Error -> com.example.domain.core.Outcome.Error(read.failure)
                is com.example.domain.core.Outcome.Degraded -> com.example.domain.core.Outcome.Degraded(
                    read.partialValue?.toByteArray(Charsets.UTF_8),
                    read.reason,
                    read.diagnosticMessage
                )
            }

        override suspend fun writeFile(projectId: Long, relativePath: String, content: String): com.example.domain.core.Outcome<Unit, com.example.domain.core.storage.StorageFailure> {
            files[key(projectId, relativePath)] = content
            return com.example.domain.core.Outcome.Success(Unit)
        }

        override suspend fun moveFile(projectId: Long, fromPath: String, toPath: String): com.example.domain.core.Outcome<Unit, com.example.domain.core.storage.StorageFailure> {
            val fromKey = key(projectId, fromPath)
            val toKey = key(projectId, toPath)
            failMoveTo?.let { if (toPath == it) return com.example.domain.core.Outcome.Error(com.example.domain.core.storage.StorageFailure.AccessDenied(toPath, "محاكاة فشل القرص في مرحلة الإتمام.")) }
            return when {
                files.containsKey(fromKey) -> {
                    files[toKey] = files.remove(fromKey)!!
                    com.example.domain.core.Outcome.Success(Unit)
                }
                dirs.containsKey(fromKey) || keysUnder(projectId, fromPath).isNotEmpty() -> {
                    // Directory move: move every file under the prefix.
                    keysUnder(projectId, fromPath).forEach { k ->
                        val rel = k.removePrefix("$projectId/")
                        files[key(projectId, "$toPath/${rel.removePrefix("$fromPath/")}")] = files.remove(k)!!
                    }
                    dirs.remove(fromKey)
                    dirs[toKey] = true
                    com.example.domain.core.Outcome.Success(Unit)
                }
                else -> com.example.domain.core.Outcome.Error(com.example.domain.core.storage.StorageFailure.FileNotFound(fromPath))
            }
        }

        override suspend fun copyFile(projectId: Long, fromPath: String, toPath: String): com.example.domain.core.Outcome<Unit, com.example.domain.core.storage.StorageFailure> {
            files[key(projectId, toPath)] = files[key(projectId, fromPath)]
                ?: return com.example.domain.core.Outcome.Error(com.example.domain.core.storage.StorageFailure.FileNotFound(fromPath))
            return com.example.domain.core.Outcome.Success(Unit)
        }

        override suspend fun listFiles(projectId: Long, subDirectory: String?): com.example.domain.core.Outcome<List<com.example.domain.core.storage.WorkspaceFileEntry>, com.example.domain.core.storage.StorageFailure> {
            val prefix = subDirectory?.trimEnd('/')?.plus("/") ?: ""
            val names = files.keys.filter { it.startsWith("$projectId/$prefix") }
                .map { it.removePrefix("$projectId/$prefix") }
            return com.example.domain.core.Outcome.Success(names.map { com.example.domain.core.storage.WorkspaceFileEntry(it, false) })
        }

        override suspend fun deleteFile(projectId: Long, relativePath: String): com.example.domain.core.Outcome<Unit, com.example.domain.core.storage.StorageFailure> {
            val k = key(projectId, relativePath)
            val removed = files.keys.removeAll { it == k || it.startsWith("$k/") }
            return if (removed) com.example.domain.core.Outcome.Success(Unit) else com.example.domain.core.Outcome.Error(com.example.domain.core.storage.StorageFailure.FileNotFound(relativePath))
        }

        override suspend fun fileExists(projectId: Long, relativePath: String): Boolean {
            val k = key(projectId, relativePath)
            return files.containsKey(k) || dirs.containsKey(k) || keysUnder(projectId, relativePath).isNotEmpty()
        }

        fun seed(projectId: Long, path: String, content: String) {
            files[key(projectId, path)] = content
            // Implicit parent directory markers.
            var parent = path.substringBeforeLast('/', "")
            while (parent.isNotBlank()) {
                dirs[key(projectId, parent)] = true
                parent = parent.substringBeforeLast('/', "")
            }
        }

        fun content(projectId: Long, path: String): String? = files[key(projectId, path)]
    }

    private lateinit var db: AppDatabase
    private lateinit var storage: FakeDirectoryAwareStorage
    private lateinit var service: com.example.application.usecases.WorkspaceEntryMoveService

    private val projectId = 1L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        storage = FakeDirectoryAwareStorage()
        service = com.example.application.usecases.WorkspaceEntryMoveService(db, storage)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seedRecordedReferences() {
        // Disk: a folder with two files (one nested) + an unrelated file.
        storage.seed(projectId, "attachments/folder_1/a.txt", "content-a")
        storage.seed(projectId, "attachments/folder_1/sub/b.md", "content-b")
        storage.seed(projectId, "notes.md", "notes")

        // Artifacts of THIS project pointing under the folder + an unrelated one.
        db.artifactDao().upsert(
            ArtifactEntity(
                id = "art-a", workspaceId = "ws", projectId = projectId,
                type = "FILE", name = "a.txt", mimeType = "text/plain",
                sizeBytes = 8, storageUri = "attachments/folder_1/a.txt",
                createdAtEpochMs = 1, updatedAtEpochMs = 1
            )
        )
        db.artifactDao().upsert(
            ArtifactEntity(
                id = "art-b", workspaceId = "ws", projectId = projectId,
                type = "FILE", name = "b.md", mimeType = "text/markdown",
                sizeBytes = 9, storageUri = "attachments/folder_1/sub/b.md",
                createdAtEpochMs = 2, updatedAtEpochMs = 2
            )
        )
        db.artifactDao().upsert(
            ArtifactEntity(
                id = "art-c", workspaceId = "ws", projectId = projectId,
                type = "FILE", name = "notes.md", mimeType = "text/plain",
                sizeBytes = 5, storageUri = "notes.md",
                createdAtEpochMs = 3, updatedAtEpochMs = 3
            )
        )
        // A FOREIGN project's artifact with the SAME path — never rebound.
        db.artifactDao().upsert(
            ArtifactEntity(
                id = "art-foreign", workspaceId = "ws", projectId = 2L,
                type = "FILE", name = "a.txt", mimeType = "text/plain",
                sizeBytes = 8, storageUri = "attachments/folder_1/a.txt",
                createdAtEpochMs = 4, updatedAtEpochMs = 4
            )
        )
        // The version history v1 row of art-a (pointer under the folder).
        db.artifactVersionDao().upsert(
            ArtifactVersionEntity(
                id = "ver-a-1", artifactId = "art-a", version = 1,
                storageUri = "attachments/folder_1/a.txt",
                sizeBytes = 8, contentHash = null, note = null,
                createdBy = "user", createdAtEpochMs = 1
            )
        )
        // A session of the project with a turn carrying attachment copies.
        db.conversationSessionDao().upsert(
            ConversationSessionEntity(
                sessionId = "sess-1", workspaceId = "ws", title = "جلسة",
                mode = "QUICK_CHAT", projectId = projectId,
                createdAtEpochMs = 1, lastActiveAtEpochMs = 1
            )
        )
        db.conversationTurnDao().insert(
            ConversationTurnEntity(
                turnId = "turn-1", sessionId = "sess-1",
                prompt = "p", answer = "a", createdAtEpochMs = 1,
                attachmentsJson = TurnAttachmentJsonCodec.encode(
                    listOf(
                        TurnAttachment(
                            id = "att-1", name = "a.txt", mimeType = "text/plain",
                            sizeBytes = 8, storageUri = "attachments/folder_1/a.txt",
                            provenance = "SAF_FILE"
                        ),
                        TurnAttachment(
                            id = "att-2", name = "folder", mimeType = "application/zip",
                            sizeBytes = 0, storageUri = "attachments/folder_1",
                            provenance = "SAF_FOLDER_ZIP"
                        )
                    )
                )
            )
        )
    }

    @Test
    fun `moving a folder rebinds artifacts versions and turn attachments`() = runBlocking {
        seedRecordedReferences()
        val outcome = service.moveEntry(projectId, "attachments/folder_1", "attachments/renamed")
        assertTrue(outcome is com.example.domain.core.Outcome.Success)
        assertTrue((outcome as com.example.domain.core.Outcome.Success).value > 0)

        // Disk: the whole tree moved.
        assertEquals("content-a", storage.content(projectId, "attachments/renamed/a.txt"))
        assertEquals("content-b", storage.content(projectId, "attachments/renamed/sub/b.md"))
        assertEquals("notes", storage.content(projectId, "notes.md"))

        // DB: the artifacts of THIS project rebound…
        assertEquals("attachments/renamed/a.txt", db.artifactDao().byId("art-a")?.storageUri)
        assertEquals("attachments/renamed/sub/b.md", db.artifactDao().byId("art-b")?.storageUri)
        // …the unrelated one unchanged…
        assertEquals("notes.md", db.artifactDao().byId("art-c")?.storageUri)
        // …and the FOREIGN project's same-path row untouched (sibling isolation).
        assertEquals(
            "attachments/folder_1/a.txt",
            db.artifactDao().byId("art-foreign")?.storageUri
        )

        // The version-history pointer followed.
        assertEquals(
            "attachments/renamed/a.txt",
            db.artifactVersionDao().byArtifactAndVersion("art-a", 1)?.storageUri
        )

        // The turn's attachment copies followed (exact + prefix references).
        val turn = db.conversationTurnDao().forSessionOnce("sess-1").first()
        val attachments = TurnAttachmentJsonCodec.decode(turn.attachmentsJson)
        assertEquals("attachments/renamed/a.txt", attachments.first { it.id == "att-1" }.storageUri)
        assertEquals("attachments/renamed", attachments.first { it.id == "att-2" }.storageUri)
    }

    @Test
    fun `a single file move rebinds the exact reference`() = runBlocking {
        seedRecordedReferences()
        val outcome = service.moveEntry(projectId, "notes.md", "renamed-notes.md")
        assertTrue(outcome is com.example.domain.core.Outcome.Success)
        assertEquals("notes", storage.content(projectId, "renamed-notes.md"))
        assertEquals("renamed-notes.md", db.artifactDao().byId("art-c")?.storageUri)
        // The folder references stay untouched.
        assertEquals("attachments/folder_1/a.txt", db.artifactDao().byId("art-a")?.storageUri)
    }

    @Test
    fun `destination-exists is refused with nothing touched`() = runBlocking {
        seedRecordedReferences()
        // "notes.md" exists at the root — moving the folder to it must fail.
        val outcome = service.moveEntry(projectId, "attachments/folder_1", "notes.md")
        assertTrue(outcome is com.example.domain.core.Outcome.Error)
        // Disk unchanged.
        assertEquals("content-a", storage.content(projectId, "attachments/folder_1/a.txt"))
        // DB unchanged.
        assertEquals("attachments/folder_1/a.txt", db.artifactDao().byId("art-a")?.storageUri)
    }

    @Test
    fun `moving into own subtree is refused`() = runBlocking {
        seedRecordedReferences()
        val outcome = service.moveEntry(projectId, "attachments/folder_1", "attachments/folder_1/inside")
        assertTrue(outcome is com.example.domain.core.Outcome.Error)
        assertEquals("content-a", storage.content(projectId, "attachments/folder_1/a.txt"))
        assertEquals("attachments/folder_1/a.txt", db.artifactDao().byId("art-a")?.storageUri)
    }

    @Test
    fun `a commit-phase disk failure is compensated - nothing half-moved`() = runBlocking {
        seedRecordedReferences()
        // The final commit rename fails (the staging rename still succeeds).
        storage.failMoveTo = "attachments/renamed"
        val outcome = service.moveEntry(projectId, "attachments/folder_1", "attachments/renamed")
        assertTrue(outcome is com.example.domain.core.Outcome.Error)

        // The compensation restored EVERYTHING: the disk tree is back…
        assertEquals("content-a", storage.content(projectId, "attachments/folder_1/a.txt"))
        assertEquals("content-b", storage.content(projectId, "attachments/folder_1/sub/b.md"))
        assertFalse(storage.fileExists(projectId, "attachments/renamed"))
        // …and the DB references still point at the ORIGINAL path.
        assertEquals("attachments/folder_1/a.txt", db.artifactDao().byId("art-a")?.storageUri)
        assertEquals(
            "attachments/folder_1/a.txt",
            db.artifactVersionDao().byArtifactAndVersion("art-a", 1)?.storageUri
        )
        val turn = db.conversationTurnDao().forSessionOnce("sess-1").first()
        assertTrue(TurnAttachmentJsonCodec.decode(turn.attachmentsJson).any { it.storageUri == "attachments/folder_1/a.txt" })
    }
}
