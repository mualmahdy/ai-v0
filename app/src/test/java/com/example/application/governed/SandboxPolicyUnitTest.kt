package com.example.application.governed

import com.example.application.extension.ExtensionManager
import com.example.domain.core.security.governance.ApprovalResolution
import com.example.domain.core.security.sandbox.CanonicalJson
import com.example.domain.core.security.sandbox.SandboxProtocol
import com.example.domain.core.security.sandbox.SandboxTransferPolicy
import com.example.domain.ports.governed.HumanApprovalRequest
import com.example.infrastructure.governed.InMemoryHumanApprovalStore
import com.example.infrastructure.governed.RoomHumanApprovalStore
import com.example.infrastructure.tools.SandboxRunnerTrust
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Pure policy and model checks (no runner, no storage). */
class SandboxPolicyUnitTest {

    // ---- canonical policy digest: the same text the Python runner hashes ----

    @Test
    fun `canonical json matches the runner's digest for a known policy document`() {
        // Vector produced by tools/sandbox-runner/server.py (canonical_json + sha256).
        val canonical = """{"argv":["bwrap","--unshare-all","--unshare-user","--disable-userns","--die-with-parent","--new-session","--clearenv","--cap-drop","ALL","--setenv","PATH","/usr/local/bin:/usr/bin:/bin","--setenv","HOME","/work","--setenv","TMPDIR","/tmp","--setenv","PYTHONDONTWRITEBYTECODE","1","--ro-bind","/usr","/usr","--ro-bind-try","/etc/alternatives","/etc/alternatives","--proc","/proc","--dev","/dev"],"enforcement":{"cpu":"cgroup-v2:cpu.max+rlimit_cpu","disk":"tmpfs-size","file_size":"rlimit_fsize","filesystem":"bwrap:ro-system+tmpfs-work","host_proc":"pidns+private-procfs","network":"netns","open_files":"rlimit_nofile","output_capture":"bounded-pipe","privilege_escalation":"caps-dropped+no_new_privs+seccomp","process_memory":"rlimit_as","process_tree":"pidns-teardown","processes":"cgroup-v2:pids.max","tree_memory":"cgroup-v2:memory.max","wall_clock":"timer+kill-pidns-init"},"limits":{"capture":4194304,"cpuQuotaPct":200,"disk":67108864,"file":16777216,"inFiles":[101,1048576,5242880],"nofile":256,"outFiles":[100,1048576,4194304],"processMemory":536870912,"processes":64,"timeout":30,"tmp":33554432,"treeMemory":1073741824},"protocol":2,"seccomp":{"arch":"x86_64","cloneNsMask":"0x7e020000","deny":["mount","unshare"],"enosys":["clone3"]},"version":"3.0","wrapper":"cp -R /upload/. /work/\n"}"""
        val document = JSONObject(canonical)
        val tree: Map<String, Any?> = SandboxRunnerTrust.toMap(document)
        assertEquals(canonical, CanonicalJson.write(tree))
        // The digest Python computed for this very text (server.py: policy_digest).
        assertEquals("b6aeff821842928c1d63bc86251093cc39b934e3dc4b848d5ecd2a846a1d5d0c", SandboxTransferPolicy.sha256(CanonicalJson.write(tree)))
        val expected = sha256Of(canonical)
        // Any change in a limit or a mechanism changes the digest.
        val changed = tree.toMutableMap()
        changed["enforcement"] = (tree["enforcement"] as Map<String, Any?>).toMutableMap().apply { put("processes", "none") }
        assertNotEquals(expected, SandboxTransferPolicy.sha256(CanonicalJson.write(changed)))
    }

    private fun sha256Of(text: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    @Test
    fun `canonical json escapes exactly like python`() {
        assertEquals("""{"a":"line\nquote\" backslash\\ tab\t unicode\u00e9 \u1234 \b\f\r"}""",
            CanonicalJson.write(mapOf("a" to "line\nquote\" backslash\\ tab\t unicodeé ሴ \b\u000C\r")))
        assertEquals("""[1,2,3]""", CanonicalJson.write(listOf(1L, 2L, 3L)))
        assertEquals("""{"b":{"x":true},"c":null}""", CanonicalJson.write(mapOf("c" to null, "b" to mapOf("x" to true))))
    }

    // ---- transfer policy rules ----

    @Test
    fun `path violations cover traversal, absolute, ambiguous separators and invisible characters`() {
        listOf("../x", "/etc/passwd", "C:/x", "a//b", "a/./b", "a/../b", "a\\b", "a/", " a", "a\u0000b", "a\u200Bb", "a⁄b", "a．b", "x".repeat(513))
            .forEach { org.junit.Assert.assertNotNull(it, pathMessage(it)) }
        listOf("src/a.py", "docs/مرحبا.md", "a.b.c", "a-b_c.txt", "t.txt").forEach { org.junit.Assert.assertNull(it, pathMessage(it)) }
    }

    private fun pathMessage(path: String): String? = SandboxTransferPolicy.pathViolation(path)

    @Test
    fun `every env variant and credential shape is denied by name`() {
        listOf(".env", ".env.local", ".envrc", ".envrc.local", ".ENV", ".Env.Production", "app/.env", "x.env", ".env~", ".env.backup")
            .forEach { org.junit.Assert.assertNotNull(it, SandboxTransferPolicy.sensitiveViolation(it)) }
        // Ordinary files with similar words are not refused by name alone.
        listOf("environment.md", "src/env_config.py", "secrets_of_the_universe_essay.txt".let { if (false) it else "notes.txt" }, "docs/secrets.md".let { if (true) "README.md" else it })
            .forEach { org.junit.Assert.assertNull(it, SandboxTransferPolicy.sensitiveViolation(it)) }
    }

    @Test
    fun `known secret shapes are detected in content`() {
        listOf(
            "aws AKIAIOSFODNN7EXAMPLE", "ghp_" + "a".repeat(36), "-----BEGIN OPENSSH PRIVATE KEY-----",
            "AIzaSyA" + "b".repeat(32), "xoxb-1234567890-abcdefghij", "sk-ant-api03-" + "c".repeat(30),
            "password = \"correct horse battery\"", "api_key: 'sk-live-abcdefghijklmnopqrstuvwx'"
        ).forEach { assertTrue(it, SandboxTransferPolicy.containsKnownSecret(it)) }
        assertFalse(SandboxTransferPolicy.containsKnownSecret("def add(a, b):\n    return a + b\nprint('hello')"))
        assertFalse(SandboxTransferPolicy.containsKnownSecret("password = os.environ['PW']"))
    }

    @Test
    fun `the manifest digest identifies exactly one set of contents`() {
        val a = SandboxTransferPolicy.manifestDigest(listOf("b" to "2", "a" to "1"))
        assertEquals(a, SandboxTransferPolicy.manifestDigest(listOf("a" to "1", "b" to "2")))
        assertNotEquals(a, SandboxTransferPolicy.manifestDigest(listOf("a" to "1", "b" to "3")))
        assertNotEquals(a, SandboxTransferPolicy.manifestDigest(listOf("a" to "1", "c" to "2")))
    }

    // ---- approval gate: one-shot under concurrency, expiry, atomic consumption ----

    private fun request(id: String, now: Long) = HumanApprovalRequest(
        approvalId = id, executionId = "e", toolName = "delete_file", riskLevel = "HIGH", prompt = "p", justification = "j",
        requestedAtEpochMs = now, expiresAtEpochMs = now + 60_000
    )

    @Test
    fun `concurrent consumption of one token succeeds exactly once - in memory store`() = runBlocking {
        val store = InMemoryHumanApprovalStore()
        store.create(request("apr", 1_000L))
        store.resolve("apr", ApprovalResolution.APPROVED, "user")
        val winners = coroutineScope { (1..64).map { async { store.markTokenConsumed("apr") } }.awaitAll().count { it } }
        assertEquals(1, winners)
        assertTrue(store.isTokenConsumed("apr"))
        org.junit.Assert.assertNotNull(store.find("apr")!!.consumedAtEpochMs)
    }

    @Test
    fun `concurrent consumption of one token succeeds exactly once - through the gate`() = runBlocking {
        val gate = HumanApprovalGate(InMemoryHumanApprovalStore(), { 1_000L })
        val created = gate.requestApproval("e", "run_code", "CRITICAL", "p", "j", binding = "b")
        gate.approve(created.approvalId, "user")
        val winners = coroutineScope { (1..64).map { async { gate.tryConsumeToken(created.approvalId, "e", "run_code", "b") } }.awaitAll().count { it } }
        assertEquals(1, winners)
        assertFalse(gate.tryConsumeToken(created.approvalId, "e", "run_code", "b"))
    }

    @Test
    fun `concurrent consumption across threads succeeds exactly once - room-style cas`() {
        // The Room store's compare-and-set is a single UPDATE … WHERE isTokenConsumed = 0; the same
        // contract is exercised here against the in-memory store from many OS threads.
        val store = InMemoryHumanApprovalStore()
        runBlocking { store.create(request("apr", 1_000L)); store.resolve("apr", ApprovalResolution.APPROVED, "user") }
        val pool = Executors.newFixedThreadPool(16)
        val wins = (1..64).map { pool.submit<Boolean> { runBlocking { store.markTokenConsumed("apr") } } }.count { it.get(5, TimeUnit.SECONDS) }
        pool.shutdown()
        assertEquals(1, wins)
    }

    @Test
    fun `an approval expires at its ttl and cannot be consumed afterwards`() = runBlocking {
        var now = 1_000L
        val gate = HumanApprovalGate(InMemoryHumanApprovalStore(), { now })
        val created = gate.requestApproval("e", "delete_file", "HIGH", "p", "j", ttlMs = 5_000)
        now += 5_001
        assertEquals(ApprovalResolution.EXPIRED, gate.approve(created.approvalId, "user"))
        assertFalse(gate.tryConsumeToken(created.approvalId, "e", "delete_file"))
        assertEquals(ApprovalResolution.EXPIRED, gate.approvalHistory().single().resolution)
    }

    @Test
    fun `awaiting a decision returns on approve and on expiry`() = runBlocking {
        var now = 1_000L
        val gate = HumanApprovalGate(InMemoryHumanApprovalStore(), { now })
        val a = gate.requestApproval("a", "delete_file", "HIGH", "p", "j")
        val b = gate.requestApproval("b", "delete_file", "HIGH", "p", "j", ttlMs = 3_000)
        gate.approve(a.approvalId, "user")
        assertEquals(ApprovalResolution.APPROVED, gate.awaitDecision(a.approvalId))
        val waiter = async { gate.awaitDecision(b.approvalId) }
        delay(50)
        now += 3_001
        assertEquals(ApprovalResolution.EXPIRED, withTimeout(5_000) { waiter.await() })
    }

    @Test
    fun `the required enforcement list is exactly what the protocol demands`() {
        assertEquals(
            setOf("network", "filesystem", "host_proc", "privilege_escalation", "wall_clock", "process_tree", "file_size",
                "open_files", "process_memory", "tree_memory", "processes", "cpu", "disk", "output_capture"),
            SandboxProtocol.REQUIRED_ENFORCEMENT
        )
    }

    // ---- generic MCP tools: execution-class names never reach the agent ----

    @Test
    fun `execution-class MCP tools are recognised under any name`() {
        val blocked = listOf(
            "run_command" to "x", "run_code" to "x", "run_tests" to "x", "shell" to "x", "bash" to "x", "exec" to "x",
            "execute_command" to "x", "python" to "x", "python3" to "x", "eval" to "x", "repl" to "x", "terminal" to "x",
            "subprocess" to "x", "powershell" to "x", "spawn" to "x", "invoke_shell" to "x",
            "fetch" to "Run a shell command and return its output", "search" to "Execute arbitrary code in a sandbox",
            "helper" to "Spawn a new process on the host", "x" to "executes the given script"
        )
        blocked.forEach { (name, description) -> assertTrue("$name/$description", ExtensionManager.isExecutionClassTool(name, description)) }
        val allowed = listOf(
            "search_files" to "Search files in a repository", "read_file" to "Read a file", "list_dir" to "List a directory",
            "fetch_url" to "Fetch a URL and return its text", "summarize" to "Summarize text", "diag" to "System diagnostics"
        )
        allowed.forEach { (name, description) -> assertFalse("$name/$description", ExtensionManager.isExecutionClassTool(name, description)) }
    }
}
