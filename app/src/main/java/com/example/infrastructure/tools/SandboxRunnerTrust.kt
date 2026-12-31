package com.example.infrastructure.tools

import com.example.domain.core.Outcome
import com.example.domain.core.extension.McpServerDescriptor
import com.example.domain.core.rethrowIfCancellation
import com.example.domain.core.security.sandbox.SandboxProtocol
import com.example.domain.core.security.sandbox.SandboxRunnerDescriptor
import com.example.domain.core.security.sandbox.SandboxTrustRecord
import com.example.domain.core.security.sandbox.incompatibility
import com.example.domain.ports.provider.SecureCredentialStoragePort
import com.example.infrastructure.mcp.McpSession
import org.json.JSONObject

/**
 * Which MCP endpoints the user trusts as sandbox runners. A tool name, a
 * handshake or the server's own claims never grant trust: only [approve], a
 * local record that every run re-checks against the live runner.
 */
class SandboxRunnerTrust(
    private val secrets: SecureCredentialStoragePort,
    private val servers: suspend () -> List<McpServerDescriptor>,
    private val openSession: (McpServerDescriptor) -> McpSession,
    private val clock: () -> Long = System::currentTimeMillis
) {
    sealed interface Check {
        data object None : Check
        data class Rejected(val reason: String) : Check
        data class Verified(val server: McpServerDescriptor, val runner: SandboxRunnerDescriptor) : Check
    }

    private suspend fun record(serverId: String): SandboxTrustRecord? {
        val stored = (secrets.getSecret(alias(serverId)) as? Outcome.Success)?.value ?: return null
        return runCatching {
            val j = JSONObject(stored)
            SandboxTrustRecord(
                serverId, j.getString("endpoint"), j.getString("runnerId"), j.getInt("protocol"),
                j.getString("backendName"), j.getString("backendVersion"), j.getString("policyDigest"),
                j.getLong("approvedAt"), j.getLong("expiresAt")
            )
        }.getOrNull()
    }

    suspend fun trustedServerIds(): Set<String> =
        servers().filter { record(it.id) != null }.map { it.id }.toSet()

    /** Asks the runner to describe itself (this also re-runs its self test). */
    suspend fun inspect(serverId: String): Result<SandboxRunnerDescriptor> {
        val server = servers().firstOrNull { it.id == serverId && it.isEnabled }
            ?: return Result.failure(IllegalStateException("الخادم غير موجود أو معطّل"))
        return try {
            val session = openSession(server)
            try {
                val runner = parse(session.describeRunner())
                runner.incompatibility()?.let { throw IllegalStateException(it) }
                Result.success(runner)
            } finally {
                session.close()
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Result.failure(IllegalStateException("ليس مشغّلاً معزولاً متوافقاً: ${e.message}", e))
        }
    }

    /** Stores trust for exactly the runner the user was shown. */
    suspend fun approve(serverId: String, shown: SandboxRunnerDescriptor): Result<Unit> {
        val server = servers().firstOrNull { it.id == serverId }
            ?: return Result.failure(IllegalStateException("الخادم غير موجود"))
        val now = inspect(serverId).getOrElse { return Result.failure(it) }
        if (now != shown) return Result.failure(IllegalStateException("تغيّر وصف المشغّل أثناء الاعتماد"))
        val json = JSONObject()
            .put("endpoint", server.endpointUri).put("runnerId", now.runnerId).put("protocol", now.protocol)
            .put("backendName", now.backendName).put("backendVersion", now.backendVersion)
            .put("policyDigest", now.policyDigest)
            .put("approvedAt", clock()).put("expiresAt", clock() + SandboxProtocol.TRUST_LIFETIME_MS)
        return when (val stored = secrets.storeSecret(alias(serverId), json.toString())) {
            is Outcome.Error -> Result.failure(IllegalStateException(stored.failure))
            else -> Result.success(Unit)
        }
    }

    suspend fun revoke(serverId: String) {
        secrets.deleteSecret(alias(serverId))
    }

    /** The first trusted runner that still matches what the user approved. */
    suspend fun resolve(): Check {
        var rejection: String? = null
        for (server in servers().filter { it.isEnabled }) {
            val trusted = record(server.id) ?: continue
            val seen = inspect(server.id).getOrElse {
                rejection = "المشغّل الموثوق «${server.name}» غير متاح: ${it.message}"
                continue
            }
            val mismatch = trusted.mismatch(server.endpointUri, seen, clock())
            if (mismatch == null) return Check.Verified(server, seen)
            rejection = "$mismatch — أعد اعتماد المشغّل «${server.name}» من «الإضافات»."
        }
        return rejection?.let { Check.Rejected(it) } ?: Check.None
    }

    private fun parse(j: JSONObject): SandboxRunnerDescriptor {
        val backend = j.getJSONObject("backend")
        val tools = j.getJSONObject("toolchains")
        return SandboxRunnerDescriptor(
            runnerId = j.getString("runnerId"),
            runnerVersion = j.getString("version"),
            protocol = j.getInt("protocol"),
            backendName = backend.getString("name"),
            backendVersion = backend.getString("version"),
            policyDigest = j.getString("policyDigest"),
            network = j.getString("network"),
            selfTestPassed = j.getBoolean("selfTest"),
            maxTimeoutMs = j.getLong("maxTimeoutMs"),
            memoryBytes = j.getLong("memoryBytes"),
            maxProcesses = j.getInt("maxProcesses"),
            maxDiskBytes = j.getLong("maxDiskBytes"),
            toolchains = tools.keys().asSequence().associateWith { tools.getString(it) }
        )
    }

    companion object {
        fun alias(serverId: String) = "sandbox_runner_trust_$serverId"
    }
}
