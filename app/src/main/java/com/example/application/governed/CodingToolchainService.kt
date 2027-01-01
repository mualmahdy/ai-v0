package com.example.application.governed

import com.example.domain.core.Outcome
import com.example.domain.core.security.governance.AdmissionDecision
import com.example.domain.core.security.governance.ToolAdmissionRequest
import com.example.domain.core.security.governance.PrincipalType
import com.example.domain.core.storage.StorageFailure
import com.example.domain.core.tools.ToolDeclaration
import com.example.domain.core.tools.ToolFailure
import com.example.domain.core.tools.ToolInput
import com.example.domain.core.tools.ToolOutput
import com.example.domain.core.tools.ToolParameter
import com.example.domain.core.capability.CapabilityType
import com.example.domain.core.capability.Locality
import com.example.domain.core.capability.NetworkRequirement
import com.example.domain.core.capability.SideEffectClassification
import com.example.domain.core.tools.patch.FilePatchEngine
import com.example.domain.core.tools.patch.FilePatchRequest
import com.example.domain.core.tools.patch.PatchHunk
import com.example.domain.ports.storage.WorkspaceStoragePort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * ============================================================================
 * CodingToolchainService — Phase 1 (Coding Tools + Closed Loop primitives)
 * ============================================================================
 *
 * The governed coding toolchain: every tool executes ONLY through
 * [AdmissionControlService.admit]. There is no direct execution path —
 * `executeTool` refuses to run when admission did not explicitly ALLOW.
 *
 * Tools (risk profiled in AdmissionControlService.defaultRiskProfiles):
 *   list_files / read_file / search_files          (LOW  — read-only)
 *   create_file / apply_patch / write_file         (MEDIUM — mutation, patch preferred)
 *   rename_file                                    (MEDIUM — mutation)
 *   delete_file                                    (HIGH  — destructive)
 *   run_code / run_tests                           (CRITICAL — sandbox required;
 *                                                  HONESTLY unavailable on
 *                                                  Android in-app: admission
 *                                                  denies with
 *                                                  SANDBOX_INSUFFICIENT_ISOLATION
 *                                                  rather than executing
 *                                                  without true isolation)
 */
class CodingToolchainService(
    private val admission: AdmissionControlService,
    private val workspaceStorage: WorkspaceStoragePort,
    /**
     * D-FIW-1 (FIW Stage 5): the isolated-runner integration contract. When
     * wired, `run_code`/`run_tests` submissions ride the REAL port (the
     * honest-unavailable adapter REFUSES with an audit trail; a future real
     * runner executes). Null (tests/legacy) keeps the hardcoded honest
     * refusal — never a fabricated execution either way.
     */
    private val isolatedRunner: com.example.domain.ports.execution.IsolatedExecutionRunnerPort? = null,
    /** Quarantined run outputs; applied only by `apply_run_outputs`. */
    private val runOutputs: com.example.domain.core.security.sandbox.SandboxOutputPort? = null
) {

    /** Declarations of the governed coding tools (schema source of truth). */
    val declarations: Map<String, ToolDeclaration> get() = Companion.declarations

    /**
     * Executes a governed tool call. The admission pipeline runs FIRST and
     * its decision is FINAL: no execution without an explicit ALLOW.
     */
    suspend fun executeTool(
        executionId: String,
        principalId: String,
        principalType: PrincipalType = PrincipalType.AGENT,
        toolName: String,
        arguments: Map<String, Any?>,
        projectId: Long,
        workspaceId: String,
        approvalTokenId: String? = null,
        /** Terminal only. Runs never share a workspace: each run holds exactly its approved files. */
        sandboxSessionKey: String? = null,
        /** The model's tool-call id; sandbox approvals are bound to it. */
        toolCallId: String? = null,
        /** Appends what the runner reported per limit for the run to the tool result (the chat's run card). */
        runFooter: Boolean = true
    ): Outcome<ToolOutput, ToolFailure> = withContext(Dispatchers.Default) {

        // ---- Build the admission request with path arguments -------------
        val pathArgs = extractPathArguments(toolName, arguments)
        val request = ToolAdmissionRequest(
            requestId = "adm_${UUID.randomUUID()}",
            executionId = executionId,
            toolName = toolName,
            arguments = arguments,
            principalType = principalType,
            principalId = principalId,
            workspaceId = workspaceId,
            projectId = projectId,
            pathArguments = pathArgs,
            approvalTokenId = approvalTokenId,
            toolCallId = toolCallId
        )

        // ---- THE ONLY GATE. No bypass. ------------------------------------
        val admissionResult = admission.admit(request)
        if (admissionResult.decision != AdmissionDecision.ALLOWED) {
            return@withContext Outcome.Error(
                ToolFailure.SecurityDenied(
                    ruleName = admissionResult.denyStage?.stageCode
                        ?: if (admissionResult.decision == AdmissionDecision.NEEDS_HUMAN_APPROVAL) "HUMAN_APPROVAL_PENDING" else "ADMISSION_REFUSED",
                    message = admissionResult.denyReason
                        ?: "بانتظار موافقة بشرية: ${admissionResult.approvalRequestId}"
                )
            )
        }

        // ---- Governed execution -------------------------------------------
        executeAdmitted(
            toolName = toolName,
            arguments = arguments,
            projectId = projectId,
            executionId = executionId,
            principalId = principalId,
            workspaceId = workspaceId,
            approvedBinding = admissionResult.sandboxBinding,
            sandboxSessionKey = sandboxSessionKey,
            runId = admissionResult.sandboxRunId,
            runnerId = admissionResult.sandboxRunnerId,
            runnerPolicyDigest = admissionResult.sandboxRunnerPolicyDigest,
            runFooter = runFooter
        )
    }

    private suspend fun executeAdmitted(
        toolName: String,
        arguments: Map<String, Any?>,
        projectId: Long,
        executionId: String = "",
        principalId: String = "",
        workspaceId: String = "",
        approvedBinding: String? = null,
        sandboxSessionKey: String? = null,
        runId: String? = null,
        runnerId: String? = null,
        runnerPolicyDigest: String? = null,
        /** Appends what the runner reported per limit for the run to the tool result (the chat's run card). */
        runFooter: Boolean = true
    ): Outcome<ToolOutput, ToolFailure> {
        return when (toolName) {
            "list_files" -> listFiles(projectId, arguments["sub_directory"]?.toString())
            "read_file" -> readFile(projectId, arguments["path"]?.toString() ?: "")
            "search_files" -> searchFiles(projectId, arguments["query"]?.toString() ?: "", arguments["sub_directory"]?.toString())
            "create_file" -> createFile(projectId, arguments["path"]?.toString() ?: "", arguments["content"]?.toString() ?: "")
            "write_file" -> writeFile(projectId, arguments["path"]?.toString() ?: "", arguments["content"]?.toString() ?: "", arguments["expected_hash"]?.toString())
            "apply_patch" -> applyPatch(projectId, arguments)
            "rename_file" -> renameFile(projectId, arguments["from_path"]?.toString() ?: "", arguments["to_path"]?.toString() ?: "")
            "delete_file" -> deleteFile(projectId, arguments["path"]?.toString() ?: "")
            "apply_run_outputs" -> {
                val outputs = runOutputs
                    ?: return Outcome.Error(ToolFailure.CapabilityUnavailable(toolName, "لا توجد منطقة حجر للمخرجات."))
                val applied = outputs.apply(
                    arguments["run_id"]?.toString().orEmpty(), projectId, workspaceId, principalId, approvedBinding
                )
                applied.fold(
                    onSuccess = { Outcome.Success(ToolOutput(content = it)) },
                    onFailure = { e ->
                        when (e) {
                            is com.example.infrastructure.tools.ApplyException -> Outcome.Error(
                                ToolFailure.InternalExecutionError(e.message.orEmpty()),
                                diagnosticMessage = e.message.orEmpty()
                            )
                            else -> Outcome.Error(ToolFailure.SecurityDenied("RUN_OUTPUTS_REJECTED", e.message.orEmpty()))
                        }
                    }
                )
            }
            "run_code", "run_tests", "run_terminal" -> {
                // D-FIW-1 (FIW Stage 5 + continuation round 2): the submission
                // rides the REAL isolated-runner contract when wired — the
                // honest-unavailable adapter REFUSES pre-execution WITH the
                // audit trail; a future real runner executes here. Never a
                // fabricated success.
                val runner = isolatedRunner
                if (runner != null) {
                    val submission = runner.submit(
                        com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerRequest(
                            runKind = if (toolName == "run_tests") {
                                com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunKind.TEST
                            } else {
                                com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunKind.RUN
                            },
                            workspaceId = workspaceId,
                            projectId = projectId,
                            taskId = arguments["task_id"]?.toString() ?: "",
                            executionId = executionId,
                            // D-FIW-1 continuation fix (§8.2): the DECLARED
                            // input files the caller actually sent — never a
                            // fabricated emptyList when files were declared
                            // (and never invented paths when none were).
                            inputFiles = declaredInputFilesOf(arguments),
                            entryFile = arguments["entry_file"]?.toString()
                                ?: arguments["target"]?.toString() ?: "",
                            environmentSpec = arguments["environment"]?.toString()
                                ?: arguments["language"]?.toString(),
                            timeoutMs = (arguments["timeout_ms"] as? Number)?.toLong() ?: 30_000L,
                            requestedBy = principalId,
                            code = arguments["code"]?.toString().takeIf { toolName == "run_code" },
                            command = arguments["command"]?.toString().takeIf { toolName == "run_terminal" },
                            approvedBinding = approvedBinding,
                            sessionKey = sandboxSessionKey.takeIf { toolName == "run_terminal" },
                            runId = runId,
                            requiredEnforcement = com.example.domain.core.security.sandbox.SandboxProtocol.REQUIRED_ENFORCEMENT.toList(),
                            runnerId = runnerId,
                            runnerPolicyDigest = runnerPolicyDigest
                        )
                    )
                    when (submission) {
                        is com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerSubmission.Accepted ->
                            awaitRun(runner, submission.runId, runFooter)
                        is com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerSubmission.Refused ->
                            Outcome.Error(
                                ToolFailure.CapabilityUnavailable(
                                    capabilityName = toolName,
                                    message = submission.reason
                                )
                            )
                    }
                } else {
                    Outcome.Error(
                        ToolFailure.CapabilityUnavailable(
                            capabilityName = toolName,
                            message = "التنفيذ الحقيقي غير متاح: يتطلب عزلاً حقيقياً على مستوى العملية لا يوفره تشغيل داخل التطبيق. " +
                                "الرفض صريح — لا محاكاة ولا نجاح زائف."
                        )
                    )
                }
            }
            else -> Outcome.Error(ToolFailure.InternalExecutionError("أداة غير معروفة: $toolName"))
        }
    }

    /** Follows one accepted run to its terminal event; non-zero exit is a failure the model must see. */
    private suspend fun awaitRun(
        runner: com.example.domain.ports.execution.IsolatedExecutionRunnerPort,
        runId: String,
        runFooter: Boolean
    ): Outcome<ToolOutput, ToolFailure> {
        val log = StringBuilder()
        var result: Outcome<ToolOutput, ToolFailure>? = null
        fun failure(message: String) = Outcome.Error(
            ToolFailure.InternalExecutionError("$message\n$log".trimEnd()),
            diagnosticMessage = "$message\n$log".trimEnd()
        )
        try {
        runner.events(runId).collect { event ->
            when (event) {
                is com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerEvent.LogLine ->
                    log.appendLine(event.line)
                is com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerEvent.Completed ->
                    result = Outcome.Success(
                        ToolOutput(
                            content = log.toString().trimEnd() + if (event.outputFiles.isEmpty()) "" else
                                "\n\nملفات ناتجة في الحجر (لم تُطبَّق): ${event.outputFiles.joinToString()}\n" +
                                    "لتطبيقها استدعِ apply_run_outputs مع run_id=$runId"
                        )
                    )
                is com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerEvent.Failed ->
                    result = Outcome.Error(
                        ToolFailure.InternalExecutionError("${event.message}\n$log".trimEnd()),
                        diagnosticMessage = "${event.message}\n$log".trimEnd()
                    )
                is com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerEvent.TimedOut ->
                    result = Outcome.Error(
                        ToolFailure.ExecutionTimeout(event.timeoutMs),
                        diagnosticMessage = "انتهت مهلة التشغيل.\n$log".trimEnd()
                    )
                is com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerEvent.Cancelled ->
                    result = failure("أُلغي التشغيل.")
                is com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerEvent.ResourceLimit ->
                    result = failure("أوقف المشغّل الأمر لتجاوزه حد الموارد: ${event.limit}")
                is com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerEvent.StatusUpdate -> Unit
                is com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunnerEvent.CancelRequested ->
                    log.appendLine("[طُلب الإلغاء — يجري إيقاف شجرة العمليات]")
            }
        }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // The user stopped the execution: stop the command too (this run's id only).
            withContext(kotlinx.coroutines.NonCancellable) { runner.cancel(runId) }
            throw e
        }
        val outcome = result ?: return Outcome.Error(ToolFailure.InternalExecutionError("انتهى المشغّل دون نتيجة نهائية — لا يُفترض النجاح."))
        // The run card footer: runner, state and every limit as the runner reported it for THIS run.
        val footer = if (runFooter) runFooter(runner, runId) else null
            ?: return outcome
        return when (outcome) {
            is Outcome.Success -> Outcome.Success(outcome.value.let { it.copy(content = it.content + "\n\n" + footer) })
            // The failure keeps its category; only its diagnostic text gains the run facts.
            is Outcome.Error -> outcome.copy(diagnosticMessage = outcome.diagnosticMessage.ifBlank { outcome.failure.toString() } + "\n\n" + footer)
            is Outcome.Degraded -> outcome
        }
    }

    /** What the runner reported about the run, or null when the runner kept no status for it. */
    private suspend fun runFooter(runner: com.example.domain.ports.execution.IsolatedExecutionRunnerPort, runId: String): String? {
        val view = runner.status(runId)?.let { it.toRunView() } ?: return null
        val card = SandboxRunCards.of(
            view = view, runner = null,
            trust = if (view.runnerId != null) SandboxRunCard.Trust.VERIFIED else SandboxRunCard.Trust.NO_RUNNER,
            trustReason = null, waitingForApproval = false
        )
        return SandboxRunCards.summary(card) + (SandboxRunCards.problem(card)?.let { "\n$it" } ?: "")
    }

    // ---------------------- Tool implementations (REAL) ------------------ //

    private suspend fun listFiles(projectId: Long, subDirectory: String?): Outcome<ToolOutput, ToolFailure> {
        return when (val r = workspaceStorage.listFiles(projectId, subDirectory)) {
            is Outcome.Success -> Outcome.Success(
                ToolOutput(content = r.value.joinToString("\n") { it.relativePath })
            )
            is Outcome.Degraded -> Outcome.Degraded(
                partialValue = r.partialValue?.let { list -> ToolOutput(list.joinToString("\n") { it.relativePath }) },
                reason = r.reason,
                diagnosticMessage = r.diagnosticMessage,
                underlyingFailure = null
            )
            is Outcome.Error -> Outcome.Error(mapStorageFailure(r.failure, subDirectory ?: ""))
        }
    }

    private suspend fun readFile(projectId: Long, path: String): Outcome<ToolOutput, ToolFailure> {
        return when (val r = workspaceStorage.readFile(projectId, path)) {
            is Outcome.Success -> Outcome.Success(ToolOutput(content = r.value))
            is Outcome.Degraded -> Outcome.Degraded(
                partialValue = r.partialValue?.let { ToolOutput(it) },
                reason = r.reason,
                diagnosticMessage = r.diagnosticMessage
            )
            is Outcome.Error -> Outcome.Error(mapStorageFailure(r.failure, path))
        }
    }

    private suspend fun searchFiles(
        projectId: Long,
        query: String,
        subDirectory: String?
    ): Outcome<ToolOutput, ToolFailure> {
        if (query.isBlank()) {
            return Outcome.Error(ToolFailure.InvalidParameters(listOf("query"), "الاستعلام فارغ."))
        }
        val listing = when (val l = workspaceStorage.listFiles(projectId, subDirectory)) {
            is Outcome.Success -> l.value
            is Outcome.Degraded -> l.partialValue ?: emptyList()
            is Outcome.Error -> return Outcome.Error(mapStorageFailure(l.failure, subDirectory ?: ""))
        }
        val hits = mutableListOf<String>()
        for (entry in listing) {
            val read = workspaceStorage.readFile(projectId, entry.relativePath)
            val content = (read as? Outcome.Success)?.value ?: continue
            content.lineSequence().forEachIndexed { index, line ->
                if (line.contains(query, ignoreCase = true)) {
                    hits += "${entry.relativePath}:${index + 1}: ${line.trim().take(120)}"
                }
            }
        }
        return Outcome.Success(ToolOutput(content = if (hits.isEmpty()) "لا نتائج." else hits.take(200).joinToString("\n")))
    }

    private suspend fun createFile(projectId: Long, path: String, content: String): Outcome<ToolOutput, ToolFailure> {
        if (workspaceStorage.fileExists(projectId, path)) {
            return Outcome.Error(ToolFailure.InvalidParameters(listOf("path"), "الملف موجود بالفعل — استخدم apply_patch للتعديل."))
        }
        return when (val r = workspaceStorage.writeFile(projectId, path, content)) {
            is Outcome.Success -> Outcome.Success(ToolOutput(content = "تم إنشاء $path (${content.length} حرفاً)."))
            is Outcome.Degraded -> Outcome.Degraded(
                partialValue = ToolOutput("تم إنشاء $path مع تنبيه."),
                reason = r.reason, diagnosticMessage = r.diagnosticMessage
            )
            is Outcome.Error -> Outcome.Error(mapStorageFailure(r.failure, path))
        }
    }

    private suspend fun writeFile(
        projectId: Long,
        path: String,
        content: String,
        expectedHash: String?
    ): Outcome<ToolOutput, ToolFailure> {
        // Optimistic concurrency: verify expected hash BEFORE overwriting.
        if (expectedHash != null) {
            val current = when (val r = workspaceStorage.readFile(projectId, path)) {
                is Outcome.Success -> r.value
                is Outcome.Error -> return Outcome.Error(mapStorageFailure(r.failure, path))
                is Outcome.Degraded -> r.partialValue ?: return Outcome.Error(
                    ToolFailure.InternalExecutionError("تعذر التحقق من المحتوى الحالي قبل الكتابة.")
                )
            }
            val actual = FilePatchEngine.sha256Hex(current)
            if (!actual.equals(expectedHash, ignoreCase = true)) {
                return Outcome.Error(
                    ToolFailure.SecurityDenied(
                        ruleName = "OPTIMISTIC_CONCURRENCY_CONFLICT",
                        message = "المحتوى تغيّر منذ آخر قراءة (توقّع $expectedHash ووُجد $actual). الكتابة الصامتة فوق تعديل متزامن ممنوعة."
                    )
                )
            }
        }
        return when (val r = workspaceStorage.writeFile(projectId, path, content)) {
            is Outcome.Success -> Outcome.Success(
                ToolOutput(
                    content = "تمت كتابة $path (${content.length} حرفاً).",
                    attributes = mapOf("newHash" to FilePatchEngine.sha256Hex(content))
                )
            )
            is Outcome.Degraded -> Outcome.Degraded(
                partialValue = ToolOutput("تمت كتابة $path مع تنبيه."),
                reason = r.reason, diagnosticMessage = r.diagnosticMessage
            )
            is Outcome.Error -> Outcome.Error(mapStorageFailure(r.failure, path))
        }
    }

    private suspend fun applyPatch(projectId: Long, arguments: Map<String, Any?>): Outcome<ToolOutput, ToolFailure> {
        val path = arguments["path"]?.toString() ?: return Outcome.Error(
            ToolFailure.InvalidParameters(listOf("path"), "مسار الرقعة مفقود.")
        )
        @Suppress("UNCHECKED_CAST")
        val rawHunks = arguments["hunks"] as? List<Map<String, Any?>>
            ?: return Outcome.Error(ToolFailure.InvalidParameters(listOf("hunks"), "الرُقع مفقودة أو ليست قائمة."))
        val hunks = rawHunks.mapNotNull { raw ->
            val expect = raw["expect"]?.toString()
            val replaceWith = raw["replaceWith"]?.toString() ?: ""
            if (expect.isNullOrEmpty()) null else PatchHunk(expect, replaceWith)
        }
        if (hunks.isEmpty()) {
            return Outcome.Error(ToolFailure.InvalidParameters(listOf("hunks"), "لا رُقع صالحة."))
        }

        val current = when (val r = workspaceStorage.readFile(projectId, path)) {
            is Outcome.Success -> r.value
            is Outcome.Error -> if ((r.failure as? StorageFailure.FileNotFound) != null) null else return Outcome.Error(mapStorageFailure(r.failure, path))
            is Outcome.Degraded -> r.partialValue ?: return Outcome.Error(
                ToolFailure.InternalExecutionError("تعذر قراءة الملف قبل تطبيق الرقعة.")
            )
        }

        val patchRequest = FilePatchRequest(
            relativePath = path,
            hunks = hunks,
            expectedContentHash = arguments["expected_hash"]?.toString(),
            createIfMissing = current == null
        )
        val result = FilePatchEngine.apply(patchRequest, current)
        if (!result.isFullyApplied) {
            val reason = result.hunksRejected.joinToString("; ") { it.toString() }
            return Outcome.Error(ToolFailure.SecurityDenied(ruleName = "PATCH_REJECTED", message = reason))
        }
        return when (val w = workspaceStorage.writeFile(projectId, path, result.resultingContent)) {
            is Outcome.Success -> Outcome.Success(
                ToolOutput(
                    content = "تم تطبيق ${result.appliedHunks} رقعة على $path.",
                    attributes = mapOf("newHash" to result.resultingContentHash)
                )
            )
            is Outcome.Degraded -> Outcome.Degraded(
                partialValue = ToolOutput("تم تطبيق الرقعة مع تنبيه كتابة."),
                reason = w.reason, diagnosticMessage = w.diagnosticMessage
            )
            is Outcome.Error -> Outcome.Error(mapStorageFailure(w.failure, path))
        }
    }

    private suspend fun renameFile(projectId: Long, fromPath: String, toPath: String): Outcome<ToolOutput, ToolFailure> {
        if (fromPath == toPath) return Outcome.Error(
            ToolFailure.InvalidParameters(listOf("from_path", "to_path"), "المساران متطابقان.")
        )
        if (!workspaceStorage.fileExists(projectId, fromPath)) {
            return Outcome.Error(ToolFailure.PermissionDenied(fromPath, "المصدر غير موجود."))
        }
        if (workspaceStorage.fileExists(projectId, toPath)) {
            return Outcome.Error(
                ToolFailure.SecurityDenied(
                    ruleName = "RENAME_DESTINATION_EXISTS",
                    message = "الوجهة موجودة؛ الرفض بدل الكتابة فوقها."
                )
            )
        }
        // FIW Stage 2 (the binary-corruption fix): the rename is a BYTE-EXACT
        // move on the storage layer (renameTo with a stream-copy fallback).
        // The previous readText→writeText→delete round trip silently
        // corrupted every binary file (an image artifact "renamed" through
        // this tool arrived as UTF-8-replacement garbage).
        return when (val r = workspaceStorage.moveFile(projectId, fromPath, toPath)) {
            is Outcome.Success -> Outcome.Success(ToolOutput(content = "تم النقل من $fromPath إلى $toPath."))
            is Outcome.Error -> Outcome.Error(mapStorageFailure(r.failure, toPath))
            is Outcome.Degraded -> Outcome.Degraded(
                partialValue = ToolOutput("تم النقل إلى $toPath مع تحذير: ${r.diagnosticMessage}"),
                reason = com.example.domain.core.DegradedReason.UNKNOWN_DEGRADATION,
                diagnosticMessage = r.diagnosticMessage
            )
        }
    }

    private suspend fun deleteFile(projectId: Long, path: String): Outcome<ToolOutput, ToolFailure> {
        return when (val r = workspaceStorage.deleteFile(projectId, path)) {
            is Outcome.Success -> Outcome.Success(ToolOutput(content = "تم حذف $path."))
            is Outcome.Degraded -> Outcome.Degraded(
                partialValue = ToolOutput("حُذف $path مع تنبيه."),
                reason = r.reason, diagnosticMessage = r.diagnosticMessage
            )
            is Outcome.Error -> Outcome.Error(mapStorageFailure(r.failure, path))
        }
    }

    private fun extractPathArguments(toolName: String, arguments: Map<String, Any?>): List<String> = when (toolName) {
        "read_file", "create_file", "write_file", "apply_patch", "delete_file" ->
            listOfNotNull(arguments["path"]?.toString())
        "rename_file" -> listOfNotNull(
            arguments["from_path"]?.toString(),
            arguments["to_path"]?.toString()
        )
        "list_files", "search_files" -> listOfNotNull(arguments["sub_directory"]?.toString())
        else -> emptyList()
    }

    private fun mapStorageFailure(failure: StorageFailure, path: String): ToolFailure = when (failure) {
        is StorageFailure.FileNotFound -> ToolFailure.PermissionDenied(path, "الملف غير موجود.")
        is StorageFailure.AccessDenied -> ToolFailure.SecurityDenied("STORAGE_ACCESS_DENIED", failure.toString())
        is StorageFailure.DiskSpaceExceeded -> ToolFailure.InternalExecutionError("مساحة القرص غير كافية.")
        is StorageFailure.ReadWriteError -> ToolFailure.InternalExecutionError(failure.message)
        is StorageFailure.CorruptedData -> ToolFailure.InternalExecutionError(failure.message)
    }

    companion object {
        // Initialized BEFORE [declarations], which reads them.
        /** Driven by the user only; never advertised to a model. */
        val USER_ONLY_TOOLS: Set<String> = setOf("run_terminal")

        private val inputFilesParam = ToolParameter(
            "input_files", "array",
            "المسارات النسبية للملفات التي تُنسخ إلى المشغّل. لا يُنسخ غيرها.",
            isRequired = false, itemType = "string"
        )

        /** Static declaration registry so admission can resolve schemas
         *  without constructing the (circularly dependent) service. */
        val declarations: Map<String, ToolDeclaration> = buildDeclarations()

        /**
         * D-FIW-1 continuation (§8.2): the input files the caller ACTUALLY
         * declared — the `input_files`/`files` list argument when sent (any
         * list of strings), else an honest EMPTY list (the tool's schema
         * declares no required file set today; a fabricated path would be
         * worse than the honest empty contract). Only REAL caller values
         * ride the request — never invented ones.
         */
        fun declaredInputFilesOf(arguments: Map<String, Any?>): List<String> {
            val raw = arguments["input_files"] ?: arguments["files"] ?: return emptyList()
            return when (raw) {
                is List<*> -> raw.mapNotNull { it?.toString()?.takeIf(String::isNotBlank) }
                else -> emptyList()
            }
        }

        private fun buildDeclarations(): Map<String, ToolDeclaration> {
            val pathParam = ToolParameter("path", "string", "المسار النسبي داخل مساحة العمل", isRequired = true)
            return mapOf(
                "list_files" to ToolDeclaration(
                    name = "list_files",
                    description = "يسرد الملفات ضمن مجلد في مساحة العمل.",
                    parameters = listOf(ToolParameter("sub_directory", "string", "مجلد فرعي اختياري", isRequired = false)),
                    networkRequirement = NetworkRequirement.LOCAL_ONLY,
                    sideEffects = SideEffectClassification.READ_ONLY,
                    providedCapabilities = setOf(CapabilityType.FILE_READ),
                    locality = Locality.LOCAL_ON_DEVICE
                ),
                "read_file" to ToolDeclaration(
                    name = "read_file",
                    description = "يقرأ محتوى ملف نصي من مساحة العمل.",
                    parameters = listOf(pathParam),
                    networkRequirement = NetworkRequirement.LOCAL_ONLY,
                    sideEffects = SideEffectClassification.READ_ONLY,
                    providedCapabilities = setOf(CapabilityType.FILE_READ),
                    locality = Locality.LOCAL_ON_DEVICE
                ),
                "search_files" to ToolDeclaration(
                    name = "search_files",
                    description = "يبحث نصياً في ملفات مساحة العمل عن استعلام.",
                    parameters = listOf(
                        ToolParameter("query", "string", "نص البحث", isRequired = true),
                        ToolParameter("sub_directory", "string", "مجلد فرعي اختياري", isRequired = false)
                    ),
                    networkRequirement = NetworkRequirement.LOCAL_ONLY,
                    sideEffects = SideEffectClassification.READ_ONLY,
                    providedCapabilities = setOf(CapabilityType.FILE_READ),
                    locality = Locality.LOCAL_ON_DEVICE
                ),
                "create_file" to ToolDeclaration(
                    name = "create_file",
                    description = "ينشئ ملفاً جديداً بمحتوى (يفشل إذا كان موجوداً).",
                    parameters = listOf(pathParam, ToolParameter("content", "string", "المحتوى", isRequired = true)),
                    networkRequirement = NetworkRequirement.LOCAL_ONLY,
                    sideEffects = SideEffectClassification.IDEMPOTENT,
                    providedCapabilities = setOf(CapabilityType.FILE_WRITE),
                    locality = Locality.LOCAL_ON_DEVICE
                ),
                "write_file" to ToolDeclaration(
                    name = "write_file",
                    description = "يكتب محتوى ملف موجوداً (كتابة كاملة).",
                    parameters = listOf(
                        pathParam,
                        ToolParameter("content", "string", "المحتوى الجديد", isRequired = true),
                        ToolParameter("expected_hash", "string", "هاش المحتوى المتوقع لمنع الكتابة فوق تعديل متزامن", isRequired = false)
                    ),
                    networkRequirement = NetworkRequirement.LOCAL_ONLY,
                    sideEffects = SideEffectClassification.STATE_MUTATION,
                    providedCapabilities = setOf(CapabilityType.FILE_WRITE),
                    locality = Locality.LOCAL_ON_DEVICE
                ),
                "apply_patch" to ToolDeclaration(
                    name = "apply_patch",
                    description = "الأداة المفضلة للتعديل: رقع ذرّية موجهة بالسياق مع تحقق تزامني.",
                    parameters = listOf(
                        pathParam,
                        ToolParameter(
                            "hunks", "array", "قائمة الرُقع [{expect, replaceWith}]",
                            isRequired = true,
                            itemType = "object",
                            itemProperties = listOf(
                                ToolParameter(
                                    "expect", "string",
                                    "النص الحالي الذي يجب أن يظهر مرة واحدة بالضبط (فارغ = إدراج في ملف جديد)",
                                    isRequired = true
                                ),
                                ToolParameter(
                                    "replaceWith", "string",
                                    "النص البديل الذي يحل محل expect",
                                    isRequired = true
                                )
                            )
                        ),
                        ToolParameter("expected_hash", "string", "هاش المحتوى المتوقع (تزامن تفاؤلي)", isRequired = false)
                    ),
                    networkRequirement = NetworkRequirement.LOCAL_ONLY,
                    sideEffects = SideEffectClassification.STATE_MUTATION,
                    providedCapabilities = setOf(CapabilityType.FILE_WRITE),
                    locality = Locality.LOCAL_ON_DEVICE
                ),
                "rename_file" to ToolDeclaration(
                    name = "rename_file",
                    description = "يعيد تسمية/نقل ملف داخل مساحة العمل.",
                    parameters = listOf(
                        ToolParameter("from_path", "string", "المسار الحالي", isRequired = true),
                        ToolParameter("to_path", "string", "المسار الجديد", isRequired = true)
                    ),
                    networkRequirement = NetworkRequirement.LOCAL_ONLY,
                    sideEffects = SideEffectClassification.STATE_MUTATION,
                    providedCapabilities = setOf(CapabilityType.FILE_WRITE),
                    locality = Locality.LOCAL_ON_DEVICE
                ),
                "delete_file" to ToolDeclaration(
                    name = "delete_file",
                    description = "يحذف ملفاً من مساحة العمل (تدميري).",
                    parameters = listOf(pathParam),
                    networkRequirement = NetworkRequirement.LOCAL_ONLY,
                    sideEffects = SideEffectClassification.IRREVERSIBLE,
                    isSensitive = true,
                    requiresHumanConsent = true,
                    providedCapabilities = setOf(CapabilityType.FILE_WRITE),
                    locality = Locality.LOCAL_ON_DEVICE
                ),
                "run_code" to ToolDeclaration(
                    name = "run_code",
                    description = "ينفّذ شيفرة في المشغّل المعزول الموثوق، بلا شبكة. يرى فقط الملفات المذكورة في input_files.",
                    parameters = listOf(
                        ToolParameter("language", "string", "لغة الشيفرة", isRequired = true, enumValues = listOf("kotlin", "java", "python")),
                        ToolParameter("code", "string", "الشيفرة المراد تنفيذها", isRequired = true),
                        inputFilesParam
                    ),
                    networkRequirement = NetworkRequirement.LOCAL_ONLY,
                    sideEffects = SideEffectClassification.IRREVERSIBLE,
                    isSensitive = true,
                    requiresHumanConsent = true,
                    providedCapabilities = setOf(CapabilityType.SHELL_EXECUTION),
                    locality = Locality.LOCAL_ON_DEVICE
                ),
                "run_tests" to ToolDeclaration(
                    name = "run_tests",
                    description = "يشغّل اختبارات Python (unittest) فقط، في المشغّل الموثوق. اذكر ملفات الاختبار ومصدرها في input_files.",
                    parameters = listOf(
                        ToolParameter("target", "string", "هدف الاختبارات", isRequired = false),
                        inputFilesParam.copy(isRequired = true)
                    ),
                    networkRequirement = NetworkRequirement.LOCAL_ONLY,
                    sideEffects = SideEffectClassification.IRREVERSIBLE,
                    isSensitive = true,
                    requiresHumanConsent = true,
                    // RCTEVD §4.4 — تشغيل الاختبارات يثبت TEST_EXECUTION
                    // (وليس SHELL_EXECUTION العام)؛ تظل غير متاحة بصدق حتى
                    // يوجد مشغّل معزول حقيقي.
                    providedCapabilities = setOf(CapabilityType.TEST_EXECUTION),
                    locality = Locality.LOCAL_ON_DEVICE
                ),
                "run_terminal" to ToolDeclaration(
                    name = "run_terminal",
                    description = "أمر يكتبه المستخدم في الطرفية المعزولة.",
                    parameters = listOf(ToolParameter("command", "string", "الأمر", isRequired = true), inputFilesParam),
                    networkRequirement = NetworkRequirement.LOCAL_ONLY,
                    sideEffects = SideEffectClassification.IRREVERSIBLE,
                    isSensitive = true,
                    requiresHumanConsent = true,
                    providedCapabilities = setOf(CapabilityType.SHELL_EXECUTION),
                    locality = Locality.LOCAL_ON_DEVICE
                ),
                "apply_run_outputs" to ToolDeclaration(
                    name = "apply_run_outputs",
                    description = "يطبّق على المشروع الملفات التي أنتجها تشغيل سابق وبقيت في الحجر.",
                    parameters = listOf(ToolParameter("run_id", "string", "معرّف التشغيل", isRequired = true)),
                    networkRequirement = NetworkRequirement.LOCAL_ONLY,
                    sideEffects = SideEffectClassification.STATE_MUTATION,
                    isSensitive = true,
                    requiresHumanConsent = true,
                    providedCapabilities = setOf(CapabilityType.FILE_WRITE),
                    locality = Locality.LOCAL_ON_DEVICE
                )
            )
        }
    }
}
