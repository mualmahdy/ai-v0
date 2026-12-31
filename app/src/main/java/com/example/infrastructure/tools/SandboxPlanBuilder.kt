package com.example.infrastructure.tools

import com.example.domain.core.Outcome
import com.example.domain.core.extension.McpServerDescriptor
import com.example.domain.core.security.sandbox.SandboxManifestEntry
import com.example.domain.core.security.sandbox.SandboxPlan
import com.example.domain.core.security.sandbox.SandboxPlanPort
import com.example.domain.core.security.sandbox.SandboxPlanResult
import com.example.domain.core.security.sandbox.SandboxRunnerDescriptor
import com.example.domain.core.security.sandbox.SandboxTransferPolicy
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort
import com.example.domain.ports.storage.WorkspaceStoragePort
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** One run, built the same way at consent time and at submission time. */
data class SandboxRunSpec(
    val tool: String,
    val language: String?,
    val code: String?,
    val command: String?,
    val target: String,
    val inputFiles: List<String>,
    val timeoutMs: Long
) {
    companion object {
        const val DEFAULT_TIMEOUT_MS = 30_000L

        fun of(tool: String, arguments: Map<String, Any?>) = SandboxRunSpec(
            tool = tool,
            language = (arguments["environment"] ?: arguments["language"])?.toString(),
            code = arguments["code"]?.toString().takeIf { tool == "run_code" },
            command = arguments["command"]?.toString().takeIf { tool == "run_terminal" },
            target = (arguments["entry_file"] ?: arguments["target"])?.toString().orEmpty(),
            inputFiles = com.example.application.governed.CodingToolchainService.declaredInputFilesOf(arguments),
            timeoutMs = (arguments["timeout_ms"] as? Number)?.toLong() ?: DEFAULT_TIMEOUT_MS
        )

        fun of(request: IsolatedExecutionRunnerPort.RunnerRequest) = SandboxRunSpec(
            tool = when {
                request.command != null -> "run_terminal"
                request.code != null -> "run_code"
                else -> "run_tests"
            },
            language = request.environmentSpec,
            code = request.code,
            command = request.command,
            target = request.entryFile,
            inputFiles = request.inputFiles,
            timeoutMs = request.timeoutMs
        )
    }
}

/**
 * Turns a run into the exact bytes that would leave the app: an explicit file
 * allowlist (never "the whole project"), the command, the verified runner and
 * the limits, all hashed into one binding.
 */
class SandboxPlanBuilder(
    private val storage: WorkspaceStoragePort,
    private val trust: SandboxRunnerTrust,
    private val staging: SandboxOutputStaging
) : SandboxPlanPort {

    class Prepared(
        val plan: SandboxPlan,
        val server: McpServerDescriptor,
        val command: String,
        val files: Map<String, String>,
        val timeoutMs: Long
    )

    sealed interface Preparation {
        data object NoRunner : Preparation
        data class Refused(val reason: String) : Preparation
        data class Ready(val prepared: Prepared) : Preparation
    }

    override suspend fun plan(toolName: String, arguments: Map<String, Any?>, projectId: Long): SandboxPlanResult {
        if (toolName == "apply_run_outputs") return staging.plan(arguments["run_id"]?.toString().orEmpty(), projectId)
        return when (val result = prepare(SandboxRunSpec.of(toolName, arguments), projectId)) {
            Preparation.NoRunner -> SandboxPlanResult.NoRunner
            is Preparation.Refused -> SandboxPlanResult.Refused(result.reason)
            is Preparation.Ready -> SandboxPlanResult.Ready(result.prepared.plan)
        }
    }

    suspend fun prepare(spec: SandboxRunSpec, projectId: Long): Preparation {
        val runner = when (val check = trust.resolve()) {
            SandboxRunnerTrust.Check.None -> return Preparation.NoRunner
            is SandboxRunnerTrust.Check.Rejected -> return Preparation.Refused(check.reason)
            is SandboxRunnerTrust.Check.Verified -> check
        }
        return try {
            Preparation.Ready(build(spec, projectId, runner.server, runner.runner))
        } catch (e: IllegalArgumentException) {
            Preparation.Refused(e.message ?: "تعذّر تجهيز التشغيل")
        }
    }

    private suspend fun build(
        spec: SandboxRunSpec,
        projectId: Long,
        server: McpServerDescriptor,
        runner: SandboxRunnerDescriptor
    ): Prepared {
        val files = LinkedHashMap<String, String>()
        val manifest = mutableListOf<SandboxManifestEntry>()
        val wanted = spec.inputFiles.distinct()
        require(wanted.size <= SandboxTransferPolicy.MAX_FILES) { "عدد الملفات يتجاوز ${SandboxTransferPolicy.MAX_FILES}" }
        var total = 0
        for (path in wanted) {
            val bytes = readAllowed(projectId, path)
            total += bytes.size
            require(total <= SandboxTransferPolicy.MAX_TOTAL_BYTES) { "الحجم الإجمالي يتجاوز 4MB" }
            val text = requireNotNull(decodeText(bytes)) { "ملف غير نصي: $path" }
            require(!SandboxTransferPolicy.containsKnownSecret(text)) { "محتوى يشبه سرّاً في: $path — لن يُرسل" }
            files[path] = text
            manifest += SandboxManifestEntry(path, bytes.size, SandboxTransferPolicy.sha256(bytes))
        }

        fun requireToolchain(name: String) =
            require(name in runner.toolchains) { "المشغّل لا يدعم $name (المتاح: ${runner.toolchains.keys.joinToString()})" }

        val command = when (spec.tool) {
            "run_code" -> {
                val code = requireNotNull(spec.code?.takeIf { it.isNotBlank() }) { "لا توجد شيفرة" }
                val (toolchain, entry, run) = when (spec.language) {
                    "python" -> Triple("python", "_aiv0_main.py", "python3 _aiv0_main.py")
                    "java" -> Triple("java", "_aiv0/Main.java", "java _aiv0/Main.java")
                    "kotlin" -> Triple("kotlinc", "_aiv0_main.main.kts", "kotlinc -script _aiv0_main.main.kts")
                    else -> throw IllegalArgumentException("لغة غير مدعومة: ${spec.language}")
                }
                requireToolchain(toolchain)
                require(entry !in files) { "اسم محجوز بين ملفات الإدخال: $entry" }
                files[entry] = code
                run
            }
            "run_tests" -> {
                requireToolchain("python")
                require(manifest.isNotEmpty()) { "حدّد ملفات الاختبار ومصدرها في input_files — لا يُنسخ المشروع تلقائياً." }
                if (spec.target.isBlank()) "python3 -m unittest discover -v" else {
                    require(!spec.target.startsWith("-")) { "هدف اختبار غير صالح" }
                    "python3 -m unittest -v '" + spec.target.replace("'", "'\\''") + "'"
                }
            }
            "run_terminal" -> requireNotNull(spec.command?.takeIf { it.isNotBlank() && '\u0000' !in it }) { "أمر فارغ" }
            else -> throw IllegalArgumentException("أداة غير معروفة: ${spec.tool}")
        }

        val timeoutMs = spec.timeoutMs.coerceAtMost(runner.maxTimeoutMs).coerceIn(1_000L, 70_000L)
        val binding = SandboxTransferPolicy.sha256(
            buildString {
                listOf(
                    spec.tool, command, spec.code?.let { SandboxTransferPolicy.sha256(it) }.orEmpty(),
                    server.id, server.endpointUri, runner.runnerId, runner.backendName, runner.backendVersion,
                    runner.policyDigest, "network=none", timeoutMs.toString()
                ).forEach { append(it.length).append(':').append(it) }
                manifest.sortedBy { it.path }.forEach { append(it.path.length).append(':').append(it.path).append(it.sha256) }
            }
        )

        val preview = spec.code ?: command
        val prompt = buildString {
            appendLine("الوجهة: ${server.endpointUri} — المشغّل الموثوق «${server.name}» (${runner.backendName} ${runner.backendVersion})")
            appendLine("الشيفرة والملفات أدناه تغادر التطبيق إلى هذا المشغّل. عزله مُعلن منه ولا يثبته التطبيق.")
            appendLine(
                "الشبكة: ممنوعة · المهلة: ${timeoutMs / 1000}ث · الذاكرة: ${runner.memoryBytes / MB}MB · " +
                    "العمليات: ${runner.maxProcesses} · القرص: ${runner.maxDiskBytes / MB}MB"
            )
            appendLine("الكتابة داخل الصندوق فقط؛ لا يعود شيء إلى المشروع دون موافقة منفصلة.")
            appendLine("الملفات (${manifest.size}):")
            manifest.forEach { appendLine("• ${it.path} — ${it.sizeBytes} بايت — ${it.sha256.take(12)}") }
            appendLine("---")
            append(preview.take(PREVIEW_CHARS))
            if (preview.length > PREVIEW_CHARS) append("\n… (+${preview.length - PREVIEW_CHARS} محرفاً، مشمولة بالبصمة)")
        }
        return Prepared(SandboxPlan(binding, prompt, manifest), server, command, files, timeoutMs)
    }

    private suspend fun readAllowed(projectId: Long, path: String): ByteArray {
        SandboxTransferPolicy.pathViolation(path)?.let { throw IllegalArgumentException("$it: $path") }
        SandboxTransferPolicy.sensitiveViolation(path)?.let { throw IllegalArgumentException("$it، لا يُرسل: $path") }
        require(storage.realRelativePath(projectId, path) == path) { "روابط الملفات لا تُرسل: $path" }
        val bytes = (storage.readFileBytes(projectId, path) as? Outcome.Success)?.value
        requireNotNull(bytes) { "تعذّرت قراءة الملف: $path" }
        require(bytes.size <= SandboxTransferPolicy.MAX_FILE_BYTES) { "الملف أكبر من 1MB: $path" }
        return bytes
    }

    private companion object {
        const val PREVIEW_CHARS = 1500
        const val MB = 1024 * 1024
    }
}

/** Strict UTF-8 text, or null for binary content. */
internal fun decodeText(bytes: ByteArray): String? =
    if (bytes.any { it == 0.toByte() }) null else runCatching {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    }.getOrNull()
