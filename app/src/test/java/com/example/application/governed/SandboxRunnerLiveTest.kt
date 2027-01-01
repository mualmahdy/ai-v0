package com.example.application.governed

import com.example.domain.core.Outcome
import com.example.domain.core.tools.ToolOutput
import com.example.infrastructure.mcp.McpHttpReply
import com.example.infrastructure.mcp.McpTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

/**
 * The app's real chain against a REAL tools/sandbox-runner (bubblewrap).
 * SKIPPED unless AIV0_LIVE_RUNNER_URL and AIV0_LIVE_RUNNER_TOKEN are set.
 */
class SandboxRunnerLiveTest {

    private val url = System.getenv("AIV0_LIVE_RUNNER_URL")
    private val token = System.getenv("AIV0_LIVE_RUNNER_TOKEN")

    private fun http(authorization: String) = McpTransport { method, body, headers ->
        withContext(Dispatchers.IO) {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.requestMethod = method
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            connection.setRequestProperty("Authorization", "Bearer $authorization")
            connection.setRequestProperty("Content-Type", "application/json")
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = connection.responseCode
            val text = if (code in 200..299) connection.inputStream.bufferedReader().readText() else ""
            McpHttpReply(code, text, connection.getHeaderField("Mcp-Session-Id"))
        }
    }

    private fun Outcome<ToolOutput, *>.text() = when (this) {
        is Outcome.Success -> value.content
        is Outcome.Error -> "ERROR $diagnosticMessage $failure"
        else -> toString()
    }

    @Test
    fun `write, test, quarantine and apply through a real sandbox`() = runBlocking {
        assumeTrue("no live runner configured", url != null && token != null)
        val f = SandboxFixture(transport = http(token!!))
        f.server = f.server.copy(endpointUri = url!!)
        f.trustRunner()

        f.write("calc.py", "def add(a, b):\n    return a - b\n")
        f.write("test_calc.py", "import unittest, calc\nclass T(unittest.TestCase):\n    def test_add(self):\n        self.assertEqual(5, calc.add(2, 3))\n")
        f.write(".env", "SECRET=1")
        val tests = mapOf<String, Any?>("input_files" to listOf("calc.py", "test_calc.py"))

        val failing = f.approveAndRun("run_tests", tests, "e1").text()
        assertTrue(failing, failing.contains("FAILED") && failing.contains("exit"))

        val fix = python(
            "p='calc.py'\ns=open(p).read().replace('a - b','a + b')\nopen(p,'w').write(s)\n" +
                "import os, socket\nprint('env', os.path.exists('.env'))\n" +
                "try: socket.create_connection(('1.1.1.1', 80), 1); print('net OPEN')\nexcept OSError: print('net denied')",
            "calc.py"
        )
        val fixed = f.approveAndRun("run_code", fix, "e2").text()
        assertTrue(fixed, fixed.contains("env False") && fixed.contains("net denied"))
        val runId = Regex("run_id=(run_[0-9a-f-]+)").find(fixed)!!.groupValues[1]
        assertTrue((f.storage.readFile(1L, "calc.py") as Outcome.Success).value.contains("a - b"))

        f.approveAndRun("apply_run_outputs", mapOf("run_id" to runId), "e3")
        val passing = f.approveAndRun("run_tests", tests, "e4")
        assertTrue(passing.text(), passing is Outcome.Success && passing.text().contains("OK"))

        val terminal = SandboxTerminalService(f.toolchain, f.gate, { "ws" to 1L }, { "user" }, f.runner, f.runner::closeSession)
        suspend fun typed(command: String) =
            terminal.confirm((terminal.prepare(command, emptyList()) as SandboxTerminalService.Step.NeedsApproval).pending)
        // Every command is its own sandbox: a file made by one command does not exist for the next.
        typed("echo kept > note.txt")
        val read = typed("test -f note.txt && echo LEAKED || echo gone")
        assertTrue(read, read.contains("gone") && !read.contains("LEAKED"))
        val made = typed("echo from-terminal > made.txt")
        val madeId = Regex(":apply (run_[0-9a-f-]+)").find(made)!!.groupValues[1]
        typed(":apply $madeId")
        assertEquals("from-terminal\n", (f.storage.readFile(1L, "made.txt") as Outcome.Success).value)
        terminal.close()
        assertEquals(false, f.auditLines.any { "calc" in it || "kept" in it || "from-terminal" in it })
    }
}
