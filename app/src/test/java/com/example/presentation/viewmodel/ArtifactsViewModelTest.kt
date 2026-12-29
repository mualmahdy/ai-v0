package com.example.presentation.viewmodel

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.application.artifacts.ArtifactService
import com.example.application.project.ProjectRuntimeService
import com.example.domain.core.artifact.ProjectArtifactAccess
import com.example.infrastructure.persistence.AppDatabase
import com.example.infrastructure.persistence.entities.ArtifactEntity
import com.example.infrastructure.persistence.entities.ProjectEntity
import com.example.infrastructure.persistence.entities.WorkspaceEntity
import com.example.infrastructure.storage.SandboxProjectFileStore
import com.example.presentation.state.UiText
import com.example.testing.awaitWhere
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import kotlinx.coroutines.CoroutineDispatcher
import kotlin.coroutines.CoroutineContext
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * ============================================================================
 * PHASE 5 (Contract V1.2 §4.3.7 / §12.3 — P5-F3) — ArtifactsViewModelTest over
 * the REAL ArtifactService and a Room test database (no mock that could
 * short-circuit an ownership check).
 *
 * Mandatory negatives: project A never sees project B; the workspace parent
 * never sees a project's private artifacts for merely owning the project;
 * workspace A never sees workspace B; a project scope never reads the
 * Application scope from this browser; the version list never discloses an
 * unauthorized artifact; reading and rolling back an unauthorized version
 * are refused; a null never widens a query (the access type cannot be null);
 * a missing body is a state; an artifact without Session/Turn is never
 * linked to one. Plus the §4.3.5 pagination contract.
 * ============================================================================
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ArtifactsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private lateinit var db: AppDatabase
    private lateinit var baseDir: File
    private lateinit var fileStore: SandboxProjectFileStore
    private lateinit var artifacts: ArtifactService
    private lateinit var projects: ProjectRuntimeService
    private lateinit var viewModel: ArtifactsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        if (this::viewModel.isInitialized) viewModel.viewModelScope.cancel()
        if (this::db.isInitialized) db.close()
        if (this::baseDir.isInitialized) baseDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    private fun newRealStack() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        baseDir = File(context.filesDir, "test_artifacts_browser").apply { deleteRecursively(); mkdirs() }
        fileStore = SandboxProjectFileStore(baseDir)
        artifacts = ArtifactService(db, fileStore)
        projects = ProjectRuntimeService(db, { id -> File(baseDir, "proj_$id") })
        viewModel = ArtifactsViewModel(artifacts, projects, ioDispatcher = dispatcher)
    }

    private fun workspace(id: String) = WorkspaceEntity(
        id = id, name = "ws $id", description = "", networkPolicy = "HYBRID", autonomyPolicy = "SUPERVISED",
        settingsJson = "{}", isActive = id == "wsA", lastActiveProjectId = null, createdAtEpochMs = 1, lastAccessedEpochMs = 1
    )

    private fun project(id: Long, ws: String, name: String = "p$id") = ProjectEntity(
        id = id, name = name, description = null, rootPath = "", createdAtEpochMs = 1, updatedAtEpochMs = 1, workspaceId = ws
    )

    /** Two workspaces, two sibling projects each, with their sandbox roots. */
    private fun seedWorld() {
        runBlocking {
            db.workspaceDao().insertOrUpdate(workspace("wsA"))
            db.workspaceDao().insertOrUpdate(workspace("wsB"))
            listOf(1L to "wsA", 2L to "wsA", 3L to "wsB", 4L to "wsB").forEach { (id, ws) ->
                db.projectDao().insertProject(project(id, ws))
                File(baseDir, "proj_$id").mkdirs()
            }
        }
    }

    private suspend fun save(ws: String, project: Long, name: String, content: String = "c-$name", turnId: String? = null) =
        artifacts.saveAssistantResultAsArtifact(
            workspaceId = ws, projectId = project, sessionId = null, executionId = null,
            name = name, content = content.toByteArray(), turnId = turnId
        )

    private fun open(access: ProjectArtifactAccess) {
        viewModel.open(access)
        viewModel.state.awaitWhere { it.isLoading.not() && it.hasLoaded }
    }

    // ------------------------------------------------------------------
    // Scope isolation (§4.3.1 / §12.3)
    // ------------------------------------------------------------------

    @Test
    fun `project A never sees project B's artifacts`() {
        newRealStack(); seedWorld()
        runBlocking {
            save("wsA", 1, "A1")
            save("wsA", 1, "A2")
            save("wsA", 2, "B1")
        }
        open(ProjectArtifactAccess("wsA", 1))
        val s = viewModel.state.value
        assertNull(s.error)
        assertEquals(setOf("A1", "A2"), s.items.map { it.descriptor.name }.toSet())
        assertTrue(s.items.all { it.descriptor.scope == com.example.domain.core.context.ResourceScope.Project("wsA", 1) })
    }

    @Test
    fun `workspace A never sees workspace B's artifacts - and B's project id is not accessible under A`() {
        newRealStack(); seedWorld()
        runBlocking {
            save("wsA", 1, "A1")
            save("wsB", 3, "B1")
        }
        open(ProjectArtifactAccess("wsA", 1))
        assertEquals(setOf("A1"), viewModel.state.value.items.map { it.descriptor.name }.toSet())
        // Project 3 belongs to wsB: a browser opened under wsA for it is NOT ACCESSIBLE (fail closed).
        open(ProjectArtifactAccess("wsA", 3))
        assertTrue(viewModel.state.value.items.isEmpty())
        assertEquals(UiText.Res("art_vm_project_not_accessible"), viewModel.state.value.error)
    }

    @Test
    fun `the parent workspace never reads a project's private artifact by merely owning the project`() {
        newRealStack(); seedWorld()
        val a1 = runBlocking { save("wsA", 1, "A1") }
        val parent = com.example.domain.core.context.ResourceScope.Workspace("wsA")
        assertNull(runBlocking { artifacts.readContent(parent, a1.id) })
        assertNull(runBlocking { artifacts.readVersion(parent, a1.id, 1) })
        assertNull(runBlocking { artifacts.rollbackToVersion(parent, a1.id, 1) })
        // The version listing is scope-authorized like the reads (§4.3.2).
        assertNull(runBlocking { artifacts.listVersions(parent, a1.id) })
        // And the project's own scope reads it.
        assertEquals(1, runBlocking { artifacts.listVersions(ProjectArtifactAccess("wsA", 1).resourceScope, a1.id) }!!.size)
    }

    @Test
    fun `a project scope never reads Application-scoped artifacts from this browser`() {
        newRealStack(); seedWorld()
        val appScoped = runBlocking {
            artifacts.registerGeneratedArtifact(
                workspaceId = null, projectId = null, type = com.example.domain.core.artifact.ArtifactType.GENERATED_REPORT,
                name = "catalog", storageUri = "generated/catalog", contentHash = null
            )
        }
        runBlocking { save("wsA", 1, "A1") }
        val access = ProjectArtifactAccess("wsA", 1)
        open(access)
        assertFalse("the listing never shows an Application-scoped row", viewModel.state.value.items.any { it.descriptor.id == appScoped.id })
        assertNull(runBlocking { artifacts.projectArtifactDescriptor(access, appScoped.id) })
        assertNull(runBlocking { artifacts.listProjectArtifactVersions(access, appScoped.id) })
        assertNull(runBlocking { artifacts.readProjectArtifactVersion(access, appScoped.id, 1) })
        assertNull(runBlocking { artifacts.rollbackProjectArtifactVersion(access, appScoped.id, 1) })
        assertNull(runBlocking { artifacts.readProjectArtifactContent(access, appScoped.id) })
    }

    @Test
    fun `sibling project - version list, version read and rollback are all refused`() {
        newRealStack(); seedWorld()
        val b1 = runBlocking { save("wsA", 2, "B1", content = "v1") }
        val own = ProjectArtifactAccess("wsA", 2).resourceScope
        runBlocking { artifacts.createVersion(own, b1.id, "v2".toByteArray(), "edit") }
        val sibling = ProjectArtifactAccess("wsA", 1)

        assertNull("list versions must not disclose a sibling's artifact", runBlocking { artifacts.listProjectArtifactVersions(sibling, b1.id) })
        assertNull(runBlocking { artifacts.readProjectArtifactVersion(sibling, b1.id, 1) })
        assertNull(runBlocking { artifacts.rollbackProjectArtifactVersion(sibling, b1.id, 1) })
        // Nothing changed in B's history.
        assertEquals(listOf(1, 2), runBlocking { artifacts.listVersions(own, b1.id) }!!.map { it.version })
    }

    @Test
    fun `null never widens a query - the typed access cannot be built without a real scope`() {
        var thrown = 0
        runCatching { ProjectArtifactAccess("", 1L) }.onFailure { thrown++ }
        runCatching { ProjectArtifactAccess("   ", 1L) }.onFailure { thrown++ }
        runCatching { ProjectArtifactAccess("wsA", 0L) }.onFailure { thrown++ }
        runCatching { ProjectArtifactAccess("wsA", -5L) }.onFailure { thrown++ }
        assertEquals(4, thrown)
        // And the browser API's listing parameters are non-null by type: a
        // workspace that does not own the project yields "not accessible",
        // never "everything".
        newRealStack(); seedWorld()
        runBlocking { save("wsA", 1, "A1") }
        assertNull(runBlocking { artifacts.browseProjectArtifacts(ProjectArtifactAccess("wsB", 1)) })
        assertNull(runBlocking { artifacts.browseProjectArtifacts(ProjectArtifactAccess("wsA", 99)) })
    }

    // ------------------------------------------------------------------
    // Missing body / provenance (§4.3.6 / §4.3.3)
    // ------------------------------------------------------------------

    @Test
    fun `an artifact whose body is missing stays listed with the MISSING state and never opens`() {
        newRealStack(); seedWorld()
        val a1 = runBlocking { save("wsA", 1, "A1") }
        open(ProjectArtifactAccess("wsA", 1))
        assertEquals(ArtifactsViewModel.BodyState.UNKNOWN, viewModel.state.value.items.single().bodyState)

        // Remove the body on disk (the index row stays).
        val row = runBlocking { db.artifactDao().byId(a1.id) }!!
        File(File(baseDir, "proj_1"), row.storageUri).delete()

        viewModel.preview(viewModel.state.value.items.single())
        viewModel.state.awaitWhere { it.previewError != null }
        assertEquals(ArtifactsViewModel.BodyState.MISSING, viewModel.state.value.items.single().bodyState)
        assertEquals("the row is never hidden for a missing body", 1, viewModel.state.value.items.size)
        assertNull(viewModel.state.value.preview)
        assertEquals(UiText.Res("art_vm_content_unavailable"), viewModel.state.value.previewError)
        // A retry is possible and stays honest.
        viewModel.closePreview()
        viewModel.preview(viewModel.state.value.items.single())
        viewModel.state.awaitWhere { it.previewError != null }
        assertEquals(ArtifactsViewModel.BodyState.MISSING, viewModel.state.value.items.single().bodyState)
    }

    @Test
    fun `an artifact without Session or Turn is previewed here and is never linked to a session`() {
        newRealStack(); seedWorld()
        val noSource = runBlocking { save("wsA", 1, "no-source") }
        val withTurn = runBlocking { save("wsA", 1, "with-turn", turnId = "turn_42") }
        open(ProjectArtifactAccess("wsA", 1))
        val rows = viewModel.state.value.items.associateBy { it.descriptor.name }
        assertNull(rows.getValue("no-source").descriptor.turnId)
        assertEquals("turn_42", rows.getValue("with-turn").descriptor.turnId)
        viewModel.preview(rows.getValue("no-source"))
        viewModel.state.awaitWhere { it.preview != null }
        assertEquals("c-no-source", viewModel.state.value.preview!!.content)
        assertEquals(ArtifactsViewModel.BodyState.AVAILABLE, viewModel.state.value.items.first { it.descriptor.name == "no-source" }.bodyState)
        // No session row was created for the artifact (no fabricated provenance).
        assertEquals(0, runBlocking { db.conversationSessionDao().forWorkspaceAndActiveProjectOnce("wsA", 1L).size })
    }

    // ------------------------------------------------------------------
    // Pagination and snapshot semantics (§4.3.5)
    // ------------------------------------------------------------------

    @Test
    fun `more than one page - the first page never claims completeness and load more appends in stable order`() {
        newRealStack(); seedWorld()
        // 120 artifacts with distinct timestamps so the keyset order is unambiguous.
        runBlocking {
            repeat(120) { i ->
                val d = save("wsA", 1, "art-${i.toString().padStart(3, '0')}")
                db.artifactDao().advanceVersion(d.id, 1, d.storageUri, d.sizeBytes, d.contentHash, 1_000_000L + i)
            }
        }
        open(ProjectArtifactAccess("wsA", 1))
        var s = viewModel.state.value
        assertEquals(50, s.items.size)
        assertNotNull("a truncated page must say so", s.nextCursor)
        assertEquals("art-119", s.items.first().descriptor.name)
        assertEquals("art-070", s.items.last().descriptor.name)

        viewModel.loadMore()
        viewModel.state.awaitWhere { it.isLoadingMore.not() && it.items.size == 100 }
        s = viewModel.state.value
        assertNotNull(s.nextCursor)
        viewModel.loadMore()
        viewModel.state.awaitWhere { it.isLoadingMore.not() && it.items.size == 120 }
        s = viewModel.state.value
        assertNull("exactly when no more rows exist", s.nextCursor)
        assertEquals((0 until 120).map { "art-${it.toString().padStart(3, '0')}" }.reversed(), s.items.map { it.descriptor.name })
        assertEquals("no duplicates across pages", 120, s.items.map { it.descriptor.id }.toSet().size)
    }

    /** Runs inline until [hold]; then queues the service calls until [release]. */
    private class GateDispatcher : CoroutineDispatcher() {
        var hold = false
        private val queued = mutableListOf<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (hold) queued.add(block) else block.run()
        }
        fun release() {
            hold = false
            queued.toList().also { queued.clear() }.forEach { it.run() }
        }
    }

    @Test
    fun `a refresh during load more never leaves the pager stuck`() {
        newRealStack(); seedWorld()
        runBlocking { repeat(60) { save("wsA", 1, "n$it") } }
        val gate = GateDispatcher()
        viewModel.viewModelScope.cancel()
        viewModel = ArtifactsViewModel(artifacts, projects, ioDispatcher = gate)
        open(ProjectArtifactAccess("wsA", 1))

        gate.hold = true
        viewModel.loadMore()
        viewModel.refresh()
        assertEquals(false, viewModel.state.value.isLoadingMore)
        gate.release()
        viewModel.state.awaitWhere { it.isLoading.not() }

        viewModel.loadMore()
        viewModel.state.awaitWhere { it.isLoadingMore.not() && it.items.size == 60 }
    }

    @Test
    fun `a rollback finishing after the version sheet was closed does not reopen it`() {
        newRealStack(); seedWorld()
        runBlocking { save("wsA", 1, "A1") }
        val gate = GateDispatcher()
        viewModel.viewModelScope.cancel()
        viewModel = ArtifactsViewModel(artifacts, projects, ioDispatcher = gate)
        open(ProjectArtifactAccess("wsA", 1))
        viewModel.openVersions(viewModel.state.value.items.single())
        viewModel.state.awaitWhere { it.versions != null }

        gate.hold = true
        viewModel.rollbackTo(1)
        viewModel.closeVersions()
        gate.release()

        viewModel.state.awaitWhere { it.successMessage != null }
        assertNull(viewModel.state.value.versionTarget)
        assertNull(viewModel.state.value.versions)
    }

    @Test
    fun `the listing is a snapshot - a newer artifact appears only after an explicit refresh`() {
        newRealStack(); seedWorld()
        runBlocking { save("wsA", 1, "first") }
        open(ProjectArtifactAccess("wsA", 1))
        assertEquals(setOf("first"), viewModel.state.value.items.map { it.descriptor.name }.toSet())

        runBlocking { save("wsA", 1, "second") }
        assertEquals("not a live flow", setOf("first"), viewModel.state.value.items.map { it.descriptor.name }.toSet())

        viewModel.refresh()
        viewModel.state.awaitWhere { it.isLoading.not() && it.items.size == 2 }
        assertEquals(setOf("first", "second"), viewModel.state.value.items.map { it.descriptor.name }.toSet())
    }

    @Test
    fun `opening another project drops the previous project's rows and versions first`() {
        newRealStack(); seedWorld()
        val a1 = runBlocking { save("wsA", 1, "A1") }
        runBlocking { save("wsA", 2, "B1") }
        open(ProjectArtifactAccess("wsA", 1))
        viewModel.openVersions(viewModel.state.value.items.single())
        viewModel.state.awaitWhere { it.versions != null }
        assertEquals("A1", viewModel.state.value.versionTarget!!.descriptor.name)

        viewModel.open(ProjectArtifactAccess("wsA", 2))
        assertEquals("the previous project's rows are gone immediately", 0, viewModel.state.value.items.size)
        assertNull(viewModel.state.value.versionTarget)
        viewModel.state.awaitWhere { it.isLoading.not() && it.hasLoaded }
        assertEquals(setOf("B1"), viewModel.state.value.items.map { it.descriptor.name }.toSet())
        assertFalse(viewModel.state.value.items.any { it.descriptor.id == a1.id })
    }

    // ------------------------------------------------------------------
    // Versions and rollback inside the owning scope (§4.3.2 / §8.2)
    // ------------------------------------------------------------------

    @Test
    fun `inside the owning scope - versions list, a version previews, rollback appends a version and refreshes the listing`() {
        newRealStack(); seedWorld()
        val a1 = runBlocking { save("wsA", 1, "A1", content = "v1") }
        val own = ProjectArtifactAccess("wsA", 1).resourceScope
        runBlocking { artifacts.createVersion(own, a1.id, "v2".toByteArray(), "edit") }
        open(ProjectArtifactAccess("wsA", 1))

        viewModel.openVersions(viewModel.state.value.items.single())
        viewModel.state.awaitWhere { it.versions != null }
        assertEquals(listOf(1, 2), viewModel.state.value.versions!!.map { it.version })
        assertEquals(2, viewModel.state.value.versions!!.last { it.isCurrent }.version)

        viewModel.previewVersion(1)
        viewModel.state.awaitWhere { it.preview != null }
        assertEquals("v1", viewModel.state.value.preview!!.content)
        assertEquals(1, viewModel.state.value.preview!!.version)

        viewModel.rollbackTo(1)
        viewModel.state.awaitWhere { it.successMessage != null }
        assertEquals(UiText.Res("art_vm_rolled_back", listOf(3)), viewModel.state.value.successMessage)
        viewModel.state.awaitWhere { it.versions?.size == 3 }
        assertEquals(listOf(1, 2, 3), viewModel.state.value.versions!!.map { it.version })
        assertEquals(3, viewModel.state.value.versions!!.last { it.isCurrent }.version)
        assertEquals("v1", runBlocking { artifacts.readVersion(own, a1.id, 3) }!!.toString(Charsets.UTF_8))
        // The listing reloaded (still exactly this project's rows).
        viewModel.state.awaitWhere { it.isLoading.not() }
        assertEquals(setOf("A1"), viewModel.state.value.items.map { it.descriptor.name }.toSet())
    }
}
