package com.example.presentation.viewmodel

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.application.bootstrap.WorkspaceBootstrapOrchestrator
import com.example.application.project.ProjectRuntimeService
import com.example.application.session.ConversationSessionService
import com.example.application.workspace.WorkspaceRuntimeService
import com.example.domain.core.project.ProjectLifecycleState
import com.example.infrastructure.persistence.AppDatabase
import com.example.infrastructure.persistence.repository.RoomConversationSessionRepository
import com.example.testing.awaitWhere
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
 * PHASE 5 (Contract V1.2 §4.1 — P5-F1) — Project Lifecycle Visibility & Restore
 * ============================================================================
 *
 * Pins the F1 contract over the REAL stack (in-memory Room + REAL
 * ProjectRuntimeService + REAL WorkspaceRuntimeService + REAL
 * ConversationSessionService — wired exactly like AppContainer):
 *
 *  ACTIVE / ARCHIVED / TRASHED listing (§4.1 "الاختبارات المطلوبة"),
 *  DELETED / PURGED never restorable,
 *  restore ARCHIVED → ACTIVE and TRASHED → ACTIVE,
 *  disallowed restore rejected,
 *  workspace ownership (another workspace's projects never show),
 *  the active project is NOT changed automatically after a restore,
 *  the archived/trashed listings are SNAPSHOTS (reloaded on open / after
 *  restore), and the live ACTIVE list never leaks a TRASHED row.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProjectLifecycleVisibilityTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private lateinit var db: AppDatabase
    private lateinit var baseDir: File
    private lateinit var viewModel: ProjectsViewModel
    private lateinit var service: WorkspaceRuntimeService
    private lateinit var projectRuntime: ProjectRuntimeService
    private lateinit var sessionService: ConversationSessionService

    private var serviceScope: CoroutineScope? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        if (this::viewModel.isInitialized) viewModel.viewModelScope.cancel()
        serviceScope?.cancel()
        if (this::db.isInitialized) db.close()
        if (this::baseDir.isInitialized) baseDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    private fun newRealStack() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        baseDir = File(context.filesDir, "test_projects_lifecycle").apply { deleteRecursively(); mkdirs() }
        val orchestrator = WorkspaceBootstrapOrchestrator(
            database = db,
            projectRootResolver = { id -> File(baseDir, "proj_$id") }
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).also { serviceScope = it }
        service = WorkspaceRuntimeService(
            workspaceDao = db.workspaceDao(),
            projectDao = db.projectDao(),
            bootstrapOrchestrator = orchestrator,
            coroutineScope = scope
        )
        projectRuntime = ProjectRuntimeService(
            database = db,
            projectRootResolver = { id -> File(baseDir, "proj_$id") }
        )
        sessionService = ConversationSessionService(
            repository = RoomConversationSessionRepository(
                database = db,
                sessionDao = db.conversationSessionDao(),
                turnDao = db.conversationTurnDao()
            ),
            workspaceIdProvider = { service.activeWorkspace.value?.id ?: "default" }
        )
        viewModel = ProjectsViewModel(
            projectRuntimeService = projectRuntime,
            workspaceRuntimeService = service,
            conversationSessionService = sessionService
        )
    }

    private fun boot() {
        newRealStack()
        service.activeWorkspace.awaitWhere { it != null }
        viewModel.state.awaitWhere { it.isLoading.not() && it.projects.isNotEmpty() }
    }

    // ------------------------------------------------------------------
    // Listing: ACTIVE / ARCHIVED / TRASHED
    // ------------------------------------------------------------------

    @Test
    fun `archived and trashed projects are listed in their own sections and leave the ACTIVE list`() {
        boot()
        val wsId = service.activeWorkspace.value!!.id
        val keep = viewModel.state.value.currentProject!!
        viewModel.createProject("مؤرشف", "")
        viewModel.state.awaitWhere { it.currentProject?.name == "مؤرشف" }
        val archived = viewModel.state.value.currentProject!!
        viewModel.createProject("مهمول", "")
        viewModel.state.awaitWhere { it.currentProject?.name == "مهمول" }
        val trashed = viewModel.state.value.currentProject!!
        // Re-open the sandbox project so the binding is not the one being archived/trashed.
        viewModel.openProject(keep.id)
        viewModel.state.awaitWhere { it.currentProject?.id == keep.id }

        viewModel.archiveProject(archived.id)
        viewModel.state.awaitWhere { it.projects.none { p -> p.id == archived.id } }
        viewModel.trashProject(trashed.id)
        // The exact sticky terminal list (a "none(x)" await alone can be
        // satisfied by an intermediate emission).
        viewModel.state.awaitWhere { it.projects.map { p -> p.id } == listOf(keep.id) }

        // The LIVE active list holds only the ACTIVE project.
        assertEquals(listOf(keep.id), viewModel.state.value.projects.map { it.id })
        assertEquals(ProjectLifecycleState.ACTIVE, viewModel.state.value.projects.single().lifecycleState)

        // Snapshot listings per state.
        viewModel.toggleArchivedSection(expanded = true)
        viewModel.state.awaitWhere { it.archivedProjects.map { p -> p.id }.contains(archived.id) }
        viewModel.toggleTrashedSection(expanded = true)
        viewModel.state.awaitWhere { it.trashedProjects.map { p -> p.id }.contains(trashed.id) }
        assertEquals(ProjectLifecycleState.ARCHIVED, viewModel.state.value.archivedProjects.single { it.id == archived.id }.lifecycleState)
        assertEquals(ProjectLifecycleState.TRASHED, viewModel.state.value.trashedProjects.single { it.id == trashed.id }.lifecycleState)
        // Each project appears in exactly ONE section.
        val allIds = viewModel.state.value.projects + viewModel.state.value.archivedProjects + viewModel.state.value.trashedProjects
        assertEquals(allIds.size, allIds.map { it.id }.toSet().size)
        // Every listed row belongs to the active workspace.
        assertTrue(allIds.all { it.workspaceId == wsId })
    }

    @Test
    fun `a TRASHED project never leaks into the live ACTIVE list`() {
        boot()
        val keep = viewModel.state.value.currentProject!!
        viewModel.createProject("سيُهمَل", "")
        viewModel.state.awaitWhere { it.currentProject?.name == "سيُهمَل" }
        val victim = viewModel.state.value.currentProject!!
        viewModel.openProject(keep.id)
        viewModel.state.awaitWhere { it.currentProject?.id == keep.id }
        // The created row is in the live list BEFORE the trash (the re-scoped
        // collector's own emission) — otherwise "none(victim)" below could be
        // satisfied by a pre-create list and prove nothing.
        viewModel.state.awaitWhere { it.projects.any { p -> p.id == victim.id } }

        viewModel.trashProject(victim.id)

        viewModel.state.awaitWhere { it.projects.none { p -> p.id == victim.id } }
        // Durable truth first: the row IS trashed (so the absence above is the
        // lifecycle filter, not a list that merely has not caught up).
        viewModel.state.awaitWhere { it.successMessage != null }
        assertFalse(viewModel.state.value.projects.any { it.id == victim.id })
        assertTrue(
            "the trashed row must still exist (recoverable)",
            runBlocking { projectRuntime.listProjectsInState(service.activeWorkspace.value!!.id, ProjectLifecycleState.TRASHED) }
                .any { it.id == victim.id }
        )
    }

    @Test
    fun `empty sections are reported as empty, not as loading or error`() {
        boot()
        viewModel.toggleArchivedSection(expanded = true)
        viewModel.state.awaitWhere { !it.isArchivedLoading }
        assertTrue(viewModel.state.value.archivedProjects.isEmpty())
        assertNull(viewModel.state.value.archivedError)
        viewModel.toggleTrashedSection(expanded = true)
        viewModel.state.awaitWhere { !it.isTrashedLoading }
        assertTrue(viewModel.state.value.trashedProjects.isEmpty())
        assertNull(viewModel.state.value.trashedError)
    }

    // ------------------------------------------------------------------
    // Restore
    // ------------------------------------------------------------------

    @Test
    fun `restore ARCHIVED lands it in ACTIVE, refreshes both listings and never activates it`() {
        boot()
        val keep = viewModel.state.value.currentProject!!
        viewModel.createProject("يُستعاد من الأرشيف", "")
        viewModel.state.awaitWhere { it.currentProject?.name == "يُستعاد من الأرشيف" }
        val archived = viewModel.state.value.currentProject!!
        viewModel.openProject(keep.id)
        viewModel.state.awaitWhere { it.currentProject?.id == keep.id }
        viewModel.archiveProject(archived.id)
        viewModel.state.awaitWhere { it.projects.none { p -> p.id == archived.id } }
        viewModel.toggleArchivedSection(expanded = true)
        viewModel.state.awaitWhere { it.archivedProjects.any { p -> p.id == archived.id } }

        viewModel.restoreProject(archived.id)

        // The live ACTIVE list shows the restored row with its NEW state…
        viewModel.state.awaitWhere { it.projects.any { p -> p.id == archived.id } }
        assertEquals(ProjectLifecycleState.ACTIVE, viewModel.state.value.projects.first { it.id == archived.id }.lifecycleState)
        // …the archived snapshot is reloaded and no longer lists it…
        viewModel.state.awaitWhere { !it.isArchivedLoading && it.archivedProjects.none { p -> p.id == archived.id } }
        // …and the active-project binding is UNCHANGED (opening it is an explicit user act).
        assertEquals(keep.id, viewModel.state.value.currentProject?.id)
        assertEquals(keep.id, service.activeWorkspace.value?.activeProjectId)
        assertTrue(viewModel.state.value.successMessage != null)
    }

    @Test
    fun `restore TRASHED lands it in ACTIVE without activating it`() {
        boot()
        val keep = viewModel.state.value.currentProject!!
        viewModel.createProject("يُستعاد من المهملات", "")
        viewModel.state.awaitWhere { it.currentProject?.name == "يُستعاد من المهملات" }
        val trashed = viewModel.state.value.currentProject!!
        viewModel.openProject(keep.id)
        viewModel.state.awaitWhere { it.currentProject?.id == keep.id }
        viewModel.trashProject(trashed.id)
        viewModel.state.awaitWhere { it.projects.none { p -> p.id == trashed.id } }
        viewModel.toggleTrashedSection(expanded = true)
        viewModel.state.awaitWhere { it.trashedProjects.any { p -> p.id == trashed.id } }

        viewModel.restoreProject(trashed.id)

        viewModel.state.awaitWhere { it.projects.any { p -> p.id == trashed.id } }
        assertEquals(ProjectLifecycleState.ACTIVE, viewModel.state.value.projects.first { it.id == trashed.id }.lifecycleState)
        viewModel.state.awaitWhere { !it.isTrashedLoading && it.trashedProjects.none { p -> p.id == trashed.id } }
        assertEquals(keep.id, service.activeWorkspace.value?.activeProjectId)
    }

    @Test
    fun `restoring an ACTIVE project is rejected by the lifecycle rules`() {
        boot()
        val active = viewModel.state.value.currentProject!!
        viewModel.restoreProject(active.id)
        viewModel.state.awaitWhere { it.errorMessage != null }
        val key = com.example.domain.core.uitext.ServiceMessageCodec.decode(viewModel.state.value.errorMessage)?.key
        assertEquals("proj_rt_invalid_status_transition", key)
        assertEquals(ProjectLifecycleState.ACTIVE, viewModel.state.value.projects.first { it.id == active.id }.lifecycleState)
    }

    @Test
    fun `restoring a project of ANOTHER workspace is rejected and never listed`() {
        boot()
        val other = runBlocking { service.createWorkspace(name = "مساحة أخرى", description = "") }
        val foreign = runBlocking { projectRuntime.createProject(other.id, "مشروع خارجي", activate = true)!! }
        runBlocking { projectRuntime.archiveProject(other.id, foreign.id) }
        // Back on the first workspace.
        val home = service.allWorkspaces.value.first { it.id != other.id }
        runBlocking { service.switchWorkspace(home.id) }
        viewModel.state.awaitWhere { it.projects.isNotEmpty() && it.projects.all { p -> p.workspaceId == home.id } }

        viewModel.toggleArchivedSection(expanded = true)
        viewModel.state.awaitWhere { !it.isArchivedLoading }
        assertFalse(viewModel.state.value.archivedProjects.any { it.id == foreign.id })

        viewModel.restoreProject(foreign.id)
        viewModel.state.awaitWhere { it.errorMessage != null }
        assertEquals("proj_rt_not_found", com.example.domain.core.uitext.ServiceMessageCodec.decode(viewModel.state.value.errorMessage)?.key)
        assertFalse(viewModel.state.value.projects.any { it.id == foreign.id })
        // The foreign project is still ARCHIVED in its own workspace.
        assertEquals(
            ProjectLifecycleState.ARCHIVED,
            runBlocking { projectRuntime.getProject(other.id, foreign.id) }!!.lifecycleState
        )
    }

    // ------------------------------------------------------------------
    // DELETED / PURGED are never restorable
    // ------------------------------------------------------------------

    @Test
    fun `DELETED and PURGED rows are never listed as restorable and the service refuses to restore them`() {
        boot()
        val wsId = service.activeWorkspace.value!!.id
        // Rows in the two terminal states (a legacy/straggler row is the only way such a
        // state can still exist on disk — the normal paths remove the row).
        val now = System.currentTimeMillis()
        val entities = listOf(ProjectLifecycleState.DELETED, ProjectLifecycleState.PURGED).map { state ->
            com.example.infrastructure.persistence.entities.ProjectEntity(
                name = "مشروع $state", description = null, rootPath = "",
                createdAtEpochMs = now, updatedAtEpochMs = now, workspaceId = wsId,
                lifecycleState = state.name
            )
        }
        val ids = runBlocking { entities.map { db.projectDao().insertProject(it) } }

        viewModel.toggleArchivedSection(expanded = true)
        viewModel.toggleTrashedSection(expanded = true)
        viewModel.state.awaitWhere { !it.isArchivedLoading && !it.isTrashedLoading }
        val listed = viewModel.state.value.projects + viewModel.state.value.archivedProjects + viewModel.state.value.trashedProjects
        assertTrue(listed.none { it.id in ids })

        ids.forEach { id ->
            assertFalse(runBlocking { projectRuntime.restoreProject(wsId, id) })
            assertEquals("proj_rt_invalid_status_transition", com.example.domain.core.uitext.ServiceMessageCodec.decode(projectRuntime.lastError.value)?.key)
        }
        ids.forEach { id ->
            assertEquals(
                ids.indexOf(id).let { if (it == 0) ProjectLifecycleState.DELETED else ProjectLifecycleState.PURGED },
                runBlocking { projectRuntime.getProject(wsId, id) }!!.lifecycleState
            )
        }
    }

    // ------------------------------------------------------------------
    // Snapshot semantics + workspace isolation on switch
    // ------------------------------------------------------------------

    @Test
    fun `archived listing is a SNAPSHOT that is reloaded on reopen and on retry`() {
        boot()
        val keep = viewModel.state.value.currentProject!!
        viewModel.createProject("لقطة", "")
        viewModel.state.awaitWhere { it.currentProject?.name == "لقطة" }
        val p = viewModel.state.value.currentProject!!
        viewModel.openProject(keep.id)
        viewModel.state.awaitWhere { it.currentProject?.id == keep.id }

        viewModel.toggleArchivedSection(expanded = true)
        viewModel.state.awaitWhere { !it.isArchivedLoading }
        assertTrue(viewModel.state.value.archivedProjects.isEmpty())

        // Archive OUTSIDE the ViewModel (service direct) — an open snapshot does not
        // live-update (it is not a Flow); a reload picks it up.
        runBlocking { projectRuntime.archiveProject(service.activeWorkspace.value!!.id, p.id) }
        assertTrue(viewModel.state.value.archivedProjects.isEmpty())
        viewModel.reloadArchived()
        viewModel.state.awaitWhere { it.archivedProjects.any { it.id == p.id } }
    }

    @Test
    fun `switching the workspace clears the previous workspace's archived and trashed listings`() {
        boot()
        val homeId = service.activeWorkspace.value!!.id
        viewModel.createProject("خاص بالأولى", "")
        viewModel.state.awaitWhere { it.currentProject?.name == "خاص بالأولى" }
        val homeOnly = viewModel.state.value.currentProject!!
        runBlocking { projectRuntime.archiveProject(homeId, homeOnly.id) }
        viewModel.toggleArchivedSection(expanded = true)
        viewModel.state.awaitWhere { it.archivedProjects.any { it.id == homeOnly.id } }

        val other = runBlocking { service.createWorkspace(name = "مساحة ثانية", description = "") }
        // Positive landing under the NEW scope (an empty transitional list would
        // satisfy a bare "all {}" — the new workspace's own rows must be in).
        viewModel.state.awaitWhere {
            it.archivedProjects.none { p -> p.id == homeOnly.id } &&
                it.projects.isNotEmpty() && it.projects.all { p -> p.workspaceId == other.id }
        }
        assertTrue(viewModel.state.value.archivedProjects.all { it.workspaceId == other.id })
        assertTrue(viewModel.state.value.trashedProjects.all { it.workspaceId == other.id })
        assertNotNull(viewModel.state.value.currentProject)
        assertEquals(other.id, viewModel.state.value.currentProject!!.workspaceId)
    }

    @Test
    fun `a workspace switch while a section is open reloads it under the new scope`() {
        boot()
        val homeId = service.activeWorkspace.value!!.id
        // An open TRASHED section under the FIRST workspace.
        viewModel.toggleTrashedSection(expanded = true)
        viewModel.state.awaitWhere { !it.isTrashedLoading }
        val other = runBlocking { service.createWorkspace(name = "مساحة ثانية ب", description = "") }
        // The open section re-scoped to the new workspace (no row of the home workspace in it).
        viewModel.state.awaitWhere { it.projects.isNotEmpty() && it.projects.all { p -> p.workspaceId == other.id } }
        viewModel.state.awaitWhere { !it.isTrashedLoading }
        assertTrue(viewModel.state.value.trashedProjects.none { it.workspaceId == homeId })
        assertTrue(viewModel.state.value.isTrashedSectionExpanded)

        // A project trashed THROUGH THE VIEWMODEL in the new workspace surfaces in the
        // open section (the mutation refreshes the open snapshots — not a live Flow).
        viewModel.createProject("مهمول في الثانية", "")
        viewModel.state.awaitWhere { it.currentProject?.name == "مهمول في الثانية" }
        val trashedInOther = viewModel.state.value.currentProject!!
        viewModel.trashProject(trashedInOther.id)
        viewModel.state.awaitWhere { it.trashedProjects.any { p -> p.id == trashedInOther.id } }
        assertEquals(other.id, viewModel.state.value.trashedProjects.single().workspaceId)
        assertTrue(viewModel.state.value.trashedProjects.none { it.workspaceId == homeId })
    }


    // ------------------------------------------------------------------
    // PHASE 5 (Contract V1.2 §8 — applies to F1): unsaved work on project switches
    // ------------------------------------------------------------------

    private fun attachUnsavedDraft() {
        viewModel.attachUnsavedWorkProvider {
            com.example.presentation.state.UnsavedWork.detect(promptInput = "مسودة غير مرسلة", attachmentDraftCount = 0, importingAttachment = false, artifactCanvasEdits = false)
        }
    }

    @Test
    fun `openProject with unsaved work is HELD until the user confirms - and cancelled stays put`() {
        boot()
        val current = viewModel.state.value.currentProject!!
        viewModel.createProject("هدف-المسودة", "")
        viewModel.state.awaitWhere { it.currentProject?.name == "هدف-المسودة" }
        val target = viewModel.state.value.currentProject!!
        viewModel.openProject(current.id)
        viewModel.state.awaitWhere { it.currentProject?.id == current.id }
        attachUnsavedDraft()

        viewModel.openProject(target.id)
        val pending = viewModel.pendingProjectSwitch.value!!
        assertEquals(ProjectsViewModel.PendingProjectSwitch.PendingAction.OPEN, pending.action)
        assertEquals(target.id, pending.projectId)
        assertTrue(pending.unsavedWork.composerDraft)
        // Nothing moved while held.
        assertEquals(current.id, service.activeWorkspace.value?.activeProjectId)
        assertEquals(current.id, viewModel.state.value.currentProject?.id)

        viewModel.cancelPendingProjectSwitch()
        assertNull(viewModel.pendingProjectSwitch.value)
        assertEquals(current.id, service.activeWorkspace.value?.activeProjectId)

        viewModel.openProject(target.id)
        assertNotNull(viewModel.pendingProjectSwitch.value)
        viewModel.confirmPendingProjectSwitch()
        service.activeWorkspace.awaitWhere { it?.activeProjectId == target.id }
        assertNull(viewModel.pendingProjectSwitch.value)
    }

    @Test
    fun `creating a project with unsaved work creates NOTHING until confirmed - the typed name is kept`() {
        boot()
        val current = viewModel.state.value.currentProject!!
        val wsId = service.activeWorkspace.value!!.id
        attachUnsavedDraft()

        viewModel.createProject("جديد-معلّق", "وصف")
        val pending = viewModel.pendingProjectSwitch.value!!
        assertEquals(ProjectsViewModel.PendingProjectSwitch.PendingAction.CREATE, pending.action)
        assertEquals("جديد-معلّق", pending.targetName)
        assertEquals("وصف", pending.targetDescription)
        assertEquals(0L, pending.projectId)
        assertEquals(current.id, service.activeWorkspace.value?.activeProjectId)
        assertFalse(runBlocking { projectRuntime.listProjectsInState(wsId, ProjectLifecycleState.ACTIVE) }.any { it.name == "جديد-معلّق" })

        viewModel.cancelPendingProjectSwitch()
        assertNull(viewModel.pendingProjectSwitch.value)
        assertFalse(runBlocking { projectRuntime.listProjectsInState(wsId, ProjectLifecycleState.ACTIVE) }.any { it.name == "جديد-معلّق" })

        viewModel.createProject("جديد-معلّق", "وصف")
        viewModel.confirmPendingProjectSwitch()
        service.activeWorkspace.awaitWhere { it?.activeProjectId?.let { id -> id != current.id } == true }
        assertNull(viewModel.pendingProjectSwitch.value)
        val created = runBlocking { projectRuntime.getProject(wsId, service.activeWorkspace.value!!.activeProjectId!!) }!!
        assertEquals("جديد-معلّق", created.name)
        assertEquals("وصف", created.description)
    }

    @Test
    fun `archiving the CURRENT project with unsaved work is held - a non-current project is not`() {
        boot()
        val current = viewModel.state.value.currentProject!!
        viewModel.createProject("غير-حالي", "")
        viewModel.state.awaitWhere { it.currentProject?.name == "غير-حالي" }
        val other = viewModel.state.value.currentProject!!
        viewModel.openProject(current.id)
        viewModel.state.awaitWhere { it.currentProject?.id == current.id }
        attachUnsavedDraft()

        // Non-current: no Studio re-scope → no hold.
        viewModel.archiveProject(other.id)
        viewModel.state.awaitWhere { it.projects.none { p -> p.id == other.id } }
        assertNull(viewModel.pendingProjectSwitch.value)

        // Current: held.
        viewModel.archiveProject(current.id)
        val pending = viewModel.pendingProjectSwitch.value!!
        assertEquals(ProjectsViewModel.PendingProjectSwitch.PendingAction.ARCHIVE, pending.action)
        assertEquals(current.id, pending.projectId)
        assertEquals(current.id, service.activeWorkspace.value?.activeProjectId)
        viewModel.confirmPendingProjectSwitch()
        viewModel.state.awaitWhere { it.currentProject == null }
        assertNull(viewModel.pendingProjectSwitch.value)
    }

    @Test
    fun `trashing the CURRENT project with unsaved work is held - cancel keeps the project`() {
        boot()
        val current = viewModel.state.value.currentProject!!
        attachUnsavedDraft()
        viewModel.trashProject(current.id)
        assertEquals(ProjectsViewModel.PendingProjectSwitch.PendingAction.TRASH, viewModel.pendingProjectSwitch.value!!.action)
        assertEquals(current.id, service.activeWorkspace.value?.activeProjectId)
        viewModel.cancelPendingProjectSwitch()
        assertEquals(
            ProjectLifecycleState.ACTIVE,
            runBlocking { projectRuntime.getProject(service.activeWorkspace.value!!.id, current.id) }!!.lifecycleState
        )
        assertEquals(current.id, service.activeWorkspace.value?.activeProjectId)
    }

    @Test
    fun `without unsaved work a project switch or creation is never held`() {
        boot()
        val current = viewModel.state.value.currentProject!!
        viewModel.createProject("هدف-بلا-مسودة", "")
        viewModel.state.awaitWhere { it.currentProject?.name == "هدف-بلا-مسودة" }
        val target = viewModel.state.value.currentProject!!
        viewModel.openProject(current.id)
        viewModel.state.awaitWhere { it.currentProject?.id == current.id }
        viewModel.openProject(target.id)
        assertNull(viewModel.pendingProjectSwitch.value)
        service.activeWorkspace.awaitWhere { it?.activeProjectId == target.id }
        viewModel.createProject("ثالث-بلا-مسودة", "")
        viewModel.state.awaitWhere { it.currentProject?.name == "ثالث-بلا-مسودة" }
        assertNull(viewModel.pendingProjectSwitch.value)
    }
}
