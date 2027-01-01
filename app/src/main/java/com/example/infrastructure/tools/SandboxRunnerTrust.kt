package com.example.infrastructure.tools

import com.example.domain.core.Outcome
import com.example.domain.core.extension.McpServerDescriptor
import com.example.domain.core.rethrowIfCancellation
import com.example.domain.core.security.sandbox.CanonicalJson
import com.example.domain.core.security.sandbox.SandboxProtocol
import com.example.domain.core.security.sandbox.SandboxRunnerDescriptor
import com.example.domain.core.security.sandbox.SandboxTransferPolicy
import com.example.domain.core.security.sandbox.SandboxTrustRecord
import com.example.domain.core.security.sandbox.incompatibility
import com.example.domain.ports.provider.SecureCredentialStoragePort
import com.example.infrastructure.mcp.McpSession
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * A runner connection plus what the transport observed during its handshake: for an https runner
 * the SPKI pin of the server certificate (null for loopback / test transports).
 */
class RunnerConnection(val session: McpSession, val observedPin: suspend () -> String? = { null })

/**
 * Which MCP endpoints the user trusts as sandbox runners. A tool name, a handshake or the server's
 * own claims never grant trust: only [approve], a local record that every run re-checks against the
 * live runner (identity, code version, protocol, backend, full policy digest, the app's own probe
 * result and, over https, the server certificate).
 */
class SandboxRunnerTrust(
    private val secrets: SecureCredentialStoragePort,
    private val servers: suspend () -> List<McpServerDescriptor>,
    private val openSession: (McpServerDescriptor, String?) -> RunnerConnection,
    private val clock: () -> Long = System::currentTimeMillis
) {
    sealed interface Check {
        data object None : Check
        data class Rejected(val reason: String) : Check
        data class Verified(
            val server: McpServerDescriptor,
            val runner: SandboxRunnerDescriptor,
            /** Result of the app's own isolation probe of this runner, cached for [PROBE_TTL_MS]. */
            val probe: ProbeResult
        ) : Check
    }

    /** What the runner answered to the app's probe: its self test re-run on request, not trusted blindly. */
    data class ProbeResult(val problems: List<String>, val enforcement: Map<String, String>, val policyDigest: String) {
        val passed: Boolean get() = problems.isEmpty()
        val digest: String = SandboxTransferPolicy.sha256(
            CanonicalJson.write(listOf(policyDigest, enforcement.toSortedMap(), problems.sorted()))
        )
    }

    private suspend fun record(serverId: String): SandboxTrustRecord? {
        val stored = (secrets.getSecret(alias(serverId)) as? Outcome.Success)?.value ?: return null
        return runCatching {
            val j = JSONObject(stored)
            SandboxTrustRecord(
                serverId, j.getString("endpoint"), j.getString("runnerId"), j.getString("runnerVersion"),
                j.getInt("protocol"), j.getString("backendName"), j.getString("backendVersion"),
                j.getString("policyDigest"), j.getString("probeDigest"),
                if (j.isNull("tlsPin")) null else j.getString("tlsPin"),
                j.getLong("approvedAt"), j.getLong("expiresAt")
            )
        }.getOrNull()
    }

    suspend fun trustedServerIds(): Set<String> =
        servers().filter { record(it.id) != null }.map { it.id }.toSet()

    suspend fun trustRecord(serverId: String): SandboxTrustRecord? = record(serverId)

    /** Asks the runner to describe itself and runs the app's own isolation probe. */
    suspend fun inspect(serverId: String, pin: String? = null): Result<Pair<SandboxRunnerDescriptor, ProbeResult>> {
        val server = servers().firstOrNull { it.id == serverId && it.isEnabled }
            ?: return Result.failure(IllegalStateException("الخادم غير موجود أو معطّل"))
        return try {
            val connection = openSession(server, pin)
            try {
                val runner = parse(connection.session.describeRunner())
                runner.incompatibility()?.let { throw IllegalStateException(it) }
                val probe = probe(server, connection, runner)
                if (!probe.passed) throw IllegalStateException("فحص العزل الذي أجراه التطبيق فشل: ${probe.problems.take(2).joinToString("؛ ")}")
                if (probe.policyDigest != runner.policyDigest) throw IllegalStateException("نتيجة الفحص لا تطابق سياسة المشغّل")
                Result.success(runner to probe)
            } finally {
                connection.session.close()
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Result.failure(IllegalStateException("ليس مشغّلاً معزولاً متوافقاً: ${e.message}", e))
        }
    }

    private val probeCache = ConcurrentHashMap<String, Pair<Long, ProbeResult>>()

    private suspend fun probe(server: McpServerDescriptor, connection: RunnerConnection, runner: SandboxRunnerDescriptor): ProbeResult {
        val key = server.id + "@" + server.endpointUri
        probeCache[key]?.let { (at, cached) -> if (clock() - at < PROBE_TTL_MS) return cached }
        val result = runCatching {
            val j = connection.session.probeRunner()
            ProbeResult(
                problems = j.optJSONArray("problems")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: listOf("no probe reply"),
                enforcement = j.optJSONObject("enforcement")?.let { e -> e.keys().asSequence().associateWith { e.optString(it) } } ?: emptyMap(),
                policyDigest = j.optString("policyDigest")
            )
        }.getOrElse { ProbeResult(listOf("probe failed: ${it.message}"), emptyMap(), "") }
        probeCache[key] = clock() to result
        // Bounded: never more than a handful of endpoints remembered.
        while (probeCache.size > 16) probeCache.remove(probeCache.keys.minOrNull())
        return result
    }

    /** Stores trust for exactly the runner the user was shown (and probed). */
    suspend fun approve(serverId: String, shown: SandboxRunnerDescriptor): Result<Unit> {
        val server = servers().firstOrNull { it.id == serverId }
            ?: return Result.failure(IllegalStateException("الخادم غير موجود"))
        var observedPin: String? = null
        val inspected = try {
            val connection = openSession(server, null)
            try {
                val runner = parse(connection.session.describeRunner())
                val probe = probe(server, connection, runner)
                observedPin = connection.observedPin()
                runner to probe
            } finally {
                connection.session.close()
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            return Result.failure(IllegalStateException("ليس مشغّلاً معزولاً متوافقاً: ${e.message}", e))
        }
        val (now, probeResult) = inspected
        if (now != shown) return Result.failure(IllegalStateException("تغيّر وصف المشغّل أثناء الاعتماد"))
        now.incompatibility()?.let { return Result.failure(IllegalStateException(it)) }
        if (!probeResult.passed) return Result.failure(IllegalStateException("فشل فحص العزل: ${probeResult.problems.take(2).joinToString("؛ ")}"))
        val pin = if (isHttps(server.endpointUri)) observedPin ?: return Result.failure(IllegalStateException("تعذّر تثبيت شهادة المشغّل")) else null
        val json = JSONObject()
            .put("endpoint", server.endpointUri).put("runnerId", now.runnerId).put("runnerVersion", now.runnerVersion)
            .put("protocol", now.protocol).put("backendName", now.backendName).put("backendVersion", now.backendVersion)
            .put("policyDigest", now.policyDigest).put("probeDigest", probeResult.digest)
            .put("tlsPin", pin ?: JSONObject.NULL)
            .put("approvedAt", clock()).put("expiresAt", clock() + SandboxProtocol.TRUST_LIFETIME_MS)
        return when (val stored = secrets.storeSecret(alias(serverId), json.toString())) {
            is Outcome.Error -> Result.failure(IllegalStateException(stored.failure))
            else -> Result.success(Unit)
        }
    }

    suspend fun revoke(serverId: String) {
        secrets.deleteSecret(alias(serverId))
    }

    /** The first trusted runner that still is everything the user approved. */
    suspend fun resolve(): Check {
        var rejection: String? = null
        for (server in servers().filter { it.isEnabled }) {
            val trusted = record(server.id) ?: continue
            val seen = inspect(server.id, trusted.tlsPin).getOrElse {
                rejection = "المشغّل الموثوق «${server.name}» غير متاح أو تغيّر: ${it.message}"
                continue
            }
            val (runner, probe) = seen
            val mismatch = trusted.mismatch(server.endpointUri, runner, probe.digest, clock())
            if (mismatch == null) return Check.Verified(server, runner, probe)
            rejection = "$mismatch — أعد اعتماد المشغّل «${server.name}» من «الإضافات»."
        }
        return rejection?.let { Check.Rejected(it) } ?: Check.None
    }

    private fun parse(j: JSONObject): SandboxRunnerDescriptor {
        val backend = j.getJSONObject("backend")
        val tools = j.getJSONObject("toolchains")
        val enforcement = j.getJSONObject("enforcement")
        val problems = j.optJSONArray("selfTestProblems")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        fun long(key: String) = j.getLong(key)
        return SandboxRunnerDescriptor(
            runnerId = j.getString("runnerId"),
            runnerVersion = j.getString("version"),
            protocol = j.getInt("protocol"),
            backendName = backend.getString("name"),
            backendVersion = backend.getString("version"),
            policyDigest = j.getString("policyDigest"),
            policy = j.getJSONObject("policy").let { toMap(it) },
            network = j.getString("network"),
            selfTestPassed = j.getBoolean("selfTest"),
            selfTestProblems = problems,
            enforcement = enforcement.keys().asSequence().associateWith { enforcement.optString(it) },
            maxTimeoutMs = long("maxTimeoutMs"),
            processMemoryBytes = long("processMemoryBytes"),
            memoryBytes = long("memoryBytes"),
            maxProcesses = j.getInt("maxProcesses"),
            maxDiskBytes = long("maxDiskBytes"),
            maxFileBytes = long("maxFileBytes"),
            cpuQuotaPct = j.getInt("cpuQuotaPct"),
            toolchains = tools.keys().asSequence().associateWith { tools.getString(it) }
        )
    }

    companion object {
        /** The app re-probes a trusted runner at most this often; the runner's describe is checked every run. */
        const val PROBE_TTL_MS = 10L * 60 * 1000

        fun alias(serverId: String) = "sandbox_runner_trust_$serverId"

        fun isHttps(endpoint: String): Boolean = runCatching { URI(endpoint.trim()).scheme.equals("https", ignoreCase = true) }.getOrDefault(false)

        /** JSON object -> nested Map/List/String/Long/Boolean tree (for [CanonicalJson]). */
        fun toMap(j: JSONObject): Map<String, Any?> = j.keys().asSequence().associateWith { key -> fromJson(j.get(key)) }

        private fun fromJson(v: Any): Any? = when (v) {
            is JSONObject -> toMap(v)
            is org.json.JSONArray -> (0 until v.length()).map { fromJson(v.get(it)) }
            is Number -> if (v.toDouble() == Math.floor(v.toDouble()) && !v.toDouble().isInfinite()) v.toLong() else v.toDouble()
            is Boolean -> v
            else -> v.toString()
        }
    }
}
