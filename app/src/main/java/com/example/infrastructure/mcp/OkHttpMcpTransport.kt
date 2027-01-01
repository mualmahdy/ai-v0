package com.example.infrastructure.mcp

import com.example.infrastructure.network.EgressControl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Governed OkHttp transport: every request carries the pinned egress scope. */
class OkHttpMcpTransport(
    private val url: String,
    client: OkHttpClient,
    private val egressControl: EgressControl
) : McpTransport {
    // No transparent re-send: a tools/call must reach the server at most once.
    private val client = client.newBuilder().followSslRedirects(false).retryOnConnectionFailure(false).build()

    override suspend fun send(method: String, body: String?, headers: Map<String, String>): McpHttpReply =
        withContext(Dispatchers.IO) {
            val builder = Request.Builder().url(url)
                .method(method, body?.toRequestBody("application/json".toMediaType()))
            headers.forEach { (name, value) -> builder.header(name, value) }
            val request = egressControl.applyEgressScope(builder).build()
            client.newCall(request).execute().use { response ->
                McpHttpReply(response.code, response.body?.string().orEmpty(), response.header("Mcp-Session-Id"))
            }
        }
}
