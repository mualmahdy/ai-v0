package com.example.application.governed

import com.example.domain.core.Outcome
import com.example.domain.core.security.sandbox.SandboxApprovalScope
import com.example.domain.core.security.sandbox.SandboxProtocol
import com.example.domain.core.security.sandbox.SandboxTransferPolicy
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerEvent
import com.example.infrastructure.tools.SandboxRunnerTrust
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
    fun `changed endpoint, identity, code version, backend, policy, probe or an expired approval blocks execution`() = runBlocking {
        val changes: List<Pair<String, (SandboxFixture) -> Unit>> = listOf(
            "endpoint" to { it.server = it.server.copy(endpointUri = "https://other.test/mcp"); it.servers.value = listOf(it.server) },
            "identity" to { it.wire.runnerId = "runner-2" },
            "code version" to { it.wire.runnerVersion = "3.1" },
            "backend" to { it.wire.backendVersion = "0.14.0" },
            "policy" to { it.wire.unenforced += "cpu"; it.wire.unenforced -= "cpu"; it.wire.wrongPolicyDigest = true },
            "probe" to { it.wire.probeProblems = listOf("network: EXITED") },
            "expired" to { it.now += 91L * 24 * 60 * 60 * 1000 },
            "not a runner" to { it.wire.isRunner = false }
        )
        for ((name, change) in changes) {
            val f = SandboxFixture()
            f.trustRunner()
            change(f)
            val outcome = f.call("run_code", python("print(1)"))
            assertTrue(name, outcome is Outcome.Error)
            assertTrue("$name: no consent is asked for a blocked run", f.gate.pendingApprovals().isEmpty())
            assertTrue("$name: nothing is sent", f.wire.commands.isEmpty())
        }
    }

    @Test
    fun `a runner whose policy digest does not match its declared limits is refused`() = runBlocking {
        val f = SandboxFixture()
        f.wire.wrongPolicyDigest = true
        val error = f.trust.inspect(f.server.id).exceptionOrNull() as IllegalStateException
        assertTrue(error.message!!.contains("بصمة السياسة"))
        // Even a descriptor that was fine elsewhere cannot be trusted for this endpoint.
        val good = SandboxFixture()
        val shown = good.trust.inspect(good.server.id).getOrThrow().first
        assertTrue(f.trust.approve(f.server.id, shown).isFailure)
        assertTrue(f.secrets.values.isEmpty())
        assertTrue(f.trust.resolve() is SandboxRunnerTrust.Check.None)
    }

    @Test
    fun `a runner that cannot enforce a required limit by the kernel is refused and the refusal names it`() = runBlocking {
        val f = SandboxFixture()
        f.wire.unenforced += "processes"
        assertTrue(f.trust.inspect(f.server.id).isFailure)
        val record = SandboxFixture()
        record.trustRunner()
        record.wire.unenforced += "tree_memory"
        val outcome = record.call("run_code", python("print(1)"))
        assertTrue(outcome.denial().contains("tree_memory"))
        assertTrue(record.wire.commands.isEmpty())
        // And the client always tells the runner which limits it insists on.
        record.wire.unenforced -= "tree_memory"
        record.trustRunner()
        record.approveAndRun("run_code", python("print(1)"))
        val required = record.wire.commands.single().getJSONArray("required_enforcement").let { a -> (0 until a.length()).map { a.getString(it) } }
        assertEquals(SandboxProtocol.REQUIRED_ENFORCEMENT.sorted(), required)
    }

    @Test
    fun `the approval is pinned and every later handshake must present the same certificate`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val record = f.trust.trustRecord(f.server.id)!!
        assertEquals("pin-from-handshake", record.tlsPin)
        assertEquals(f.wire.policyDigest(), record.policyDigest)
        assertNotNull(record.probeDigest)
        // resolve() passes the stored pin to the transport; a transport that sees a different key must fail.
        f.approveAndRun("run_code", python("print(1)"))
        assertTrue(f.wire.pinsSeen.filterNotNull().all { it == "pin-from-handshake" })
    }

    // ---- A2: transfer ----

    @Test
    fun `only the listed files leave the app and the manifest matches the bytes sent`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("src/a.py", "A = 1")
        f.write("src/b.py", "B = 2")
        assertTrue(f.approveAndRun("run_code", python("print(1)", "src/a.py")) is Outcome.Success)
        val sent = f.wire.commands.single().getJSONObject("files")
        assertEquals(setOf("src/a.py", "_aiv0_main.py"), sent.keys().asSequence().toSet())
        assertEquals("A = 1", sent.getString("src/a.py"))
    }

    @Test
    fun `sensitive files are refused before consent - names, folders, extensions and cloud credentials`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val sensitive = listOf(
            ".env", ".env.local", ".env.production", ".envrc", ".env.backup", "app/.env.test", "prod.env", ".ENV", "App/.Env.Local",
            ".npmrc", ".pypirc", ".netrc", "_netrc", ".git-credentials", ".gitconfig", ".htpasswd",
            "gradle.properties", "local.properties", "keystore.properties", "key.properties", "signing.properties",
            "secrets.properties", "secrets.json", "secrets.yaml", "secret.json", "credentials.json", "credentials.yml",
            "google-services.json", "GoogleService-Info.plist", "service-account-prod.json", "service_account.json", "client-secret.json",
            "id_rsa", "id_ed25519", "id_ecdsa_dev", "id_rsa.pub", "known_hosts", "authorized_keys",
            ".ssh/id_rsa", ".ssh/config", ".aws/credentials", ".gnupg/secring.gpg", ".azure/profile.json", ".kube/config",
            ".docker/config.json", ".gradle/gradle.properties", ".idea/dataSources.xml", "certs/server.pem", "keys/private.key",
            "release.keystore", "release.jks", "signing.p12", "bundle.pfx", "ca.crt", "server.cer", "cert.der", "vault.kdbx",
            "data/app.db", "cache.sqlite3", "store.db-wal", "backup.db-shm", "terraform.tfvars", "prod.tfstate", ".pgpass", "my.cnf",
            "wallet.dat", "identities.keychain", "app.mobileprovision", "secret.ppk", "key.psafe3", "public.asc", "private.asc"
        )
        sensitive.forEach { f.write(it, "x") }
        for (path in sensitive) {
            val sentBefore = f.wire.commands.size
            val outcome = f.call("run_code", python("print(1)", path))
            assertTrue("$path should be refused, got ${outcome.error().take(80)}", outcome is Outcome.Error && f.wire.commands.size == sentBefore)
        }
        assertTrue(f.gate.pendingApprovals().joinToString { it.prompt.lineSequence().first { l -> l.startsWith("• ") } }, f.gate.pendingApprovals().isEmpty())
        assertTrue(f.wire.commands.isEmpty())
        // Refusals never echo file content.
        assertFalse(f.auditLines.any { "x x" in it })
    }

    @Test
    fun `unicode path tricks cannot hide a sensitive name`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val tricks = mapOf(
            "．ｅｎｖ" to ".env", ".ｅｎｖ.local" to ".env.local", ".ENVRC" to ".envrc", "ＩＤ_ＲＳＡ" to "id_rsa",
            ".env\u200B" to ".env", "a\u202Eenv." to "a.", "dir\u2066/.env" to "dir/.env", "gradle．properties" to "gradle.properties",
            "sub∕.npmrc" to "sub/.npmrc", ".ssh／config" to ".ssh/config", "secrets。json" to "secrets.json"
        )
        for (raw in tricks.keys) {
            f.write(raw, "x")
            assertTrue("$raw must be refused", f.call("run_code", python("print(1)", raw)) is Outcome.Error)
        }
        assertTrue(f.wire.commands.isEmpty())
    }

    @Test
    fun `secret-looking content, traversal, binaries, links and oversize files are refused before consent`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("aws.txt", "key = AKIAABCDEFGHIJKLMNOP")
        f.write("gh.txt", "token: ghp_abcdefghijklmnopqrstuvwxyz0123456789")
        f.write("pk.txt", "-----BEGIN RSA PRIVATE KEY-----\nMIIE\n-----END RSA PRIVATE KEY-----")
        f.write("jwt.txt", "auth eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.abcdefghijklmnop")
        f.write("pw.txt", "password = \"hunter2hunter2\"")
        f.write("big.txt", "x".repeat(SandboxTransferPolicy.MAX_FILE_BYTES + 1))
        f.write("bin.dat", "a\u0000b")
        f.write("ok.py", "print(1)")
        f.storage.symlinks["link.py"] = "ok.py"           // a link to another in-project file
        f.storage.outsideLinks += "escape.py"             // a link leaving the project
        f.storage.hardLinks += "ok.py"                    // the same bytes under two names
        val refused = listOf("aws.txt", "gh.txt", "pk.txt", "jwt.txt", "pw.txt", "big.txt", "bin.dat", "link.py", "escape.py", "ok.py",
            "../x", "/etc/passwd", "a//b", "a/./b", "missing.py", "a/", "a\\b", " ", ".env/../ok.py")
        for (path in refused) {
            val outcome = f.call("run_code", python("print(1)", path))
            assertTrue("$path must be refused", outcome is Outcome.Error)
        }
        assertTrue(f.gate.pendingApprovals().joinToString { it.prompt.lineSequence().first { l -> l.startsWith("• ") } }, f.gate.pendingApprovals().isEmpty())
        assertTrue(f.wire.commands.isEmpty())
        // The total-size ceiling is enforced across files, not per file only.
        val g = SandboxFixture()
        g.trustRunner()
        repeat(5) { g.write("f$it.txt", "x".repeat(900 * 1024)) }
        assertTrue(g.call("run_code", python("print(1)", *(0 until 5).map { "f$it.txt" }.toTypedArray())) is Outcome.Error)
        assertTrue(g.wire.commands.isEmpty())
    }

    @Test
    fun `run_tests without an explicit file list is refused instead of copying the project`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("test_a.py", "x")
        assertTrue(f.call("run_tests", mapOf("input_files" to emptyList<String>())).denial().contains("input_files"))
    }

    // ---- A6: approval binding ----

    @Test
    fun `the prompt names the destination, the runner, every file with its hash and the code`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("a.py", "A = 1")
        f.call("run_code", python("print('hello')", "a.py"))
        val prompt = f.gate.pendingApprovals().single().prompt
        listOf("https://runner.test/mcp", "a.py", SandboxTransferPolicy.sha256("A = 1"), "print('hello')", "runner-1", "3.0", "bubblewrap",
            "netns", "rlimit_as", "cgroup-v2:pids.max", "بصمة القائمة").forEach { assertTrue(it, prompt.contains(it)) }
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
    fun `an approval cannot move to another workspace, project, principal or tool`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("a.py", "A = 1")
        val arguments = python("print(1)", "a.py")
        f.call("run_code", arguments, executionId = "e1", toolCallId = "call-1")
        val approval = f.gate.pendingApprovals().single()
        assertTrue(approval.isScopeBound)
        assertEquals("call-1", approval.toolCallId)
        assertNotNull(approval.runId)
        f.gate.approve(approval.approvalId, "user")

        val moves: List<Pair<String, suspend (String) -> Outcome<com.example.domain.core.tools.ToolOutput, com.example.domain.core.tools.ToolFailure>>> = listOf(
            "workspace" to { token: String -> f.call("run_code", arguments, "e1", token, workspaceId = "other-ws", toolCallId = "call-1") },
            "project" to { token -> f.call("run_code", arguments, "e1", token, projectId = 2L, toolCallId = "call-1") },
            "principal" to { token -> f.call("run_code", arguments, "e1", token, principalId = "other-agent", toolCallId = "call-1") },
            "tool call" to { token -> f.call("run_code", arguments, "e1", token, toolCallId = "call-2") },
            "execution" to { token -> f.call("run_code", arguments, "e9", token, toolCallId = "call-1") },
            "tool" to { token -> f.call("run_tests", mapOf("input_files" to listOf("a.py")), "e1", token, toolCallId = "call-1") }
        )
        for ((name, move) in moves) {
            val outcome = move(approval.approvalId)
            assertTrue("$name: ${outcome.error()}", outcome is Outcome.Error && !outcome.error().startsWith("SUCCESS"))
        }
        assertTrue(f.wire.commands.isEmpty())
        // The token is still unused and still works for exactly its own scope.
        assertTrue(f.call("run_code", arguments, "e1", approval.approvalId, toolCallId = "call-1") is Outcome.Success)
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
    fun `the approval lifecycle is audited`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.approveAndRun("run_code", python("print(1)"))
        val actions = f.auditLines.filter { it.startsWith("APPROVAL_") }.map { it.substringBefore(' ') }
        assertEquals(listOf("APPROVAL_REQUESTED", "APPROVAL_APPROVED", "APPROVAL_CONSUMED"), actions)
        assertTrue(f.auditLines.none { "print(1)" in it })
    }

    // ---- A6: waiting for the decision inside the tool call ----

    private fun governedTool(f: SandboxFixture, name: String) = GovernedCodingToolAdapter(
        toolchain = f.toolchain, governedToolName = name, workspaceIdProvider = { "ws" }, projectIdProvider = { 1L },
        fallbackPrincipalId = { "agent" }, approvalTokenProvider = null
    )

    /** A tool call that waits for the user inside itself; [raised] receives the approval id it requested. */
    private fun kotlinx.coroutines.CoroutineScope.waitingCall(
        tool: GovernedCodingToolAdapter, executionId: String, callId: String, arguments: Map<String, Any?>,
        raised: CompletableDeferred<String>, resolved: CompletableDeferred<String> = CompletableDeferred()
    ) = async {
        withContext(com.example.application.governed.ApprovalWaitContext({ id, _ -> raised.complete(id) }, { _, d -> resolved.complete(d.name) })) {
            withContext(com.example.domain.core.execution.ExecutionScope(executionId, "ws", 1L)) {
                tool.execute(com.example.domain.core.tools.ToolInput(tool.declaration.name, arguments, executionId, toolCallId = callId))
            }
        }
    }

    @Test
    fun `a governed tool call waits for the decision, then runs under the same approval without replaying the model`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("a.py", "A = 1")
        val tool = governedTool(f, "run_code")
        val raised = CompletableDeferred<String>()
        val resolved = CompletableDeferred<String>()
        val call = waitingCall(tool, "exec-wait", "call-wait", python("print(1)", "a.py"), raised, resolved)
        val approvalId = withTimeout(5_000) { raised.await() }
        assertFalse("the call must still be suspended", call.isCompleted)
        val request = f.gate.pendingApprovals().single()
        assertEquals(approvalId, request.approvalId)
        assertEquals("call-wait", request.toolCallId)
        assertEquals("ws", request.workspaceId)
        assertEquals(1L, request.projectId)
        assertEquals("agent", request.principalId)
        assertNotNull(request.runId)
        assertEquals("runner-1", request.runnerId)
        assertNotNull(request.manifestDigest)
        f.gate.approve(approvalId, "user")
        val result = withTimeout(5_000) { call.await() }
        assertTrue(result.error(), result is Outcome.Success<*>)
        assertEquals("APPROVED", withTimeout(5_000) { resolved.await() })
        assertEquals(request.runId, f.wire.commands.single().getString("run_id"))
        assertEquals(1, f.wire.commands.size)
        // The token is spent: nothing of this scope can run again.
        assertTrue(f.gate.findApprovedToken("exec-wait", "run_code") == null)
        val actions = f.auditLines.filter { it.startsWith("APPROVAL_") }.map { it.substringBefore(' ') }
        assertEquals(listOf("APPROVAL_REQUESTED", "APPROVAL_APPROVED", "APPROVAL_CONSUMED"), actions)
    }

    @Test
    fun `rejecting while the call waits refuses it with the reason and nothing runs`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val tool = governedTool(f, "run_code")
        val raised = CompletableDeferred<String>()
        val resolved = CompletableDeferred<String>()
        val call = waitingCall(tool, "exec-r", "c", python("print(1)"), raised, resolved)
        val id = withTimeout(5_000) { raised.await() }
        f.gate.reject(id, "user")
        assertTrue(withTimeout(5_000) { call.await() }.denial().contains("HUMAN_APPROVAL_REJECTED"))
        assertEquals("REJECTED", withTimeout(5_000) { resolved.await() })
        assertTrue(f.wire.commands.isEmpty())
    }

    @Test
    fun `an approval that expires while the call waits ends the call and nothing runs`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val tool = governedTool(f, "run_code")
        val raised = CompletableDeferred<String>()
        val resolved = CompletableDeferred<String>()
        val call = waitingCall(tool, "exec-x", "c2", python("print(1)"), raised, resolved)
        val id = withTimeout(5_000) { raised.await() }
        f.now += 11L * 60 * 1000
        assertTrue(withTimeout(5_000) { call.await() }.denial().contains("HUMAN_APPROVAL_EXPIRED"))
        assertEquals("EXPIRED", withTimeout(5_000) { resolved.await() })
        assertEquals(com.example.domain.core.security.governance.ApprovalResolution.EXPIRED, f.gate.find(id)!!.resolution)
        assertTrue(f.wire.commands.isEmpty())
    }

    @Test
    fun `cancelling the execution while it waits rejects the pending request`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        val tool = governedTool(f, "run_code")
        val raised = CompletableDeferred<String>()
        val call = waitingCall(tool, "exec-c", "c3", python("print(1)"), raised)
        val id = withTimeout(5_000) { raised.await() }
        call.cancel()
        withTimeout(5_000) { while (f.gate.find(id)!!.resolution == com.example.domain.core.security.governance.ApprovalResolution.PENDING) delay(10) }
        val request = f.gate.find(id)!!
        assertEquals(com.example.domain.core.security.governance.ApprovalResolution.REJECTED, request.resolution)
        assertEquals("system:execution-cancelled", request.resolvedBy)
        assertTrue(f.wire.commands.isEmpty())
    }

    // ---- terminal: the same gate as the agent, per-run files ----

    @Test
    fun `a typed command asks for consent and every run carries exactly its own files`() = runBlocking {
        val f = SandboxFixture()
        f.trustRunner()
        f.write("a.py", "A = 1")
        val terminal = SandboxTerminalService(f.toolchain, f.gate, { "ws" to 1L }, { "user" }, f.runner, f.runner::closeSession)
        repeat(2) { round ->
            val step = terminal.prepare(if (round == 0) "ls" else "cat a.py", listOf("a.py"))
            val pending = (step as SandboxTerminalService.Step.NeedsApproval).pending
            assertTrue(pending.prompt.contains(if (round == 0) "ls" else "cat a.py"))
            assertNotNull(pending.runId)
            assertEquals("42\n[exit code 0, 0.01s]", terminal.confirm(pending))
        }
        // Each run uploads its files: nothing is carried over between commands of one terminal.
        assertNotNull(f.wire.commands[0].opt("files"))
        assertNotNull(f.wire.commands[1].opt("files"))
        assertEquals(setOf("a.py"), f.wire.commands[1].getJSONObject("files").keys().asSequence().toSet())
        org.junit.Assert.assertNotEquals(f.wire.commands[0].getString("run_id"), f.wire.commands[1].getString("run_id"))
    }

    @Test
    fun `without a trusted runner the fallback refuses and the refusal is audited`() = runBlocking {
        val f = SandboxFixture()
        val outcome = f.approveAndRun("run_code", python("print(1)"))
        assertTrue(outcome.denial().contains("SANDBOX"))
        val request = IsolatedExecutionRunnerPort.RunnerRequest(
            IsolatedExecutionRunnerPort.RunKind.RUN, "ws", 1L, "", "e1", emptyList(), "", "python", 30_000L, "agent", code = "print(1)"
        )
        assertTrue(f.runner.submit(request) is IsolatedExecutionRunnerPort.RunnerSubmission.Refused)
        assertTrue(f.auditLines.isNotEmpty())
    }

}
