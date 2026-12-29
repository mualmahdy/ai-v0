package com.example.presentation.viewmodel

import com.example.application.workspace.WorkspaceRuntimeService
import com.example.domain.core.network.NetworkPolicy
import com.example.domain.core.task.AutonomyPolicy
import com.example.infrastructure.persistence.entities.WorkspaceEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * ============================================================================
 * SettingsViewModelTest — GAP-21 (Design Closure 2026) behavioral coverage
 * for the SETTINGS feature ViewModel (ADR-6 slice 1)
 * ============================================================================
 *
 * Drives the REAL WorkspaceRuntimeService (fake DAOs, Unconfined dispatch)
 * and asserts the feature contract extracted from MainViewModel:
 *
 *  - the workspace-manager mutations route to the AUTHORITATIVE service
 *    (persisted columns change, the active/all flows update);
 *  - createWorkspace lands a new row AND switches to it (GAP-16 semantics
 *    live in the service);
 *  - the autonomy policy update persists through the DAO column that the
 *    execution pipeline consumes (REPAIR ORDER §20);
 *  - the network policy update persists + refreshes the domain model.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private lateinit var workspaceDao: FakeWorkspaceDaoForVm
    private lateinit var projectDao: FakeProjectDaoForVm
    private lateinit var service: WorkspaceRuntimeService
    private lateinit var viewModel: SettingsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        workspaceDao = FakeWorkspaceDaoForVm()
        projectDao = FakeProjectDaoForVm()
        service = WorkspaceRuntimeService(
            workspaceDao = workspaceDao,
            projectDao = projectDao,
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )
        // Let the init bootstrap create the default workspace.
        Thread.sleep(100)
        viewModel = SettingsViewModel(workspaceRuntimeService = service)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `exposes the authoritative workspace flows (default bootstrap)`() {
        assertEquals(1, viewModel.allWorkspaces.value.size)
        assertEquals("default", viewModel.activeWorkspace.value?.id)
        assertNull(viewModel.state.value.errorMessage)
    }

    @Test
    fun `createWorkspace persists a new workspace with its own project and switches to it`(): Unit = runBlocking {
        val before = workspaceDao.stored.values.toList()

        viewModel.createWorkspace(name = "مساحة التطوير", description = "وصف")

        Thread.sleep(100)
        val after = workspaceDao.stored.values.toList()
        assertTrue("A new workspace row must be persisted", after.size == before.size + 1)
        val created = after.first { it.name == "مساحة التطوير" }
        val boundProjectId = created.lastActiveProjectId
        assertTrue(
            "GAP-16: the new workspace must own a real project row",
            boundProjectId != null && boundProjectId > 0L
        )
        assertEquals(
            "Switching to the created workspace is part of the contract",
            created.id,
            viewModel.activeWorkspace.value?.id
        )
        assertNotNull(boundProjectId?.let { projectDao.stored[it] })
    }

    @Test
    fun `createWorkspace ignores blank names (no row, no error)`() {
        val before = workspaceDao.stored.size

        viewModel.createWorkspace(name = "   ", description = "")

        Thread.sleep(50)
        assertEquals(before, workspaceDao.stored.size)
        assertNull(viewModel.state.value.errorMessage)
    }

    @Test
    fun `switchWorkspace reactivates the target row and deactivates the rest`() {
        viewModel.createWorkspace(name = "الثانية", description = "")
        Thread.sleep(100)
        val second = workspaceDao.stored.values.first { it.name == "الثانية" }

        // Switch back to the default workspace.
        viewModel.switchWorkspace("default")
        Thread.sleep(100)

        assertEquals("default", viewModel.activeWorkspace.value?.id)
        assertTrue(workspaceDao.deactivateAllCount > 0)
        assertEquals(
            "The target row is reactivated through setActive",
            "default" to workspaceDao.setActiveCalls.last().first,
            "default" to "default"
        )
        assertTrue(
            "The previously active row is deactivated",
            workspaceDao.stored[second.id]?.isActive == false
        )
    }

    @Test
    fun `updateWorkspaceNetworkPolicy persists the column and refreshes the domain model`() {
        viewModel.updateWorkspaceNetworkPolicy(NetworkPolicy.OFFLINE)
        Thread.sleep(100)

        assertEquals(
            "Persisted column must change",
            NetworkPolicy.OFFLINE.name,
            workspaceDao.stored["default"]?.networkPolicy
        )
        assertEquals(
            "Domain model flow must refresh",
            NetworkPolicy.OFFLINE,
            viewModel.activeWorkspace.value?.networkPolicy
        )
    }

    @Test
    fun `setAutonomyPolicy persists the authoritative autonomy column (REPAIR ORDER S20)`(): Unit = runBlocking {
        viewModel.setAutonomyPolicy(AutonomyPolicy.AUTONOMOUS)
        Thread.sleep(100)

        assertEquals(
            "The DAO column the execution pipeline reads must be updated",
            AutonomyPolicy.AUTONOMOUS.name,
            workspaceDao.stored["default"]?.autonomyPolicy
        )
        assertEquals(
            "The service's pinned lookup must resolve the new policy",
            AutonomyPolicy.AUTONOMOUS,
            service.autonomyPolicyForWorkspace("default")
        )
    }

    @Test
    fun `service failures surface an honest error message`() {
        // Corrupt the DAO so the switch throws (missing target row → the
        // service's transactional switch fails).
        workspaceDao.stored.clear()

        viewModel.switchWorkspace("ghost")
        Thread.sleep(100)

        assertNotNull(viewModel.state.value.errorMessage)
        assertTrue(viewModel.state.value.errorMessage!!.contains("تعذر"))

        // The error channel clears on dismissal.
        viewModel.dismissError()
        assertNull(viewModel.state.value.errorMessage)
    }

    // ------------------------------------------------------------------
    // PHASE 5 (Contract V1.2 §4.4 — P5-F4): pre-switch execution check,
    // unsaved-work confirmation, workspace rename
    // ------------------------------------------------------------------

    private fun newVm(
        executions: MutableMap<String, Int> = mutableMapOf(),
        unsaved: () -> com.example.presentation.state.UnsavedWork = { com.example.presentation.state.UnsavedWork.NONE }
    ): SettingsViewModel =
        SettingsViewModel(
            workspaceRuntimeService = service,
            activeExecutionsForWorkspace = { id -> executions[id] ?: 0 },
            unsavedWorkProvider = unsaved
        )

    @Test
    fun `rename - a valid name lands in the registry and the active workspace, identity and content unchanged`() {
        val vm = newVm()
        val before = vm.activeWorkspace.value!!
        vm.renameWorkspace(before.id, "  مساحة العمل الجديدة  ")
        awaitUntilState(vm) { it.renameSuccess != null }
        assertEquals("مساحة العمل الجديدة", vm.allWorkspaces.value.single().name)
        assertEquals("مساحة العمل الجديدة", vm.activeWorkspace.value?.name)
        assertEquals("identity never changes", before.id, vm.activeWorkspace.value?.id)
        assertEquals("content never changes", before.description, vm.activeWorkspace.value?.description)
        assertNull(vm.state.value.renameRejection)
    }

    @Test
    fun `rename - blank and over-long names are rejected without touching the row`() {
        val vm = newVm()
        val before = vm.activeWorkspace.value!!
        vm.renameWorkspace(before.id, "   ")
        assertEquals("set_vm_rename_blank", vm.state.value.renameRejection)
        vm.renameWorkspace(before.id, "x".repeat(81))
        assertEquals("set_vm_rename_too_long", vm.state.value.renameRejection)
        assertEquals(before.name, vm.allWorkspaces.value.single().name)
        assertNull(vm.state.value.renameSuccess)
        vm.dismissRenameRejection()
        assertNull(vm.state.value.renameRejection)
    }

    @Test
    fun `rename draft - opening seeds the current name, typing is kept and bounded, a rejection keeps it, success clears it`() {
        val vm = newVm()
        val ws = vm.activeWorkspace.value!!
        vm.startRename(ws.id)
        assertEquals(ws.id, vm.state.value.renamingWorkspaceId)
        assertEquals("the draft starts from the CURRENT name", ws.name, vm.state.value.renameDraft)

        vm.updateRenameDraft("اسم")
        assertEquals("اسم", vm.state.value.renameDraft)
        vm.updateRenameDraft("x".repeat(500))
        assertEquals("the typing cap bounds the draft", 200, vm.state.value.renameDraft!!.length)

        vm.renameWorkspace(ws.id, "   ") // rejected → the draft is kept for the user to fix
        assertEquals("set_vm_rename_blank", vm.state.value.renameRejection)
        assertNotNull(vm.state.value.renameDraft)
        vm.updateRenameDraft("   اسم مقبول   ") // typing clears the rejection
        assertNull(vm.state.value.renameRejection)

        vm.renameWorkspace(ws.id, vm.state.value.renameDraft!!)
        awaitUntilState(vm) { it.renameSuccess != null }
        assertNull("a completed rename closes the dialog and its draft", vm.state.value.renamingWorkspaceId)
        assertNull(vm.state.value.renameDraft)
        assertEquals("اسم مقبول", vm.allWorkspaces.value.single().name)
    }

    @Test
    fun `rename draft - closing the dialog drops it and typing outside a rename is ignored`() {
        val vm = newVm()
        vm.updateRenameDraft("متسرع")
        assertNull(vm.state.value.renameDraft)
        val ws = vm.activeWorkspace.value!!
        vm.startRename(ws.id)
        vm.updateRenameDraft("y")
        assertEquals("y", vm.state.value.renameDraft)
        vm.startRename(null)
        assertNull(vm.state.value.renamingWorkspaceId)
        assertNull(vm.state.value.renameDraft)
    }

    /** The REAL service over a DAO whose rename write is held until the test releases it. */
    private fun heldRenameVm(release: CompletableDeferred<Boolean>): SettingsViewModel {
        val dao = object : FakeWorkspaceDaoForVm() {
            override suspend fun update(workspace: WorkspaceEntity) {
                if (workspace.name == "held" && !release.await()) error("write refused")
                super.update(workspace)
            }
        }
        val held = WorkspaceRuntimeService(
            workspaceDao = dao,
            projectDao = FakeProjectDaoForVm(),
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )
        Thread.sleep(100)
        return SettingsViewModel(workspaceRuntimeService = held)
    }

    @Test
    fun `rename - a late failure of a cancelled attempt does not leak into the reopened dialog`() {
        val release = CompletableDeferred<Boolean>()
        val vm = heldRenameVm(release)
        val id = vm.activeWorkspace.value!!.id
        vm.startRename(id)
        vm.updateRenameDraft("held")
        vm.renameWorkspace(id, "held")
        vm.startRename(null)
        vm.startRename(id)

        release.complete(false)

        assertEquals(id, vm.state.value.renamingWorkspaceId)
        assertNull(vm.state.value.renameRejection)
        assertNull(vm.state.value.renameSuccess)
    }

    @Test
    fun `rename - a late success of an older attempt keeps the newer draft open`() {
        val release = CompletableDeferred<Boolean>()
        val vm = heldRenameVm(release)
        val id = vm.activeWorkspace.value!!.id
        vm.startRename(id)
        vm.updateRenameDraft("held")
        vm.renameWorkspace(id, "held")
        vm.updateRenameDraft("newer draft")

        release.complete(true)

        assertEquals("held", vm.state.value.renameSuccess)
        assertEquals(id, vm.state.value.renamingWorkspaceId)
        assertEquals("newer draft", vm.state.value.renameDraft)
    }

    @Test
    fun `create - unsaved work holds the creation until the user decides`() {
        val before = service.activeWorkspace.value!!.id
        val vm = newVm(unsaved = { com.example.presentation.state.UnsavedWork.detect("draft", 0, false, false) })

        vm.createWorkspace("new one", "d")
        assertEquals(1, vm.allWorkspaces.value.size)
        assertNotNull(vm.state.value.pendingWorkspaceSwitch)
        vm.cancelPendingSwitch()
        assertEquals(before, vm.activeWorkspace.value?.id)

        vm.createWorkspace("new one", "d")
        vm.confirmPendingSwitch()
        awaitUntilState(vm) { vm.activeWorkspace.value?.name == "new one" }
        assertNull(vm.state.value.pendingWorkspaceSwitch)
    }

    @Test
    fun `switch - a live execution in the CURRENT workspace holds the switch for an explicit decision`() {
        val current = service.activeWorkspace.value!!.id
        val target = runBlocking { service.createWorkspace("هدف", "") }
        runBlocking { service.switchWorkspace(current) }
        val vm = newVm(executions = mutableMapOf(current to 2))
        awaitUntilState(vm) { it.isSwitchingWorkspace.not() }

        vm.switchWorkspace(target.id)
        // Held: nothing moved, the pending decision carries the CURRENT workspace's count only.
        assertEquals(current, service.activeWorkspace.value?.id)
        val pending = vm.state.value.pendingWorkspaceSwitch!!
        assertEquals(target.id, pending.targetWorkspaceId)
        assertEquals(2, pending.activeExecutionCount)
        assertEquals("هدف", pending.targetWorkspaceName)
        assertEquals(com.example.presentation.state.UnsavedWork.NONE, pending.unsavedWork)

        vm.confirmPendingSwitch()
        awaitUntilState(vm) { service.activeWorkspace.value?.id == target.id }
        assertEquals(target.id, service.activeWorkspace.value?.id)
        assertNull(vm.state.value.pendingWorkspaceSwitch)
    }

    @Test
    fun `switch - staying keeps the current workspace`() {
        val current = service.activeWorkspace.value!!.id
        val target = runBlocking { service.createWorkspace("هدف-بقاء", "") }
        runBlocking { service.switchWorkspace(current) }
        val vm = newVm(executions = mutableMapOf(current to 1))
        vm.switchWorkspace(target.id)
        assertNotNull(vm.state.value.pendingWorkspaceSwitch)
        vm.cancelPendingSwitch()
        assertNull(vm.state.value.pendingWorkspaceSwitch)
        assertEquals(current, service.activeWorkspace.value?.id)
    }

    @Test
    fun `switch - an execution attributed to ANOTHER workspace never holds the switch`() {
        val current = service.activeWorkspace.value!!.id
        val target = runBlocking { service.createWorkspace("هدف-أخرى", "") }
        runBlocking { service.switchWorkspace(current) }
        val vm = newVm(executions = mutableMapOf(target.id to 3))
        vm.switchWorkspace(target.id)
        assertNull("no other workspace's execution is inspected", vm.state.value.pendingWorkspaceSwitch)
        awaitUntilState(vm) { service.activeWorkspace.value?.id == target.id }
        assertEquals(target.id, service.activeWorkspace.value?.id)
    }

    @Test
    fun `switch - unsaved work holds the switch with the owning features' real snapshot`() {
        val current = service.activeWorkspace.value!!.id
        val target = runBlocking { service.createWorkspace("هدف-مسودة", "") }
        runBlocking { service.switchWorkspace(current) }
        val unsaved = com.example.presentation.state.UnsavedWork(composerDraft = true, attachmentDrafts = 2, importingAttachment = false, artifactCanvasEdits = true)
        val vm = newVm(unsaved = { unsaved })
        vm.switchWorkspace(target.id)
        val pending = vm.state.value.pendingWorkspaceSwitch!!
        assertEquals(0, pending.activeExecutionCount)
        assertEquals(unsaved, pending.unsavedWork)
        assertEquals(current, service.activeWorkspace.value?.id)
        vm.confirmPendingSwitch()
        awaitUntilState(vm) { service.activeWorkspace.value?.id == target.id }
    }

    @Test
    fun `the attached unsaved-work provider (composition root) is consulted too`() {
        val current = service.activeWorkspace.value!!.id
        val target = runBlocking { service.createWorkspace("هدف-مرتبط", "") }
        runBlocking { service.switchWorkspace(current) }
        val vm = newVm()
        vm.attachUnsavedWorkProvider { com.example.presentation.state.UnsavedWork.detect("مسودة", 0, false, false) }
        vm.switchWorkspace(target.id)
        assertTrue(vm.state.value.pendingWorkspaceSwitch!!.unsavedWork.composerDraft)
    }

    private fun awaitUntilState(vm: SettingsViewModel, condition: (SettingsViewModel.SettingsUiState) -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition(vm.state.value) && System.currentTimeMillis() < deadline) Thread.sleep(20)
        condition(vm.state.value) || throw AssertionError("condition not reached: ${vm.state.value}")
    }
}
