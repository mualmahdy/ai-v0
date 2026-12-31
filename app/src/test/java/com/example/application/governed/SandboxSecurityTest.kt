package com.example.application.governed

import com.example.domain.core.Outcome
import com.example.domain.core.security.sandbox.SandboxTransferPolicy
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** Acceptance tests of contract AI-V0-SEC-SBX-02, path A. */
class SandboxSecurityTest {

    // ---- A1: trust ----

    @Test
    fun `an ordinary MCP server offering run_command never passes the sandbox gate`() = runBlocking {
        val f = SandboxFixture(FakeRunnerWire(isRunner = false))
        assertTrue(f.trust.inspect(f.server.id).isFailure)
        val outcome = f.approveAndRun("run_code", python("print(1)"))
        assertTrue(outcome.denial(), outcome.denial().contains("SANDBOX"))
        assertTrue(f.wire.commands.isEmpty())
    }

    @Test
    fun `a runner that only describes itself is not trusted until the user approves it`() = runBlocking {
        val f = SandboxFixture()
        assertTrue(f.trust.inspect(f.server.id).isSuccess)
        assertTrue(f.approveAndRun("run_code", python("print(1)")).denial().contains("SANDBOX"))
        assertTrue(f.wire.commands.isEmpty())
    }

    @Test
    fun `changed endpoint, identity, backend or an expired approval blocks execution`() = runBlocking {
        val changes: List<(SandboxFixture) -> Unit> = listOf(
            { it.server = it.server.copy(endpointUri = "https://other.test/mcp") },
            { it.wire.runnerId = "runner-2" },
            { it.wire.backendVersion = "0.10.0" },
            { it.now += 91L * 24 * 60 * 60 * 1000 },
            { it.wire.isRunner = false }
        )
        for (change in changes) {
            val f = SandboxFixture()
            f.trustRunner()
            change(f)
            val outcome = f.call("run_code", python("print(1)"))
            assertTrue(outcome is Outcome.Error)
            assertTrue("no consent is asked for a blocked run", f.gate.pendingApprovals().isEmpty())
            assertTrue(f.wire.commands.isEmpty())
        }
    }

    // ---- A2: transfer ----

    @Test
    fun `only the listed files leave the app`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("src/a.py", "A = 1")
        f.write("src/b.py", "B = 2")
        assertTrue(f.approveAndRun("run_code", python("print(1)", "src/a.py")) is Outcome.Success)
        assertEquals(setOf("src/a.py", "_aiv0_main.py"), f.wire.commands.single().getJSONObject("files").keys().asSequence().toSet())
    }

    @Test
    fun `secrets, traversal, binaries and oversize files are refused before consent`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val sensitive = listOf(
            ".env", "app/.env.local", ".npmrc", "gradle.properties", "local.properties", "id_ed25519",
            "release.keystore", "certs/server.pem", ".git/config", "data/app.db", "service-account-prod.json"
        )
        sensitive.forEach { f.write(it, "x") }
        f.write("notes.txt", "key = AKIAABCDEFGHIJKLMNOP")
        f.write("big.txt", "x".repeat(SandboxTransferPolicy.MAX_FILE_BYTES + 1))
        f.write("bin.dat", "a\u0000b")
        val refused = sensitive + listOf("notes.txt", "big.txt", "bin.dat", "../x", "/etc/passwd", "a//b", "a/./b", "missing.py")
        for (path in refused) {
            assertTrue(path, f.call("run_code", python("print(1)", path)) is Outcome.Error)
        }
        assertTrue(f.gate.pendingApprovals().isEmpty())
        assertTrue(f.wire.commands.isEmpty())
    }

    @Test
    fun `run_tests without an explicit file list is refused instead of copying the project`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("test_a.py", "x")
        assertTrue(f.call("run_tests", mapOf("input_files" to emptyList<String>())).denial().contains("input_files"))
    }

    // ---- A6: approval ----

    @Test
    fun `the prompt names the destination, the files and the code`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("a.py", "A = 1")
        f.call("run_code", python("print('hello')", "a.py"))
        val prompt = f.gate.pendingApprovals().single().prompt
        listOf("https://runner.test/mcp", "a.py", SandboxTransferPolicy.sha256("A = 1").take(12), "print('hello')")
            .forEach { assertTrue(it, prompt.contains(it)) }
    }

    @Test
    fun `an approval is void when the code or a file changes, and is used once`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("a.py", "A = 1")
        val arguments = python("print(1)", "a.py")
        f.call("run_code", arguments)
        val first = f.gate.pendingApprovals().single()
        f.gate.approve(first.approvalId, "user")

        f.write("a.py", "A = 2")
        assertTrue(f.call("run_code", arguments, token = first.approvalId).denial().startsWith("HUMAN_APPROVAL_PENDING"))
        assertTrue(f.call("run_code", python("print(2)", "a.py"), token = first.approvalId).denial().startsWith("HUMAN_APPROVAL_PENDING"))
        assertTrue(f.wire.commands.isEmpty())

        f.write("a.py", "A = 1")
        assertTrue(f.call("run_code", arguments, token = first.approvalId) is Outcome.Success)
        assertTrue(f.call("run_code", arguments, token = first.approvalId) is Outcome.Error)
        assertEquals(1, f.wire.commands.size)
    }

    @Test
    fun `a standing grant never replaces approval of the content`() = runBlocking {
        val f = SandboxFixture(consent = ConsentGrantPort { true })
        f.trustRunner()
        assertTrue(f.call("run_code", python("print(1)")).denial().startsWith("HUMAN_APPROVAL_PENDING"))
        assertTrue(f.wire.commands.isEmpty())
    }

    @Test
    fun `a replayed turn with two consented steps completes instead of looping`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val (a, b) = python("print('a')") to python("print('b')")
        suspend fun step(arguments: Map<String, Any?>, execution: String) =
            f.call("run_code", arguments, execution, f.gate.findApprovedToken(execution, "run_code"))
        suspend fun approveAndArm() {
            val pending = f.gate.pendingApprovals().single()
            f.gate.approve(pending.approvalId, "user")
            f.gate.armRetry(pending.approvalId, "run_code")
        }
        assertTrue(step(a, "t1") is Outcome.Error)
        approveAndArm()
        assertTrue(step(a, "t2") is Outcome.Success)
        assertTrue(step(b, "t2") is Outcome.Error)
        approveAndArm()
        // The first step's one-shot approval is spent: replaying it asks again.
        assertTrue(step(a, "t3") is Outcome.Error)
        approveAndArm()
        assertTrue(step(a, "t4") is Outcome.Success)
        assertTrue(step(b, "t4") is Outcome.Success)
        assertEquals(3, f.wire.commands.size)
    }

    // ---- A3: outputs ----

    private fun output(path: String, content: String) = JSONObject()
        .put("path", path).put("sha256", SandboxTransferPolicy.sha256(content))
        .put("contentB64", Base64.getEncoder().encodeToString(content.toByteArray()))

    private suspend fun runProducing(f: SandboxFixture, vararg outputs: JSONObject): String {
        f.wire.outputs = JSONArray().apply { outputs.forEach { put(it) } }
        val result = f.approveAndRun("run_code", python("print(1)", "a.py")) as Outcome.Success
        return Regex("run_id=(run_[0-9a-f-]+)").find(result.value.content)!!.groupValues[1]
    }

    @Test
    fun `outputs stay in quarantine until approved, and hostile paths never enter it`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("a.py", "old")
        val id = runProducing(f, output("a.py", "new"), output("b.txt", "made"), output("../evil", "x"), output(".env", "x"))
        assertEquals(listOf("a.py", "b.txt"), f.staging.get(id)!!.files.map { it.path })
        assertEquals("old", (f.storage.readFile(1L, "a.py") as Outcome.Success).value)
        assertFalse(f.storage.fileExists(1L, "b.txt"))

        assertTrue(f.approveAndRun("apply_run_outputs", mapOf("run_id" to id), "apply") is Outcome.Success)
        assertEquals("new", (f.storage.readFile(1L, "a.py") as Outcome.Success).value)
        assertEquals("made", (f.storage.readFile(1L, "b.txt") as Outcome.Success).value)
    }

    @Test
    fun `outputs never overwrite a file that changed or was not sent`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("a.py", "old")
        f.write("unsent.txt", "keep")
        val changed = runProducing(f, output("a.py", "new"))
        f.write("a.py", "edited meanwhile")
        assertTrue(f.call("apply_run_outputs", mapOf("run_id" to changed), "x") is Outcome.Error)
        val unsent = runProducing(f, output("unsent.txt", "overwritten"))
        assertTrue(f.call("apply_run_outputs", mapOf("run_id" to unsent), "y") is Outcome.Error)
        assertEquals("keep", (f.storage.readFile(1L, "unsent.txt") as Outcome.Success).value)
    }

    // ---- A5: lifecycle ----

    private fun request(binding: String?) = IsolatedExecutionRunnerPort.RunnerRequest(
        runKind = IsolatedExecutionRunnerPort.RunKind.RUN, workspaceId = "ws", projectId = 1L, taskId = "",
        executionId = "e", inputFiles = emptyList(), entryFile = "", environmentSpec = "python",
        timeoutMs = 30_000L, requestedBy = "agent", code = "print('CANARY-7731')", approvedBinding = binding
    )

    private suspend fun binding(f: SandboxFixture): String {
        val prepared = f.planner.prepare(com.example.infrastructure.tools.SandboxRunSpec.of(request(null)), 1L)
        return (prepared as com.example.infrastructure.tools.SandboxPlanBuilder.Preparation.Ready).prepared.plan.binding
    }

    @Test
    fun `the runner refuses a submission without the approved binding`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        for (bad in listOf(null, "other")) {
            assertTrue(f.runner.submit(request(bad)) is IsolatedExecutionRunnerPort.RunnerSubmission.Refused)
        }
        assertTrue(f.wire.commands.isEmpty())
    }

    @Test
    fun `collecting events twice runs once, and audit lines carry no code`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val id = (f.runner.submit(request(binding(f))) as IsolatedExecutionRunnerPort.RunnerSubmission.Accepted).runId
        withTimeout(5_000) {
            repeat(2) { assertTrue(f.runner.events(id).toList().last() is RunnerEvent.Completed) }
        }
        assertEquals(1, f.wire.commands.size)
        assertEquals("SUCCEEDED", f.runner.status(id)!!.phase)
        assertFalse(f.runner.cancel(id))
        assertTrue(f.auditLines.isNotEmpty())
        assertFalse(f.auditLines.any { it.contains("CANARY") })
    }

    @Test
    fun `cancel yields one terminal state and closes the sandbox`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val hold = CompletableDeferred<Unit>()
        f.wire.hold = hold
        val id = (f.runner.submit(request(binding(f))) as IsolatedExecutionRunnerPort.RunnerSubmission.Accepted).runId
        withTimeout(5_000) { while (f.wire.commands.isEmpty()) delay(5) }
        val deletesBefore = f.wire.deletes
        assertTrue(f.runner.cancel(id))
        assertFalse(f.runner.cancel(id))
        assertTrue(f.wire.deletes > deletesBefore)
        hold.complete(Unit)
        withTimeout(5_000) {
            assertEquals(1, f.runner.events(id).toList().count { it is RunnerEvent.Cancelled || it is RunnerEvent.Completed })
        }
        assertEquals("CANCELLED", f.runner.status(id)!!.phase)
    }

    @Test
    fun `the runner's real stop reason reaches the agent`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.wire.reason = "RESOURCE_LIMIT"
        val outcome = f.approveAndRun("run_code", python("print(1)")) as Outcome.Error
        assertTrue(outcome.diagnosticMessage.contains("الموارد"))
    }

    // ---- terminal: the same gate as the agent ----

    @Test
    fun `a typed command asks for consent, keeps its sandbox and uploads files once`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("a.py", "A = 1")
        val terminal = SandboxTerminalService(f.toolchain, f.gate, { "ws" to 1L }, { "user" }, f.runner::closeSession)
        repeat(2) {
            val step = terminal.prepare("ls", listOf("a.py"))
            assertTrue(f.wire.commands.size == it)
            val pending = (step as SandboxTerminalService.Step.NeedsApproval).pending
            assertTrue(pending.prompt.contains("ls"))
            assertEquals("42\n[exit code 0, 0.01s]", terminal.confirm(pending))
        }
        assertNotNull(f.wire.commands[0].opt("files"))
        assertNull(f.wire.commands[1].opt("files"))
        val before = f.wire.deletes
        terminal.close()
        assertTrue(f.wire.deletes > before)
    }
}
