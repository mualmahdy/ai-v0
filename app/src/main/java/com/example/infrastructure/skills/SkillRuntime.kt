package com.example.infrastructure.skills

import com.example.domain.core.Outcome
import com.example.domain.core.capability.CapabilityType
import com.example.domain.core.execution.ExecutionScope
import com.example.domain.core.storage.StorageFailure
import com.example.domain.core.tools.ToolFailure
import com.example.domain.core.tools.ToolInput
import com.example.domain.core.tools.ToolOutput
import com.example.domain.ports.storage.WorkspaceStoragePort
import com.example.domain.ports.tools.ToolPort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * Executable Skills Runtime implementing real capability execution.
 */
interface ExecutableSkill {
    val skillId: String
    val providedCapabilities: Set<CapabilityType> get() = setOf(CapabilityType.TOOL_EXECUTION)
    suspend fun execute(parameters: Map<String, Any?>): Outcome<String, String>
}

/**
 * Clean Architecture Scaffolding Skill: Generates real directory structure and Kotlin templates in the Workspace.
 *
 * P0 CONVERGENCE: the legacy `defaultProjectId = 1L` constructor fallback
 * was REMOVED. The sandbox project resolves per call from the PINNED
 * [ExecutionScope] first (agent executions) and the [projectIdProvider]
 * second (user-driven paths); when neither yields a bound project the skill
 * fails honestly — there is no construction that can silently re-arm the
 * shared-project cross-workspace data bleed.
 */
class CleanArchitectureScaffolderSkill(
    private val storagePort: WorkspaceStoragePort,
    private val projectIdProvider: () -> Long?
) : ExecutableSkill {
    override val skillId: String = "skill_clean_arch_scaffold"
    override val providedCapabilities: Set<CapabilityType> = setOf(
        CapabilityType.CODE_ENGINEERING,
        CapabilityType.FILE_STORAGE,
        CapabilityType.FILE_WRITE,
        CapabilityType.TOOL_EXECUTION
    )

    override suspend fun execute(parameters: Map<String, Any?>): Outcome<String, String> = withContext(Dispatchers.IO) {

        val moduleName = parameters["moduleName"]?.toString()?.ifBlank { "feature_module" } ?: "feature_module"
        val basePath = "src/main/java/com/example/$moduleName"

        val filesToCreate = mapOf(
            "$basePath/domain/models/DomainModel.kt" to """
                package com.example.$moduleName.domain.models

                data class ${moduleName.replaceFirstChar { it.uppercase() }}Item(
                    val id: String,
                    val name: String,
                    val timestampEpochMs: Long = System.currentTimeMillis()
                )
            """.trimIndent(),

            "$basePath/domain/ports/${moduleName.replaceFirstChar { it.uppercase() }}RepositoryPort.kt" to """
                package com.example.$moduleName.domain.ports

                import com.example.domain.core.Outcome
                import com.example.$moduleName.domain.models.${moduleName.replaceFirstChar { it.uppercase() }}Item

                interface ${moduleName.replaceFirstChar { it.uppercase() }}RepositoryPort {
                    suspend fun fetchItems(): Outcome<List<${moduleName.replaceFirstChar { it.uppercase() }}Item>, String>
                }
            """.trimIndent(),

            "$basePath/application/usecases/Get${moduleName.replaceFirstChar { it.uppercase() }}UseCase.kt" to """
                package com.example.$moduleName.application.usecases

                import com.example.$moduleName.domain.ports.${moduleName.replaceFirstChar { it.uppercase() }}RepositoryPort

                class Get${moduleName.replaceFirstChar { it.uppercase() }}UseCase(
                    private val repository: ${moduleName.replaceFirstChar { it.uppercase() }}RepositoryPort
                ) {
                    suspend operator fun invoke() = repository.fetchItems()
                }
            """.trimIndent()
        )

        var createdCount = 0
        // P0 convergence: resolve the pinned execution scope's project first,
        // then the ACTIVE workspace's own project — never a shared 1L.
        val projectId: Long? =
            coroutineContext[ExecutionScope.Key]?.projectId?.takeIf { it > 0 }
                ?: projectIdProvider()?.takeIf { it > 0 }
        if (projectId == null) {
            return@withContext Outcome.Error(
                "PROJECT_CONTEXT_REQUIRED: لا يوجد مشروع مرتبط بمساحة العمل الحالية — ترفض المهارة إنشاء الملفات بدلاً من الكتابة في مشروع مشترك قديم."
            )
        }
        // RCTEVD §7 (المرحلة السابعة) — HONEST per-file results: every write
        // outcome is recorded; a failed write NEVER hides behind a full
        // Success (previously even 0/3 files written returned "تم بنجاح").
        val writeResults = mutableListOf<Triple<String, Boolean, String>>()
        for ((path, content) in filesToCreate) {
            when (val write = storagePort.writeFile(projectId, path, content)) {
                is Outcome.Success -> {
                    createdCount++
                    writeResults.add(Triple(path, true, ""))
                }
                is Outcome.Degraded -> writeResults.add(
                    Triple(path, false, write.diagnosticMessage.ifBlank { write.reason.userFriendlyLabel })
                )
                is Outcome.Error -> writeResults.add(
                    Triple(
                        path,
                        false,
                        write.diagnosticMessage.ifBlank { write.failure.toString().take(160) }
                    )
                )
            }
        }
        val succeededPaths = writeResults.filter { it.second }.map { it.first }
        val failedEntries = writeResults.filter { !it.second }
        // RCTEVD corrective round: a bare `return` is illegal inside the
        // non-inline withContext lambda (this exact line prevented the whole
        // branch from compiling — the acceptance suites had never compiled);
        // the labeled form returns the honest per-file verdict to the caller.
        return@withContext when {
            createdCount == filesToCreate.size -> Outcome.Success(
                "اكتمل إنشاء هيكل Clean Architecture للوحدة '$moduleName' بنجاح كامل: " +
                    "$createdCount/${filesToCreate.size} ملفاً حُفظ في مساحة العمل (${succeededPaths.joinToString("، ")})."
            )
            createdCount > 0 -> Outcome.Degraded(
                partialValue = "إنشاء جزئي لهيكل Clean Architecture للوحدة '$moduleName': " +
                    "$createdCount/${filesToCreate.size} ملفاً فقط حُفظ. الملفات الفاشلة: " +
                    failedEntries.joinToString("، ") { "${it.first} (${it.third})" },
                reason = com.example.domain.core.DegradedReason.TOOL_WARNING,
                diagnosticMessage = "فشلت كتابة ${failedEntries.size} من ${filesToCreate.size} ملفات — " +
                    "النتيجة جزئية وليست نجاحاً كاملاً."
            )
            else -> Outcome.Error(
                "فشل إنشاء هيكل Clean Architecture للوحدة '$moduleName': فشلت كتابة جميع الملفات — " +
                    failedEntries.joinToString("؛ ") { "${it.first} (${it.third})" },
                diagnosticMessage = "SKILL_SCAFFOLD_ALL_WRITES_FAILED: لم يُحفظ أي ملف — لا نجاح زائف."
            )
        }
    }
}

/**
 * Security Auditor Skill: Real static analysis for secrets, unsafe operations, and policy violations.
 */
class SecurityAuditorSkill : ExecutableSkill {
    override val skillId: String = "skill_code_review_security"
    override val providedCapabilities: Set<CapabilityType> = setOf(
        CapabilityType.SECURITY_AUDIT,
        CapabilityType.CODE_ANALYSIS,
        CapabilityType.TOOL_EXECUTION
    )

    override suspend fun execute(parameters: Map<String, Any?>): Outcome<String, String> = withContext(Dispatchers.Default) {

        val codeOrText = parameters["content"]?.toString() ?: ""
        if (codeOrText.isBlank()) {
            return@withContext Outcome.Error("المحتوى المراد تدقيقه أمنياً فارغ.")
        }

        val findings = mutableListOf<String>()
        var riskScore = 0

        // 1. API Key leakage checks
        val secretPatterns = listOf(
            Regex("""(?i)(api[_-]?key|secret|token|password)\s*[:=]\s*["'][A-Za-z0-9_\-]{8,}["']""") to "كشف محتمل لمفتاح سري أو كلمة مرور (Hardcoded Secret)",
            Regex("""ghp_[A-Za-z0-9]{20,}""") to "مفتاح شخصي مسرب لمنصة GitHub (Personal Access Token)",
            Regex("""AIza[0-9A-Za-z-_]{35}""") to "مفتاح مسرب لخدمات Google Cloud / Firebase API Key",
            Regex("""sk-[A-Za-z0-9]{20,}""") to "مفتاح مسرب لمنصات OpenAI / LLM Endpoints"
        )

        for ((regex, description) in secretPatterns) {
            if (regex.containsMatchIn(codeOrText)) {
                findings.add("⚠️ [حرج] $description")
                riskScore += 40
            }
        }

        // 2. Dangerous functions
        if (codeOrText.contains("Runtime.getRuntime().exec(") || codeOrText.contains("ProcessBuilder(")) {
            findings.add("⚠️ [متوسط] استدعاء أوامر نظام التشغيل مباشرة (Command Execution Risk)")
            riskScore += 25
        }

        if (codeOrText.contains("ALLOW_ALL_HOSTNAME_VERIFIER") || codeOrText.contains("TrustAllCerts")) {
            findings.add("⚠️ [حرج] تعطيل التحقق من شهادات SSL/TLS (Insecure TrustManager)")
            riskScore += 35
        }

        val summary = buildString {
            appendLine("=== تقرير فحص أمني استدلالي محدود (Heuristic Security Scan) ===")
            appendLine("مستوى الخطورة النسبي للأنماط المفحوصة: $riskScore / 100")
            if (findings.isEmpty()) {
                appendLine("ℹ️ لم تطابق الأنماط المفحوصة أي ثغرة معروفة — هذا لا يعني أن الشيفرة آمنة.")
            } else {
                appendLine("الملاحظات المكتشفة (ضمن حدود الأنماط):")
                findings.forEach { appendLine("- $it") }
            }
            appendLine()
            appendLine("حدود هذا الفحص: يعتمد على مطابقة Regex لأنماط نصية معرفة مسبقاً؛ " +
                "لا يغطي الثغرات المنطقية ولا تحليل التبعيات ولا سلاسل الاستغلال خارج مجموعة الأنماط، " +
                "ولا يُعد تدقيقاً أمنياً شاملاً.")
        }

        Outcome.Success(summary)
    }
}
