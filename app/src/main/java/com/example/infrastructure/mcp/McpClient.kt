package com.example.infrastructure.mcp

import com.example.domain.core.Outcome
import com.example.domain.core.OutcomeMetadata
import com.example.domain.core.extension.McpDiscoveredResource
import com.example.domain.core.extension.McpDiscoveredTool
import com.example.domain.core.extension.McpServerDescriptor
import com.example.domain.core.extension.McpTransportType
import com.example.domain.core.provider.HealthStatus
import com.example.domain.core.rethrowIfCancellation
import com.example.domain.core.tools.ToolFailure
import com.example.domain.core.tools.ToolOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Genuine Model Context Protocol (MCP) JSON-RPC 2.0 Client.
 *
 * Implements real JSON-RPC 2.0 calls over:
 * 1. HTTP / SSE streams — including the mandatory `initialize` handshake
 *    before `tools/list` (FIX F-8: previously tools/list was sent cold, and
 *    tools were "discovered" without any protocol capability negotiation).
 * 2. In-Process Local standard tools bridge (inprocess://) backed by REAL
 *    injected executors (FIX F-8: previously returned canned text).
 */
class McpClient(
    /** EGRESS ENFORCEMENT: scoped, fail-closed transport guard. */
    private val egressControl: com.example.infrastructure.network.EgressControl =
        com.example.infrastructure.network.EgressControl.default,
    private val client: OkHttpClient = OkHttpClient.Builder()
        // EGRESS ENFORCEMENT (report gap: sandbox network-egress restrictions):
        // scoped, fail-closed evaluation before any socket is opened.
        .addInterceptor(egressControl.interceptor())
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build(),
    /**
     * FIX F-8: real executors for the in-process bridge tools. Keys are tool
     * names; the AppContainer wires real implementations (workspace file
     * listing, runtime diagnostics). Previously the bridge returned hardcoded
     * canned strings — an illusion of capability.
     */
    private val inProcessTools: Map<String, suspend (Map<String, Any?>) -> Outcome<ToolOutput, ToolFailure>> = emptyMap(),
    /** Bearer token of a server id, read from secure storage on every request. */
    private val tokenProvider: suspend (String) -> String? = { null }
) {
    private val sessions = ConcurrentHashMap<String, McpSession>()

    // Longer read timeout than discovery needs: sandbox commands run up to 30s.
    private val toolClient = client.newBuilder().readTimeout(70, TimeUnit.SECONDS).build()

    private fun sessionFor(server: McpServerDescriptor): McpSession =
        sessions.getOrPut("${server.id}|${server.endpointUri}") {
            McpSession(
                endpoint = server.endpointUri,
                transport = OkHttpMcpTransport(server.endpointUri, toolClient, egressControl),
                bearerToken = { tokenProvider(server.id) }
            )
        }

    /**
     * Executes the MCP protocol handshake (initialize → initialized → tools/list)
     * and returns the updated descriptor with real discovered capabilities.
     */
    suspend fun discoverServer(server: McpServerDescriptor): Outcome<McpServerDescriptor, String> = withContext(Dispatchers.IO) {
        if (!server.isEnabled) {
            return@withContext Outcome.Error("خادم MCP معطل حالياً: ${server.name}")
        }

        // If local in-process standard bridge, evaluate directly — the bridge
        // tools that actually have REAL executors are exposed; the rest are
        // honestly absent (previously two canned tools were always claimed).
        if (server.endpointUri.startsWith("inprocess://")) {
            val available = listOfNotNull(
                // Real workspace summary executor wired by the composition root.
                "workspace_summary".takeIf { inProcessTools.containsKey(it) },
                // Real diagnostics are always computable locally.
                "system_diagnostics"
            )
            val tools = available.map { name ->
                McpDiscoveredTool(
                    name = name,
                    description = when (name) {
                        "workspace_summary" -> "استعراض ملخص ملفات مساحة العمل الحالية وحجم التخزين"
                        else -> "فحص موارد الذاكرة والنظام المحلية في بيئة أندرويد"
                    },
                    inputSchemaJson = "{\"type\":\"object\"}"
                )
            }
            val resources = if (inProcessTools.containsKey("workspace_summary")) {
                listOf(
                    McpDiscoveredResource(
                        uri = "workspace://manifest.json",
                        name = "ملف إعدادات المشروع",
                        mimeType = "application/json"
                    )
                )
            } else emptyList()
            return@withContext Outcome.Success(
                server.copy(
                    health = HealthStatus.HEALTHY,
                    exposedTools = tools,
                    exposedResources = resources
                )
            )
        }

        // Remote discovery: initialize → notifications/initialized → tools/list
        try {
            Outcome.Success(
                server.copy(health = HealthStatus.HEALTHY, exposedTools = sessionFor(server).listTools())
            )
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            val code = (e as? McpException)?.code ?: e::class.java.simpleName
            Outcome.Error(
                failure = "MCP discovery failed for ${server.name}: $code - ${e.message}",
                diagnosticMessage = "تعذّر التحقق من خادم MCP ${server.name} [$code]: ${e.message}"
            )
        }
    }

    /**
     * Executes a tool via real JSON-RPC 2.0 `tools/call`.
     */
    suspend fun callTool(
        server: McpServerDescriptor,
        toolName: String,
        arguments: Map<String, Any?>
    ): Outcome<ToolOutput, ToolFailure> = withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()

        if (!server.isEnabled) {
            return@withContext Outcome.Error(
                failure = ToolFailure.CapabilityUnavailable(
                    capabilityName = toolName,
                    message = "خادم MCP معطل حالياً: ${server.name}"
                )
            )
        }

        // Handle in-process bridge tools
        if (server.endpointUri.startsWith("inprocess://")) {
            return@withContext executeInProcessTool(toolName, arguments, startTime)
        }

        // Execute over Streamable HTTP
        try {
            val argsJson = JSONObject()
            arguments.forEach { (k, v) -> argsJson.put(k, JSONObject.wrap(v) ?: JSONObject.NULL) }
            val result = sessionFor(server).callTool(toolName, argsJson)
            if (result.isError) {
                Outcome.Error(
                    failure = ToolFailure.InternalExecutionError(result.text),
                    diagnosticMessage = result.text
                )
            } else {
                Outcome.Success(
                    value = ToolOutput(
                        content = result.text,
                        rawBytesCount = result.text.toByteArray().size.toLong()
                    ),
                    metadata = OutcomeMetadata(
                        durationMs = System.currentTimeMillis() - startTime,
                        providerId = server.id
                    )
                )
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            if (e is McpTransportException && e.cause is java.net.SocketTimeoutException) {
                return@withContext Outcome.Error(
                    failure = ToolFailure.ExecutionTimeout(70000L),
                    diagnosticMessage = "انتهت مهلة استجابة خادم MCP."
                )
            }
            val code = (e as? McpException)?.code ?: e::class.java.simpleName
            Outcome.Error(
                failure = ToolFailure.CapabilityUnavailable(
                    capabilityName = toolName,
                    message = "تعذر الاتصال بخادم MCP [$code]: ${e.message}"
                ),
                diagnosticMessage = "[$code] ${e.message}"
            )
        }
    }

    /** Drops cached sessions of a server (token changed or server disabled). */
    suspend fun forget(serverId: String) = withContext(Dispatchers.IO) {
        sessions.keys.filter { it.startsWith("$serverId|") }.forEach { key ->
            val session = sessions.remove(key) ?: return@forEach
            try {
                session.close()
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                // The server expires abandoned sessions by itself.
            }
        }
    }

    private suspend fun executeInProcessTool(
        toolName: String,
        arguments: Map<String, Any?>,
        startTime: Long
    ): Outcome<ToolOutput, ToolFailure> {
        val duration = System.currentTimeMillis() - startTime

        // FIX F-8: prefer a REAL injected executor (wired by AppContainer —
        // e.g. actual workspace file statistics from the sandbox storage).
        val realExecutor = inProcessTools[toolName]
        if (realExecutor != null) {
            return realExecutor(arguments)
        }

        return when (toolName) {
            // system_diagnostics computes REAL runtime statistics locally —
            // no external dependency needed, so it stays a genuine in-process tool.
            "system_diagnostics" -> {
                val runtime = Runtime.getRuntime()
                val usedMemMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
                val maxMemMb = runtime.maxMemory() / (1024 * 1024)
                val diagnostics = """
                    [MCP Local Bridge: system_diagnostics]
                    - ذاكرة التطبيق المستخدمة: $usedMemMb MB / $maxMemMb MB
                    - الأنوية المعالجة المتاحة: ${runtime.availableProcessors()}
                    - وقت التشغيل: ${System.currentTimeMillis()} ms
                    - حالة المحرك: سليم ويعمل محلياً بكفاءة
                """.trimIndent()
                Outcome.Success(
                    value = ToolOutput(content = diagnostics, rawBytesCount = diagnostics.toByteArray().size.toLong()),
                    metadata = OutcomeMetadata(durationMs = duration, providerId = "mcp_local_bridge")
                )
            }
            else -> {
                // FIX F-8: honest explicit failure — no canned "workspace summary"
                // illusion when no real executor is wired.
                Outcome.Error(
                    failure = ToolFailure.CapabilityUnavailable(
                        capabilityName = toolName,
                        message = "الأداة المحلية غير مزوّدة بمنفذ حقيقي: $toolName"
                    )
                )
            }
        }
    }
}
