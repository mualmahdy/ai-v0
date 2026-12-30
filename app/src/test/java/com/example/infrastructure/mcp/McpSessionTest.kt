package com.example.infrastructure.mcp

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class McpSessionTest {

    /** Scripted server: SSE replies, session id, two tools/list pages. */
    private class FakeServer(private var expireOnce: Boolean = false) : McpTransport {
        val seen = mutableListOf<Pair<String, Map<String, String>>>()

        override suspend fun send(method: String, body: String?, headers: Map<String, String>): McpHttpReply {
            val json = JSONObject(body ?: "{}")
            val rpc = json.optString("method")
            seen += rpc to headers
            if (!json.has("id")) return McpHttpReply(202, "", null)
            if (rpc == "tools/call" && expireOnce) {
                expireOnce = false
                return McpHttpReply(404, "", null)
            }
            val result = when (rpc) {
                "initialize" -> """{"protocolVersion":"2025-03-26","serverInfo":{"name":"fake"}}"""
                "tools/list" ->
                    if (json.getJSONObject("params").has("cursor")) """{"tools":[{"name":"b"}]}"""
                    else """{"tools":[{"name":"a"}],"nextCursor":"2"}"""
                else -> """{"content":[{"type":"text","text":"boom"}],"isError":true}"""
            }
            val reply = """{"jsonrpc":"2.0","id":${json.getLong("id")},"result":$result}"""
            val sse = "event: message\ndata: {\"jsonrpc\":\"2.0\",\"method\":\"notifications/x\"}\n\n" +
                "event: message\ndata: $reply\n\n"
            return McpHttpReply(200, sse, if (rpc == "initialize") "s1" else null)
        }
    }

    @Test
    fun `handshake, session id, token, SSE and pagination`() = runBlocking {
        val server = FakeServer()
        val tools = McpSession("https://x.test/mcp", server) { "tok" }.listTools()
        assertEquals(listOf("a", "b"), tools.map { it.name })
        assertEquals("s1", server.seen.last().second["Mcp-Session-Id"])
        assertTrue(server.seen.all { it.second["Authorization"] == "Bearer tok" })
    }

    @Test
    fun `tool errors are reported and an expired session is re-initialized`() = runBlocking {
        val server = FakeServer(expireOnce = true)
        val result = McpSession("https://x.test/mcp", server).callTool("a", JSONObject())
        assertTrue(result.isError)
        assertEquals(2, server.seen.count { it.first == "initialize" })
    }

    @Test
    fun `token is never sent over cleartext to a remote host`() = runBlocking {
        val server = FakeServer()
        val error = runCatching { McpSession("http://192.168.1.5/mcp", server) { "tok" }.listTools() }
        assertEquals("MCP_INSECURE_AUTH", (error.exceptionOrNull() as McpException).code)
        assertTrue(server.seen.isEmpty())
    }

    @Test
    fun `HTTP 401 is classified as authentication required`() = runBlocking {
        val transport = McpTransport { _, _, _ -> McpHttpReply(401, "", null) }
        val error = runCatching { McpSession("https://x.test/mcp", transport).listTools() }
        assertEquals("MCP_AUTH_REQUIRED", (error.exceptionOrNull() as McpException).code)
    }
}
