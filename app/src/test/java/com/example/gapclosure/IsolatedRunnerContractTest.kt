package com.example.gapclosure

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.application.governed.CodingToolchainService
import com.example.application.governed.GovernedPipelineFactory
import com.example.application.governed.SandboxLifecycleService
import com.example.domain.core.Outcome
import com.example.domain.core.runtime.IsolationLevel
import com.example.domain.core.security.governance.PrincipalType
import com.example.domain.core.tools.ToolFailure
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort
import com.example.infrastructure.persistence.AppDatabase
import com.example.infrastructure.tools.HonestUnavailableRunnerAdapter
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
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

/**
 * ============================================================================
 * IsolatedRunnerContractTest — D-FIW-1 (FIW Stage 5: the in-repo integration
 * contract for the isolated execution runner)
 * ============================================================================
 *
 * Proves the contract the closure order §8.4 demanded — the part that CAN
 * live in the repository today, with zero fabricated execution:
 *
 *  1. the honest-unavailable adapter REFUSES every submission with the
 *     explicit reason AND writes the audit trail row (scope-bound);
 *  2. status/events/cancel stay honestly empty/false (no fabricated state);
 *  3. the WIRING is real and reachable: when the host isolation meets the
 *     TRUE_ISOLATION requirement (the future infrastructure precondition —
 *     simulated here by a TRUE_ISOLATION host, exactly what a real runner
 *     environment would provide), the FULL governed chain runs: human
 *     approval (run_code is CRITICAL) → sandbox admission → the
 *     toolchain's submission rides the REAL port.
 *
 * What this test does NOT claim: that code ever executes. It does not —
 * the runner stays BLOCKED until real isolated infrastructure exists
 * (order §8.4: the phase stays open, honestly).
 */
@RunWith(RobolectricTestRunner::class)
class IsolatedRunnerContractTest {

    private lateinit var db: AppDatabase
    private lateinit var adapter: HonestUnavailableRunnerAdapter

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        adapter = HonestUnavailableRunnerAdapter(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun request() = IsolatedExecutionRunnerPort.RunnerRequest(
        runKind = IsolatedExecutionRunnerPort.RunKind.RUN,
        workspaceId = "ws-run",
        projectId = 7L,
        taskId = "task-run",
        executionId = "exec-run",
        inputFiles = listOf("src/main.py"),
        entryFile = "src/main.py",
        environmentSpec = "python:3.12",
        timeoutMs = 30_000L,
        requestedBy = "agent-runner-test"
    )

    @Test
    fun `the adapter refuses every submission with the explicit reason and an audit row`() = runBlocking {
        val submission = adapter.submit(request())
        assertTrue(submission is IsolatedExecutionRunnerPort.RunnerSubmission.Refused)
        val reason = (submission as IsolatedExecutionRunnerPort.RunnerSubmission.Refused).reason
        assertTrue(reason.contains("لا يوجد مشغّل تنفيذ معزول متاح"))

        // The audit trail: the refused request, scope-bound.
        val events = db.auditEventDao().recent(10)
        val audit = events.firstOrNull { it.action == "ISOLATED_RUN_REQUESTED" }
        assertNotNull(audit)
        assertEquals("DENIED", audit?.result)
        assertEquals("ws-run", audit?.workspaceId)
        assertEquals(7L, audit?.projectId)
        assertEquals("exec-run", audit?.resourceId)
        assertTrue(audit?.reason?.contains("لا يوجد مشغّل تنفيذ معزول متاح") == true)
    }

    @Test
    fun `status events and cancel stay honestly empty`() = runBlocking {
        assertNull(adapter.status("any-run"))
        val collected = adapter.events("any-run").toList()
        assertTrue(collected.isEmpty())
        assertFalse(adapter.cancel("any-run"))
    }

    @Test
    fun `the toolchain wiring is reachable when the isolation precondition is met`() = runBlocking {
        // The FUTURE-infrastructure precondition: a host whose isolation
        // meets the TRUE_ISOLATION requirement (a real runner environment).
        // With it, the FULL governed chain runs: human approval (run_code is
        // CRITICAL) → sandbox admission → the toolchain's submission rides
        // the REAL port contract.
        val parts = GovernedPipelineFactory.build(
            sandbox = SandboxLifecycleService(hostIsolationLevel = IsolationLevel.TRUE_ISOLATION)
        )
        val toolchain = CodingToolchainService(
            admission = parts.admission,
            workspaceStorage = parts.storage,
            isolatedRunner = adapter
        )

        // 1. The first attempt pauses at the human-approval stage (CRITICAL
        //    risk) — the durable request lands in the gate's store.
        val first = toolchain.executeTool(
            executionId = "exec-run",
            principalId = "agent-runner-test",
            principalType = PrincipalType.AGENT,
            toolName = "run_code",
            arguments = mapOf(
                "language" to "python",
                "code" to "print('hi')",
                "entry_file" to "src/main.py"
            ),
            projectId = 7L,
            workspaceId = "ws-run"
        )
        assertTrue(first is Outcome.Error)
        val firstFailure = (first as Outcome.Error).failure
        // 2. The user approves the pending request.
        val pending = parts.approvalGate.pendingApprovals(10)
            .firstOrNull { it.executionId == "exec-run" && it.toolName == "run_code" }
        assertNotNull("PENDING approval must exist; the first failure was: $firstFailure", pending)
        parts.approvalGate.approve(pending!!.approvalId, "user-runner-test")
        val token = parts.approvalGate.findApprovedToken("exec-run", "run_code")
        assertNotNull(token)

        // 3. The retry rides the WHOLE chain: approval consumed → sandbox
        //    (TRUE_ISOLATION host) → the toolchain submits through the
        //    contract → the honest refusal the user sees comes FROM THE
        //    CONTRACT, never a fabricated run.
        val outcome = toolchain.executeTool(
            executionId = "exec-run",
            principalId = "agent-runner-test",
            principalType = PrincipalType.AGENT,
            toolName = "run_code",
            arguments = mapOf(
                "language" to "python",
                "code" to "print('hi')",
                "entry_file" to "src/main.py"
            ),
            projectId = 7L,
            workspaceId = "ws-run",
            approvalTokenId = token
        )

        assertTrue(outcome is Outcome.Error)
        val failure = (outcome as Outcome.Error).failure
        assertTrue(failure is ToolFailure.CapabilityUnavailable)
        assertTrue(
            (failure as ToolFailure.CapabilityUnavailable).message.contains("لا يوجد مشغّل تنفيذ معزول متاح")
        )

        // And the audit row landed for THIS execution.
        val audit = db.auditEventDao().recent(10)
            .firstOrNull { it.action == "ISOLATED_RUN_REQUESTED" && it.resourceId == "exec-run" }
        assertNotNull(audit)
    }

    @Test
    fun `the production host isolation still denies run_code at admission - the current truth`() = runBlocking {
        // Today's production truth: the app-sandbox host does NOT meet the
        // TRUE_ISOLATION requirement — admission denies run_code BEFORE any
        // runner is consulted. This pins that the honest state did not
        // regress into a silent allow.
        val parts = GovernedPipelineFactory.build() // APP_SANDBOX_BEST_EFFORT host
        val toolchain = CodingToolchainService(
            admission = parts.admission,
            workspaceStorage = parts.storage,
            isolatedRunner = adapter
        )
        val outcome = toolchain.executeTool(
            executionId = "exec-today",
            principalId = "agent-runner-test",
            principalType = PrincipalType.AGENT,
            toolName = "run_code",
            arguments = mapOf(
                "language" to "python",
                "code" to "print('hi')",
                "entry_file" to "src/main.py"
            ),
            projectId = 7L,
            workspaceId = "ws-run"
        )
        assertTrue(outcome is Outcome.Error)
        val failure = (outcome as Outcome.Error).failure
        assertTrue(failure is ToolFailure.SecurityDenied)
        // No runner submission was made in this state (no audit row for it).
        assertTrue(
            db.auditEventDao().recent(10)
                .none { it.action == "ISOLATED_RUN_REQUESTED" && it.resourceId == "exec-today" }
        )
    }

    @Test
    fun `the declared input files ride the runner request - never a fabricated empty contract`() = runBlocking {
        // D-FIW-1 continuation (§8.2): when the caller DECLARES input files,
        // the request carries them (and the entry/target); when none are
        // declared the list is honestly empty — never invented paths.
        var captured: IsolatedExecutionRunnerPort.RunnerRequest? = null
        val recordingRunner = object : IsolatedExecutionRunnerPort {
            override suspend fun submit(request: IsolatedExecutionRunnerPort.RunnerRequest) =
                IsolatedExecutionRunnerPort.RunnerSubmission.Refused("اختبار التسجيل فقط").also {
                    captured = request
                }

            override fun events(runId: String) = kotlinx.coroutines.flow.emptyFlow<IsolatedExecutionRunnerPort.RunnerEvent>()
            override suspend fun status(runId: String) = null
            override suspend fun cancel(runId: String) = false
        }
        val parts = GovernedPipelineFactory.build(
            sandbox = SandboxLifecycleService(hostIsolationLevel = IsolationLevel.TRUE_ISOLATION)
        )
        val toolchain = CodingToolchainService(
            admission = parts.admission,
            workspaceStorage = parts.storage,
            isolatedRunner = recordingRunner
        )

        // Approve the CRITICAL tool once, then submit WITH declared files.
        val first = toolchain.executeTool(
            executionId = "exec-files",
            principalId = "agent-runner-test",
            principalType = PrincipalType.AGENT,
            toolName = "run_code",
            arguments = mapOf(
                "language" to "python",
                "code" to "print('hi')",
                "entry_file" to "src/main.py",
                "input_files" to listOf("src/main.py", "src/util.py", ""),
                "task_id" to "task-files",
                "timeout_ms" to 45_000
            ),
            projectId = 7L,
            workspaceId = "ws-run"
        )
        assertTrue(first is Outcome.Error)
        val pending = parts.approvalGate.pendingApprovals(10)
            .firstOrNull { it.executionId == "exec-files" && it.toolName == "run_code" }
        assertNotNull(pending)
        parts.approvalGate.approve(pending!!.approvalId, "user-runner-test")
        val token = parts.approvalGate.findApprovedToken("exec-files", "run_code")
        assertNotNull(token)

        val outcome = toolchain.executeTool(
            executionId = "exec-files",
            principalId = "agent-runner-test",
            principalType = PrincipalType.AGENT,
            toolName = "run_code",
            arguments = mapOf(
                "language" to "python",
                "code" to "print('hi')",
                "entry_file" to "src/main.py",
                "input_files" to listOf("src/main.py", "src/util.py", ""),
                "task_id" to "task-files",
                "timeout_ms" to 45_000
            ),
            projectId = 7L,
            workspaceId = "ws-run",
            approvalTokenId = token
        )
        assertTrue(outcome is Outcome.Error)

        // The DECLARED files rode the request (the blank entry dropped)…
        val request = captured
        assertNotNull(request)
        assertEquals(listOf("src/main.py", "src/util.py"), request!!.inputFiles)
        assertEquals("src/main.py", request.entryFile)
        assertEquals("task-files", request.taskId)
        assertEquals(45_000L, request.timeoutMs)
        assertEquals("python", request.environmentSpec)

        // …and the unit-level extraction is honest in BOTH directions: a
        // caller that declared NO files sends an honest empty contract (the
        // schema requires none), never an invented one.
        assertEquals(
            emptyList<String>(),
            CodingToolchainService.declaredInputFilesOf(mapOf("code" to "print('hi')"))
        )
    }
}
