package com.example.infrastructure.mcp

import com.example.domain.core.Outcome
import com.example.domain.core.extension.McpDiscoveredTool
import com.example.domain.core.provider.ServiceConfiguration
import com.example.domain.core.rethrowIfCancellation
import com.example.infrastructure.network.EgressControl
import okhttp3.OkHttpClient
import org.json.JSONObject

/**
 * ============================================================================
 * McpAdapterPort / McpAdapter — Phase 4 (Streamable HTTP JSON-RPC 2.0)
 * ============================================================================
 *
 * Minimal REAL MCP session: initialize + tools/list against the configured
 * endpoint using the MCP "Streamable HTTP" transport (single POST endpoint,
 * JSON-RPC 2.0 envelopes). Each session holds its own JSON-RPC id counter.
 *
 * Discovering tools returns domain [McpDiscoveredTool]s — the control plane
 * converts them to ServiceOfferings (OfferingType.TOOL). No fabricated
 * success: transport/parse failures are explicit errors.
 */
interface McpAdapterPort {
    suspend fun discoverTools(): Outcome<List<McpDiscoveredTool>, String>
    suspend fun callTool(name: String, argumentsJson: String): Outcome<String, String>
    suspend fun close()
}

/**
 * EGRESS SCOPE (MCP egress-scope closure): EVERY outbound MCP request this
 * adapter issues — initialize, notifications/initialized, tools/list,
 * tools/call — is stamped with the governing [EgressControl.EgressScopeTag]
 * via [EgressControl.applyEgressScope] (the same legal mechanism every other
 * governed adapter uses). The tag is derived from the coroutine's pinned
 * [com.example.domain.core.execution.ExecutionScope], so an execution's MCP
 * traffic stays governed by the workspace BOUND TO THAT EXECUTION even when
 * the ACTIVE workspace changes mid-execution. Requests issued outside an
 * execution (user-driven control-plane paths) carry no tag and resolve
 * against the active workspace — the documented EgressControl fallback for
 * unscoped requests.
 *
 * EGRESS_BLOCKED is never swallowed or reclassified: a policy denial
 * (EgressBlockedException) surfaces as Outcome.Error("EGRESS_BLOCKED", …)
 * carrying the machine-readable reason — never as a misleading MCP_TRANSPORT
 * transport failure, and never silently discarded on the fire-and-forget
 * notifications/initialized path.
 */
class McpAdapter(
    private val serviceId: String,
    private val config: ServiceConfiguration,
    /**
     * GAP-25 (Design Closure 2026): an unused `transportType` constructor
     * parameter was removed — it was declared (default SSE) but never read
     * by this class (the SSE endpoint URL in [config] already determines
     * the transport).
     */
    /**
     * The composition-root-owned egress authority that stamps the execution
     * scope onto every outbound MCP request (applyEgressScope). It must be
     * the SAME instance whose interceptor governs [client] — the composition
     * root wires them as a pair (see
     * ProviderControlPlaneService.getOrCreateMcpSession).
     */
    private val egressControl: EgressControl = EgressControl.default,
    /**
     * GAP-03 (Design Closure 2026, ADR-3): the client is now built by
     * [com.example.infrastructure.network.GovernedHttpClientFactory], so the
     * EgressControl interceptor is ALWAYS installed — an OFFLINE workspace
     * denies MCP JSON-RPC calls BEFORE any socket is opened. Previously this
     * constructor accepted an injected-but-NEVER-used `McpClient` (dead
     * parameter — all traffic flowed through this PRIVATE ungoverned client);
     * the dead parameter is removed and the real client is governed.
     */
    private val client: OkHttpClient = com.example.infrastructure.network.GovernedHttpClientFactory(
        egressControl
    )
        .create(connectTimeoutSeconds = 10, readTimeoutSeconds = 30),
    /** Credential of this service, sent as a bearer token when present. */
    private val apiKeyProvider: suspend () -> String? = { null }
) : McpAdapterPort {

    private val session = McpSession(
        endpoint = config.endpointUrl,
        transport = OkHttpMcpTransport(config.endpointUrl, client, egressControl),
        bearerToken = apiKeyProvider
    )

    private suspend fun <T> guarded(method: String, block: suspend () -> T): Outcome<T, String> =
        try {
            Outcome.Success(block())
        } catch (e: McpException) {
            Outcome.Error(e.code, "MCP $method failed: ${e.message}")
        } catch (e: McpTransportException) {
            when (val cause = e.cause) {
                // A POLICY denial, never reclassified as a transport failure.
                is EgressControl.EgressBlockedException -> Outcome.Error(
                    "EGRESS_BLOCKED",
                    "MCP ${e.method} denied by egress policy: reason=${cause.reasonCode}; ${cause.message}"
                )
                is java.net.SocketTimeoutException ->
                    Outcome.Error("MCP_TIMEOUT", "MCP ${e.method} timed out: ${cause.message}")
                else -> Outcome.Error("MCP_TRANSPORT", "MCP ${e.method} transport failure: ${cause.message}")
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Outcome.Error("MCP_FAILURE", "MCP $method failed: ${e.message}")
        }

    override suspend fun discoverTools(): Outcome<List<McpDiscoveredTool>, String> =
        guarded("tools/list") { session.listTools() }

    override suspend fun callTool(name: String, argumentsJson: String): Outcome<String, String> {
        val outcome = guarded("tools/call") {
            session.callTool(name, JSONObject(argumentsJson.ifBlank { "{}" }))
        }
        return when (outcome) {
            is Outcome.Success ->
                if (outcome.value.isError) Outcome.Error("MCP_TOOL_ERROR", outcome.value.text)
                else Outcome.Success(outcome.value.text)
            is Outcome.Error -> Outcome.Error(outcome.failure, outcome.diagnosticMessage)
            is Outcome.Degraded -> Outcome.Error("MCP_CALL_DEGRADED", outcome.diagnosticMessage)
        }
    }

    override suspend fun close() = session.close()
}
