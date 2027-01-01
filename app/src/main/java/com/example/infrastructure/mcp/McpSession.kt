package com.example.infrastructure.mcp

import com.example.domain.core.extension.McpDiscoveredTool
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONException
import org.json.JSONObject
import java.net.URI

/** One raw HTTP exchange. Transport failures are thrown, never encoded here. */
class McpHttpReply(val code: Int, val body: String, val sessionId: String?)

fun interface McpTransport {
    suspend fun send(method: String, body: String?, headers: Map<String, String>): McpHttpReply
}

/** A protocol-level failure with a machine-readable [code]. */
class McpException(val code: String, message: String) : Exception(message)

/** A transport failure, naming the JSON-RPC request that actually failed. */
class McpTransportException(val method: String, override val cause: java.io.IOException) :
    java.io.IOException("$method: ${cause.message}", cause)

data class McpToolResult(val text: String, val isError: Boolean, val structured: JSONObject? = null)

/**
 * MCP Streamable HTTP session (JSON or SSE replies): initialize handshake,
 * Mcp-Session-Id, bearer authentication, paginated tools/list and tools/call.
 * The legacy two-endpoint HTTP+SSE transport is NOT supported.
 */
class McpSession(
    private val endpoint: String,
    private val transport: McpTransport,
    private val bearerToken: suspend () -> String? = { null }
) {
    private val mutex = Mutex()
    private var nextId = 1L
    private var sessionId: String? = null
    private var protocolVersion: String? = null

    suspend fun listTools(): List<McpDiscoveredTool> = mutex.withLock {
        val tools = mutableListOf<McpDiscoveredTool>()
        val seenCursors = mutableSetOf<String>()
        var cursor: String? = null
        do {
            val params = JSONObject()
            cursor?.let { params.put("cursor", it) }
            val result = request("tools/list", params)
            val array = result.optJSONArray("tools")
                ?: throw McpException("MCP_PARSE_FAILURE", "tools/list reply has no tools array")
            for (i in 0 until array.length()) {
                val tool = array.getJSONObject(i)
                val name = tool.optString("name")
                if (name.isBlank()) continue
                tools += McpDiscoveredTool(
                    name = name,
                    description = tool.optString("description"),
                    inputSchemaJson = tool.optJSONObject("inputSchema")?.toString() ?: "{}"
                )
            }
            cursor = result.optString("nextCursor").takeIf { it.isNotBlank() }
        } while (cursor != null && seenCursors.add(cursor!!) && seenCursors.size < MAX_PAGES)
        tools
    }

    suspend fun callTool(name: String, arguments: JSONObject): McpToolResult = mutex.withLock {
        toolResult(request("tools/call", JSONObject().put("name", name).put("arguments", arguments)))
    }

    /** Like [callTool] but never re-sent: for calls with side effects. */
    /** Establishes the session (the initialize handshake) without sending any request that could run code. */
    suspend fun establish() = mutex.withLock { ensureInitialized() }

    suspend fun callToolOnce(name: String, arguments: JSONObject): McpToolResult = mutex.withLock {
        ensureInitialized()
        toolResult(rpc("tools/call", JSONObject().put("name", name).put("arguments", arguments)))
    }

    /** The sandbox runner's self-description. A plain MCP server rejects the method. */
    suspend fun describeRunner(): JSONObject = mutex.withLock {
        request("aiv0/runner.describe", JSONObject())
    }

    /** The sandbox runner re-runs its isolation self test on request (idempotent query). */
    suspend fun probeRunner(): JSONObject = mutex.withLock {
        request("aiv0/runner.probe", JSONObject())
    }

    /** The runner's own record of one run (idempotent query) — how a disconnected client learns the outcome. */
    suspend fun runStatus(runId: String): JSONObject = mutex.withLock {
        request("aiv0/run.status", JSONObject().put("run_id", runId))
    }

    private fun toolResult(result: JSONObject): McpToolResult {
        val content = result.optJSONArray("content")
        val text = (0 until (content?.length() ?: 0))
            .map { content!!.getJSONObject(it) }
            .filter { it.optString("type") == "text" }
            .joinToString("\n") { it.optString("text") }
        val structured = result.optJSONObject("structuredContent")
        return McpToolResult(
            text = text.ifEmpty { structured?.toString().orEmpty() },
            isError = result.optBoolean("isError", false),
            structured = structured
        )
    }

    private suspend fun request(method: String, params: JSONObject): JSONObject {
        ensureInitialized()
        return try {
            rpc(method, params)
        } catch (e: McpException) {
            if (e.code != SESSION_EXPIRED) throw e
            reset()
            ensureInitialized()
            rpc(method, params)
        }
    }

    private suspend fun ensureInitialized() {
        if (protocolVersion != null) return
        val result = rpc(
            "initialize",
            JSONObject()
                .put("protocolVersion", PROTOCOL_VERSION)
                .put("capabilities", JSONObject())
                .put("clientInfo", JSONObject().put("name", "ai-v0").put("version", "1.0"))
        )
        if (result.optJSONObject("serverInfo") == null) {
            throw McpException("MCP_NOT_MCP", "initialize reply has no serverInfo: not an MCP server")
        }
        protocolVersion = result.optString("protocolVersion").ifBlank { PROTOCOL_VERSION }
        try {
            val reply = exchange(
                "notifications/initialized",
                JSONObject().put("jsonrpc", "2.0").put("method", "notifications/initialized").toString()
            )
            checkStatus("notifications/initialized", reply)
        } catch (e: Throwable) {
            reset()
            throw e
        }
    }

    private suspend fun rpc(method: String, params: JSONObject): JSONObject {
        val id = nextId++
        val reply = exchange(
            method,
            JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method)
                .put("params", params).toString()
        )
        checkStatus(method, reply)
        reply.sessionId?.let { sessionId = it }
        val json = parseReply(method, reply.body, id)
        json.optJSONObject("error")?.let {
            throw McpException("MCP_${it.optInt("code", -1)}", it.optString("message", "MCP error"))
        }
        return json.optJSONObject("result")
            ?: throw McpException("MCP_PARSE_FAILURE", "$method reply has no result")
    }

    private suspend fun exchange(method: String, body: String): McpHttpReply {
        val headers = mutableMapOf("Accept" to "application/json, text/event-stream")
        headers.putAll(sessionHeaders())
        return try {
            transport.send("POST", body, headers)
        } catch (e: java.io.IOException) {
            throw McpTransportException(method, e)
        }
    }

    private suspend fun sessionHeaders(): Map<String, String> {
        val headers = mutableMapOf<String, String>()
        sessionId?.let { headers["Mcp-Session-Id"] = it }
        protocolVersion?.let { headers["MCP-Protocol-Version"] = it }
        val token = bearerToken()?.trim()
        if (!token.isNullOrEmpty()) {
            if (!isSafeForToken(endpoint)) {
                throw McpException("MCP_INSECURE_AUTH", "Refusing to send a token over cleartext to $endpoint; use https")
            }
            headers["Authorization"] = "Bearer $token"
        }
        return headers
    }

    private fun checkStatus(method: String, reply: McpHttpReply) {
        val code = reply.code
        if (code in 200..299) return
        throw when {
            code == 401 -> McpException("MCP_AUTH_REQUIRED", "HTTP 401: a valid token is required")
            code == 403 -> McpException("MCP_AUTH_FORBIDDEN", "HTTP 403: the token lacks permission")
            code == 404 && sessionId != null -> McpException(SESSION_EXPIRED, "HTTP 404: session expired")
            else -> McpException("MCP_HTTP_$code", "$method failed with HTTP $code")
        }
    }

    private fun parseReply(method: String, body: String, id: Long): JSONObject {
        try {
            if (body.trimStart().startsWith("{")) return JSONObject(body)
            // SSE: events are separated by blank lines; skip notifications and pick our reply.
            val events = body.replace("\r\n", "\n").split("\n\n").mapNotNull { event ->
                event.lineSequence().filter { it.startsWith("data:") }
                    .joinToString("\n") { it.removePrefix("data:").removePrefix(" ") }
                    .takeIf { it.isNotBlank() }
            }
            for (data in events) {
                val json = JSONObject(data)
                if (json.optString("id") == id.toString() && (json.has("result") || json.has("error"))) return json
            }
        } catch (e: JSONException) {
            throw McpException("MCP_PARSE_FAILURE", "$method: invalid JSON (${e.message})")
        }
        throw McpException("MCP_PARSE_FAILURE", "$method: no matching reply in the response")
    }

    /**
     * Ends the server session like [close] and reports the server's answer: 2xx when the sandbox runner
     * confirmed every process tree of the session is dead, 409 while one is still ending, null when no
     * session existed or the transport failed.
     */
    suspend fun closeVerified(): Int? {
        val sid = sessionId ?: return null
        return try {
            val reply = transport.send("DELETE", null, sessionHeaders())
            reset()
            reply.code
        } catch (e: java.io.IOException) {
            reset()
            null
        }
    }

    /** Ends the server session (lets the sandbox runner delete its workspace). */
    suspend fun close() {
        // Deliberately outside the mutex: closing must be able to cancel a running call.
        if (sessionId != null) {
            try {
                transport.send("DELETE", null, sessionHeaders())
            } catch (e: java.io.IOException) {
                // Best effort: the server expires idle sessions on its own.
            }
        }
        reset()
    }

    private fun reset() {
        sessionId = null
        protocolVersion = null
    }

    private companion object {
        const val PROTOCOL_VERSION = "2025-03-26"
        const val SESSION_EXPIRED = "MCP_SESSION_EXPIRED"
        const val MAX_PAGES = 50

        fun isSafeForToken(url: String): Boolean {
            val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
            if (uri.scheme.equals("https", ignoreCase = true)) return true
            return uri.host in setOf("localhost", "127.0.0.1", "[::1]", "10.0.2.2")
        }
    }
}
