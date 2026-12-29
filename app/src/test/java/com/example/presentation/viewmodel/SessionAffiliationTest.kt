package com.example.presentation.viewmodel

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.application.bootstrap.WorkspaceBootstrapOrchestrator
import com.example.application.project.ProjectRuntimeService
import com.example.application.session.ConversationSessionService
import com.example.application.workspace.WorkspaceRuntimeService
import com.example.domain.core.project.Project
import com.example.domain.core.session.ChatMode
import com.example.domain.core.session.ConversationSession
import com.example.domain.core.session.ConversationSessionId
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
import java.util.concurrent.atomic.AtomicInteger

/**
 * ============================================================================
 * PHASE 5 (Contract V1.2 §4.2 / §7.3 — P5-F2) — Session Affiliation & Filters
 * ============================================================================
 *
 * Pins the session browser's scope over the REAL stack (in-memory Room +
 * the REAL SQL-predicate DAO query + REAL services — the contract's "any
 * new query must be tested with a real executor", §11.8):
 *
 *  "workspaceId = currentWorkspaceId AND (projectId IS NULL OR projectId = activeProjectId)"
 *
 *  - a workspace-shared session and the ACTIVE project's private sessions are
 *    listed together; a sibling project's session and another workspace's
 *    session are never listed;
 *  - with no active project only the workspace-shared sessions are listed;
 *  - a project switch re-shapes the list; a workspace switch leaves no row
 *    and no project NAME from the previous scope behind;
 *  - the scope's project name is the REAL active project's name, read once
 *    per scope (never once per session);
 *  - opening keeps the existing authorization (getSessionWithTurns).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SessionAffiliationTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private lateinit var db: AppDatabase
    private lateinit var baseDir: File
    private lateinit var service: WorkspaceRuntimeService
    private lateinit var projectRuntime: ProjectRuntimeService
    private lateinit var sessionService: ConversationSessionService
    private lateinit var viewModel: SessionsViewModel
    private var serviceScope: CoroutineScope? = null
    private val lookups = AtomicInteger(0)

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
        baseDir = File(context.filesDir, "test_session_affiliation").apply { deleteRecursively(); mkdirs() }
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
        lookups.set(0)
        viewModel = SessionsViewModel(
            conversationSessionService = sessionService,
            activeWorkspace = service.activeWorkspace,
            activeProjectLookup = { ws, id -> lookups.incrementAndGet(); projectRuntime.getProject(ws, id) },
            projectLookupDispatcher = dispatcher
        )
    }

    private fun boot(): String {
        newRealStack()
        service.activeWorkspace.awaitWhere { it != null }
        viewModel.state.awaitWhere { !it.isLoading }
        return service.activeWorkspace.value!!.id
    }

    private suspend fun session(ws: String, project: Long?, mode: ChatMode = ChatMode.QUICK_CHAT, title: String): ConversationSession =
        requireNotNull(
            sessionService.createSession(mode = mode, title = title, projectId = project, workspaceId = ws)
        )

    private fun ids() = viewModel.state.value.sessions.map { it.id.value }

    // ------------------------------------------------------------------
    // The union scope
    // ------------------------------------------------------------------

    @Test
    fun `shared and ACTIVE-project sessions are listed together - sibling and other-workspace sessions never`() {
        val ws = boot()
        val a = runBlocking { projectRuntime.createProject(ws, "أ", activate = true)!! }
        val b = runBlocking { projectRuntime.createProject(ws, "ب", activate = false)!! }
        val shared = runBlocking { session(ws, null, title = "مشتركة") }
        val own = runBlocking { session(ws, a.id, title = "خاصة بأ") }
        val sibling = runBlocking { session(ws, b.id, title = "خاصة بب") }
        val otherWs = runBlocking { service.createWorkspace("مساحة أخرى", "") }
        val foreign = runBlocking { session(otherWs.id, null, title = "خارجية") }

        // Back on the first workspace, project A active (createWorkspace switched away).
        runBlocking { service.switchWorkspace(ws) }
        runBlocking { service.setActiveProject(a.id) }
        viewModel.state.awaitWhere { it.activeProjectId == a.id && it.sessions.map { s -> s.id.value }.containsAll(listOf(shared.id.value, own.id.value)) }

        assertEquals(setOf(shared.id.value, own.id.value), ids().toSet())
        assertFalse(ids().contains(sibling.id.value))
        assertFalse(ids().contains(foreign.id.value))
        // Every listed row belongs to this workspace and to the scope.
        assertTrue(viewModel.state.value.sessions.all { it.workspaceId == ws })
        assertTrue(viewModel.state.value.sessions.all { it.projectId == null || it.projectId == a.id })
    }

    @Test
    fun `with no active project only the workspace-shared sessions are listed`() {
        val ws = boot()
        val p = runBlocking { projectRuntime.createProject(ws, "مشروع", activate = false)!! }
        val shared = runBlocking { session(ws, null, title = "مشتركة") }
        val own = runBlocking { session(ws, p.id, title = "خاصة") }
        runBlocking { service.setActiveProject(null) }

        viewModel.state.awaitWhere { it.activeProjectId == null && it.sessions.any { s -> s.id == shared.id } }
        assertEquals(listOf(shared.id.value), ids())
        assertFalse(ids().contains(own.id.value))
        assertNull("no project ⇒ no project name", viewModel.state.value.activeProjectName)
    }

    @Test
    fun `a project switch re-shapes the list and the scope name follows the new project`() {
        val ws = boot()
        val a = runBlocking { projectRuntime.createProject(ws, "المشروع ألف", activate = true)!! }
        val b = runBlocking { projectRuntime.createProject(ws, "المشروع باء", activate = false)!! }
        val shared = runBlocking { session(ws, null, title = "مشتركة") }
        val ownA = runBlocking { session(ws, a.id, title = "خاصة بألف") }
        val ownB = runBlocking { session(ws, b.id, title = "خاصة بباء") }
        // The service's own mirror moves through setActiveProject (the production
        // path ProjectsViewModel.createProject routes through) — not through the
        // project runtime's durable column alone.
        runBlocking { service.setActiveProject(a.id) }

        viewModel.state.awaitWhere { it.activeProjectId == a.id && it.sessions.any { s -> s.id == ownA.id } }
        assertEquals(setOf(shared.id.value, ownA.id.value), ids().toSet())
        assertEquals("المشروع ألف", viewModel.state.value.activeProjectName)

        runBlocking { service.setActiveProject(b.id) }
        viewModel.state.awaitWhere { it.activeProjectId == b.id && it.sessions.any { s -> s.id == ownB.id } }
        assertEquals(setOf(shared.id.value, ownB.id.value), ids().toSet())
        assertFalse("the previous project's private session left the list", ids().contains(ownA.id.value))
        assertEquals("المشروع باء", viewModel.state.value.activeProjectName)
    }

    @Test
    fun `a workspace switch leaves no row and no project name from the previous scope`() {
        val ws = boot()
        val a = runBlocking { projectRuntime.createProject(ws, "مشروع الأولى", activate = true)!! }
        val sharedHome = runBlocking { session(ws, null, title = "مشتركة في الأولى") }
        val ownHome = runBlocking { session(ws, a.id, title = "خاصة بالأولى") }
        runBlocking { service.setActiveProject(a.id) }
        viewModel.state.awaitWhere { it.activeProjectId == a.id && it.sessions.any { s -> s.id == ownHome.id } }
        assertEquals("مشروع الأولى", viewModel.state.value.activeProjectName)

        val other = runBlocking { service.createWorkspace("المساحة الثانية", "") }
        val otherProject = runBlocking { projectRuntime.createProject(other.id, "مشروع الثانية", activate = true)!! }
        runBlocking { service.setActiveProject(otherProject.id) }
        val sharedOther = runBlocking { session(other.id, null, title = "مشتركة في الثانية") }

        viewModel.state.awaitWhere { it.scopeWorkspaceId == other.id && it.activeProjectId == otherProject.id && it.sessions.any { s -> s.id == sharedOther.id } }
        assertEquals(listOf(sharedOther.id.value), ids())
        assertTrue(viewModel.state.value.sessions.all { it.workspaceId == other.id })
        assertEquals("مشروع الثانية", viewModel.state.value.activeProjectName)
        assertFalse("no previous-workspace project name", viewModel.state.value.activeProjectName == "مشروع الأولى")
    }

    @Test
    fun `the scope name is the REAL active project read once per scope, never once per session`() {
        val ws = boot()
        val a = runBlocking { projectRuntime.createProject(ws, "مشروع حقيقي", activate = true)!! }
        runBlocking { service.setActiveProject(a.id) }
        repeat(5) { runBlocking { session(ws, a.id, title = "جلسة $it") } }
        repeat(5) { runBlocking { session(ws, null, title = "مشتركة $it") } }

        viewModel.state.awaitWhere { it.activeProjectId == a.id && it.sessions.size == 10 }
        assertEquals("مشروع حقيقي", viewModel.state.value.activeProjectName)
        // One read for THIS scope (the bootstrap scope may have read once before it).
        assertTrue("lookups must be per scope, not per row (got ${lookups.get()})", lookups.get() <= 2)
        // Renaming the project is picked up on the next scope landing (the name is never cached across scopes).
        runBlocking { projectRuntime.renameProject(ws, a.id, "اسم جديد", null) }
        runBlocking { service.setActiveProject(null) }
        runBlocking { service.setActiveProject(a.id) }
        viewModel.state.awaitWhere { it.activeProjectId == a.id && it.activeProjectName == "اسم جديد" }
    }

    // ------------------------------------------------------------------
    // Authorization is unchanged
    // ------------------------------------------------------------------

    @Test
    fun `opening keeps the existing authorization - shared opens under any project, a sibling private session does not`() {
        val ws = boot()
        val a = runBlocking { projectRuntime.createProject(ws, "أ", activate = true)!! }
        val b = runBlocking { projectRuntime.createProject(ws, "ب", activate = false)!! }
        val shared = runBlocking { session(ws, null, title = "مشتركة") }
        val ownB = runBlocking { session(ws, b.id, title = "خاصة بب") }
        runBlocking { service.setActiveProject(a.id) }

        // Workspace-shared: reachable from the active project.
        assertNotNull(runBlocking { sessionService.getSessionWithTurns(shared.id, ws, expectedProjectId = a.id) })
        // A sibling project's private session: NOT openable from project A, and not listed.
        assertNull(runBlocking { sessionService.getSessionWithTurns(ownB.id, ws, expectedProjectId = a.id) })
        viewModel.state.awaitWhere { it.activeProjectId == a.id && it.sessions.any { s -> s.id == shared.id } }
        assertFalse(ids().contains(ownB.id.value))
        // Another workspace cannot even see the shared session (workspace authorization intact).
        assertNull(runBlocking { sessionService.getSessionWithTurns(shared.id, "ws_other", expectedProjectId = null) })
    }

    @Test
    fun `the DAO query itself returns the union and nothing wider`() {
        val ws = boot()
        val a = runBlocking { projectRuntime.createProject(ws, "أ", activate = false)!! }
        val b = runBlocking { projectRuntime.createProject(ws, "ب", activate = false)!! }
        val shared = runBlocking { session(ws, null, title = "مشتركة") }
        val ownA = runBlocking { session(ws, a.id, title = "أ") }
        runBlocking { session(ws, b.id, title = "ب") }
        val other = runBlocking { service.createWorkspace("أخرى", "") }
        runBlocking { session(other.id, null, title = "خارجية") }

        val dao = db.conversationSessionDao()
        val unionA = runBlocking { dao.forWorkspaceAndActiveProjectOnce(ws, a.id).map { it.sessionId }.toSet() }
        assertEquals(setOf(shared.id.value, ownA.id.value), unionA)
        val sharedOnly = runBlocking { dao.forWorkspaceAndActiveProjectOnce(ws, null).map { it.sessionId }.toSet() }
        assertEquals("a null active project never widens to project rows", setOf(shared.id.value), sharedOnly)
        val none = runBlocking { dao.forWorkspaceAndActiveProjectOnce("ws_missing", a.id) }
        assertTrue(none.isEmpty())
        // The existing private-only query is untouched (ProjectsViewModel's session count depends on it).
        val privateOnly = runBlocking { dao.forWorkspaceAndProjectOnce(ws, a.id).map { it.sessionId }.toSet() }
        assertEquals(setOf(ownA.id.value), privateOnly)
    }
}
