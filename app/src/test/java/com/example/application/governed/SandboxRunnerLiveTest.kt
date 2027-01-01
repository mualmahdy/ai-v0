package com.example.application.governed

import com.example.domain.core.security.sandbox.SandboxProtocol
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunKind
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerEvent
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerRequest
import com.example.infrastructure.mcp.McpHttpReply
import com.example.infrastructure.mcp.McpSession
import com.example.infrastructure.mcp.McpTransport
import com.example.infrastructure.mcp.OkHttpMcpTransport
import com.example.infrastructure.network.EgressControl
import com.example.infrastructure.network.TlsPinning
import com.example.infrastructure.tools.RunnerConnection
import com.example.infrastructure.tools.SandboxPlanBuilder
import com.example.infrastructure.tools.SandboxRunSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.FileInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.util.concurrent.TimeUnit

/**
 * The app's real client chain against REAL tools/sandbox-runner processes (bubblewrap, cgroup v2,
 * seccomp), including TLS with SPKI pinning. Every test is SKIPPED unless its runner is configured
 * through the environment; the CI job fails when a live test is skipped, so "not configured" can
 * never pass as green.
 *
 *  AIV0_LIVE_RUNNER_URL / AIV0_LIVE_RUNNER_TOKEN                 plain runner (loopback)
 *  AIV0_LIVE_TLS_URL / AIV0_LIVE_TLS_PIN                           TLS runner and its SPKI pin (sha256/…)
 *  AIV0_LIVE_TLS_TRUSTSTORE / AIV0_LIVE_TLS_TRUSTSTORE_PASSWORD   PKCS12 holding the test CA
 *  AIV0_LIVE_TLS_OTHER_KEY_URL                                     same CA, another server key
 *  AIV0_LIVE_TLS_UNTRUSTED_URL                                     certificate from a CA the client does not trust
 */
class SandboxRunnerLiveTest {

    private val url = System.getenv("AIV0_LIVE_RUNNER_URL")
    private val token = System.getenv("AIV0_LIVE_RUNNER_TOKEN")
    private val tlsUrl = System.getenv("AIV0_LIVE_TLS_URL")
    private val tlsPin = System.getenv("AIV0_LIVE_TLS_PIN")
    private val tlsOtherKeyUrl = System.getenv("AIV0_LIVE_TLS_OTHER_KEY_URL")
    private val tlsUntrustedUrl = System.getenv("AIV0_LIVE_TLS_UNTRUSTED_URL")

    private fun plainRunner() = url != null && token != null
    private fun tlsRunner() = plainRunner() && tlsUrl != null && tlsPin != null && trustStore() != null

    private fun trustStore(): KeyStore? = System.getenv("AIV0_LIVE_TLS_TRUSTSTORE")?.let { path ->
        KeyStore.getInstance("PKCS12").apply {
            FileInputStream(path).use { load(it, (System.getenv("AIV0_LIVE_TLS_TRUSTSTORE_PASSWORD") ?: "changeit").toCharArray()) }
        }
    }

    /** A real OkHttp connection to [endpoint]; with a pin and/or a trust store when given. */
    private fun connection(endpoint: String, pin: String? = null, store: KeyStore? = null): RunnerConnection {
        val builder = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(80, TimeUnit.SECONDS)
        val recorder = TlsPinning.apply(builder, endpoint, pin, store)
        return RunnerConnection(McpSession(endpoint, OkHttpMcpTransport(endpoint, builder.build(), EgressControl())) { token }) {
            recorder.lastLeafPin.get()
        }
    }

    private fun fixture(endpoint: String, store: KeyStore? = null) = SandboxFixture(
        connect = { server, pin -> connection(server.endpointUri, pin, store) }
    ).also { it.server = it.server.copy(endpointUri = endpoint) }

    private fun JSONObject.states(): Map<String, String> =
        optJSONObject("evidence")?.let { e -> e.keys().asSequence().associateWith { k -> e.optJSONObject(k)?.optString("state").orEmpty() } }
            ?: emptyMap()

    /** One real session, closed afterwards. */
    private suspend fun <T> withSession(endpoint: String, pin: String? = null, store: KeyStore? = null, block: suspend McpSession.() -> T): T {
        val session = connection(endpoint, pin, store).session
        return try { session.block() } finally { session.close() }
    }

    private fun request(f: SandboxFixture, command: String, timeoutMs: Long = 30_000L) = RunnerRequest(
        runKind = RunKind.RUN, workspaceId = "ws", projectId = 1L, taskId = "", executionId = "e",
        inputFiles = emptyList(), entryFile = "", environmentSpec = "sh", timeoutMs = timeoutMs, requestedBy = "agent",
        command = command, requiredEnforcement = SandboxProtocol.REQUIRED_ENFORCEMENT.toList()
    )

    /** Submits through the adapter exactly as the tool chain does: the plan's binding, run id and runner. */
    private suspend fun submit(f: SandboxFixture, command: String, timeoutMs: Long = 30_000L): Pair<String, IsolatedExecutionRunnerPort.RunnerSubmission> {
        val base = request(f, command, timeoutMs)
        val prepared = f.planner.prepare(SandboxRunSpec.of(base), 1L) as SandboxPlanBuilder.Preparation.Ready
        val plan = prepared.prepared.plan
        val submission = f.runner.submit(
            base.copy(approvedBinding = plan.binding, runId = plan.runId, runnerId = plan.runnerId, runnerPolicyDigest = plan.runnerPolicyDigest)
        )
        return plan.runId to submission
    }

    private suspend fun awaitTerminal(f: SandboxFixture, runId: String, limitMs: Long = 60_000L): RunnerEvent =
        withTimeout(limitMs) { f.runner.events(runId).first { it is RunnerEvent.Completed || it is RunnerEvent.Failed || it is RunnerEvent.TimedOut || it is RunnerEvent.Cancelled } }

    private suspend fun assertRefused(block: suspend () -> Unit) {
        try {
            block()
            fail("the connection was accepted")
        } catch (e: Exception) {
            assertTrue("unexpected failure: ${e::class.simpleName} ${e.message?.take(120)}",
                e is IOException || e.cause is IOException || e is IllegalStateException)
        }
    }

    // ---- identity, policy, isolation ---------------------------------------------------------------

    @Test
    fun `runner identity and policy are discovered, the digest is recomputed and the probe passes`() = runBlocking {
        assumeTrue("no live runner configured", plainRunner())
        val f = fixture(url!!)
        val (runner, probe) = f.trust.inspect(f.server.id).getOrThrow()
        assertEquals(2, runner.protocol)
        assertTrue(runner.runnerId.isNotBlank())
        assertEquals("bubblewrap", runner.backendName)
        assertTrue("probe problems: ${probe.problems}", probe.problems.isEmpty())
        assertEquals(runner.policyDigest, runner.computedPolicyDigest())
        assertTrue("unenforced: ${runner.unenforced()}", runner.unenforced().isEmpty())
        assertEquals(SandboxProtocol.REQUIRED_ENFORCEMENT.sorted(), runner.enforcement.keys.filter { it in SandboxProtocol.REQUIRED_ENFORCEMENT }.sorted())
    }

    @Test
    fun `an untrusted runner never receives a command`() = runBlocking {
        assumeTrue("no live runner configured", plainRunner())
        val f = fixture(url!!)
        f.write("a.py", "A = 1")
        val outcome = f.call("run_code", mapOf("language" to "python", "code" to "print(1)", "input_files" to listOf("a.py")))
        assertTrue(outcome.denial().contains("SANDBOX"))
        assertTrue(f.auditLines.isNotEmpty())
    }

    @Test
    fun `a command runs, its state is followed, outputs come back and every limit carries evidence`() = runBlocking {
        assumeTrue("no live runner configured", plainRunner())
        val f = fixture(url!!)
        f.trustRunner()
        val (runId, submission) = submit(f, "echo hello > out.txt; echo CANARY-\$((6*7))")
        assertTrue("submission refused: $submission", submission is IsolatedExecutionRunnerPort.RunnerSubmission.Accepted)
        val terminal = awaitTerminal(f, runId)
        assertTrue("terminal event: $terminal", terminal is RunnerEvent.Completed)
        val result = withSession(url!!) { runStatus(runId) }.getJSONObject("result")
        assertEquals("COMPLETED", withSession(url!!) { runStatus(runId) }.getString("state"))
        assertTrue(result.getString("text").contains("CANARY-42"))
        assertTrue(result.getJSONArray("outputs").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("path") } }.contains("out.txt"))
        assertEquals(0, result.getInt("leftoverProcesses"))
        val states = result.states()
        for (key in SandboxProtocol.REQUIRED_ENFORCEMENT) {
            assertTrue("$key has no evidence", key in states)
            if (key != "wall_clock") assertEquals("$key is ${states[key]}", "verified", states[key])
        }
        assertEquals("configured", states["wall_clock"])   // armed; not exercised by a run that finished in time
        assertTrue("cpu evidence must be the tree quota, not a per-process rlimit", result.getJSONObject("evidence").getJSONObject("cpu").getString("mechanism").startsWith("cgroup-v2:cpu.max"))
        assertTrue(result.getJSONObject("counters").getLong("cpuUsageUsec") >= 0)
    }

    @Test
    fun `cancel is confirmed only after the process tree is dead`() = runBlocking {
        assumeTrue("no live runner configured", plainRunner())
        val f = fixture(url!!)
        f.trustRunner()
        val (runId, submission) = submit(f, "sleep 60 & sleep 60", timeoutMs = 70_000L)
        assertTrue("submission refused: $submission", submission is IsolatedExecutionRunnerPort.RunnerSubmission.Accepted)
        // The run is sent once; the cancel targets exactly this run id while the runner is executing it.
        withTimeout(20_000L) { f.runner.events(runId).first { it is RunnerEvent.StatusUpdate && it.phase == "SUBMITTED" } }
        Thread.sleep(1_500L)   // let the runner's process tree start
        val started = System.currentTimeMillis()
        assertTrue(f.runner.cancel(runId))
        val terminal = awaitTerminal(f, runId, 20_000L)
        assertTrue("terminal event: $terminal", terminal is RunnerEvent.Cancelled)
        assertTrue("cancellation took too long", System.currentTimeMillis() - started < 15_000L)
        val result = withSession(url!!) { runStatus(runId) }.getJSONObject("result")
        assertEquals("CANCELLED", result.getString("reason"))
        assertEquals(0, result.getInt("leftoverProcesses"))
        assertEquals("verified", result.states()["wall_clock"])
        assertFalse(f.runner.cancel(runId))   // idempotent: nothing left to cancel
    }

    @Test
    fun `a dropped connection resumes from the runner's record and the command is never re-sent`() = runBlocking {
        assumeTrue("no live runner configured", plainRunner())
        val runId = "run-drop-" + System.nanoTime()
        var calls = 0
        val dropping = object : McpTransport {
            override suspend fun send(method: String, body: String?, headers: Map<String, String>): McpHttpReply =
                withContext(Dispatchers.IO) {
                    val c = URL(url).openConnection() as HttpURLConnection
                    c.requestMethod = method
                    headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
                    c.setRequestProperty("Authorization", "Bearer $token")
                    c.setRequestProperty("Content-Type", "application/json")
                    if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toByteArray()) } }
                    val text = if (c.responseCode in 200..299) c.inputStream.bufferedReader().readText() else ""
                    if (method.equals("tools/call", true)) {
                        calls += 1
                        throw IOException("connection dropped after the server received the call")
                    }
                    McpHttpReply(c.responseCode, text, c.getHeaderField("Mcp-Session-Id"))
                }
        }
        val session = McpSession(url!!, dropping) { token }
        try {
            session.callToolOnce("run_command", JSONObject().put("command", "sleep 1; echo DONE-ONCE").put("run_id", runId))
            fail("the call should have failed on the dropped connection")
        } catch (e: IOException) {
            // expected: the reply never arrived
        }
        assertEquals(1, calls)
        val record = withSession(url!!) { runStatus(runId) }
        assertEquals("COMPLETED", record.getString("state"))
        assertTrue(record.getJSONObject("result").getString("text").contains("DONE-ONCE"))
        // The same run id is never executed twice: the runner answers -32000.
        val again = withSession(url!!) { callToolOnce("run_command", JSONObject().put("command", "echo AGAIN").put("run_id", runId)) }
        assertTrue(again.text, again.text.contains("-32000") && !again.text.contains("AGAIN\n"))
    }

    // ---- TLS and SPKI pinning ----------------------------------------------------------------------

    @Test
    fun `TLS with the approved SPKI pin connects and any other key or an untrusted certificate is refused`() = runBlocking {
        assumeTrue("no TLS runner configured", tlsRunner())
        val store = trustStore()
        assertTrue("pin must be an SPKI sha256 pin", tlsPin!!.startsWith("sha256/") && tlsPin.length > 20)
        // The approved key: platform validation against the test CA PLUS the pin.
        val good = connection(tlsUrl!!, tlsPin, store)
        val described = try { good.session.describeRunner() } finally { good.session.close() }
        assertTrue(described.getString("runnerId").isNotBlank())
        assertEquals(tlsPin, good.observedPin())   // the key the handshake presented is the approved one
        // A wrong pin for the same endpoint: refused before any request is sent.
        assertRefused { withSession(tlsUrl, "sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=", store) { describeRunner() } }
        // The same CA issued another key: the approved pin does not match it.
        if (tlsOtherKeyUrl != null) {
            assertRefused { withSession(tlsOtherKeyUrl, tlsPin, store) { describeRunner() } }
        }
        // A certificate from a CA the client does not trust: refused even with the right pin format.
        if (tlsUntrustedUrl != null) {
            assertRefused { withSession(tlsUntrustedUrl, tlsPin, store) { describeRunner() } }
            assertRefused { withSession(tlsUntrustedUrl, null, store) { describeRunner() } }
        }
    }

    @Test
    fun `approving a TLS runner records its SPKI pin and a later handshake with another key is rejected`() = runBlocking {
        assumeTrue("no TLS runner or second key configured", tlsRunner() && tlsOtherKeyUrl != null)
        val store = trustStore()
        val f = fixture(tlsUrl!!, store)
        f.trustRunner()
        val record = checkNotNull(f.trust.trustRecord(f.server.id)) { "no trust record after approval" }
        assertEquals(tlsPin, record.tlsPin)
        assertTrue(f.trust.resolve() is com.example.infrastructure.tools.SandboxRunnerTrust.Check.Verified)
        // The same trusted record now reaches an endpoint that presents ANOTHER key signed by the same CA.
        // Only the SPKI pin can tell them apart: the endpoint, the CA and the runner's policy are identical.
        val alias = com.example.infrastructure.tools.SandboxRunnerTrust.alias(f.server.id)
        val stored = JSONObject(f.secrets.values[alias]!!).put("endpoint", tlsOtherKeyUrl)
        f.secrets.values[alias] = stored.toString()
        val check = f.trust.resolve()
        assertTrue("a different key was accepted: $check", check is com.example.infrastructure.tools.SandboxRunnerTrust.Check.Rejected)
        // And the other key is never approved by mistake: approving it records ITS pin, which differs.
        val other = SandboxFixture(connect = { server, pin -> connection(server.endpointUri, pin, store) })
        other.server = other.server.copy(id = "mcp_other", endpointUri = tlsOtherKeyUrl)
        other.trustRunner()
        val otherRecord = other.trust.trustRecord("mcp_other")!!
        assertNotEquals(record.tlsPin, otherRecord.tlsPin)
    }

}
