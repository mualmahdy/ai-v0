package com.example.application.governed

import com.example.domain.core.security.sandbox.SandboxApprovalScope
import com.example.domain.ports.governed.AdmissionAuditPort
import com.example.domain.core.security.governance.ApprovalResolution
import com.example.domain.ports.governed.HumanApprovalRequest
import com.example.domain.ports.governed.HumanApprovalStorePort
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * ============================================================================
 * HumanApprovalGate — Phase 1 (+ contract AI-V0-SEC-SBX-02 §A6 scope binding)
 * ============================================================================
 *
 * Explicit human-in-the-loop consent for high-risk admissions.
 *  - Approval requests are DURABLE (via [HumanApprovalStorePort]).
 *  - An approval is a ONE-SHOT token: consuming it satisfies exactly one
 *    admission — replay is impossible (the store's mark-consumed is a compare-and-set).
 *  - Requests EXPIRE (TTL) instead of blocking forever.
 *  - Nothing in the pipeline may self-approve (the actor resolving an
 *    approval must be a user identity: resolution APIs require a non-blank resolvedBy).
 *  - A sandbox approval is bound to its full [SandboxApprovalScope] (principal, workspace,
 *    project, execution, tool call, run, runner, policy, content, manifest, limits). The token
 *    is consumed only when the presenting request matches EVERY bound field: it cannot move
 *    between workspaces, projects, tools, principals, runs or contents.
 *  - A tool call may AWAIT the decision inside its own execution ([awaitDecision]) instead of
 *    failing and re-running the model; the lifecycle (requested / approved / rejected / expired /
 *    consumed / consume-refused / cancelled) is written to the audit sink.
 */
class HumanApprovalGate(
    private val store: HumanApprovalStorePort,
    private val clock: () -> Long = System::currentTimeMillis,
    private val audit: AdmissionAuditPort? = null
) {

    // Content hash of approvals requested before the scope model (unbound tools). Deliberately
    // volatile: after process death the content can no longer be verified, so the approval is unusable.
    private val bindings = ConcurrentHashMap<String, String>()

    // The full scope of sandbox approvals, for the prompt and the consume-time comparison.
    private val scopes = ConcurrentHashMap<String, SandboxApprovalScope>()

    // approvalId -> toolName: a paused execution's approved token that its retry may use once.
    // Keyed by approval id (never by tool name alone): two approvals for the same tool never mix.
    private val armed = ConcurrentHashMap<String, String>()

    // Decisions awaited inside a running tool call.
    private val waiters = ConcurrentHashMap<String, CompletableDeferred<ApprovalResolution>>()

    /**
     * Synchronous on purpose: the retry is armed before the execution that needs it is launched.
     * Resolution, expiry, binding and scope are all verified again when the token is consumed.
     */
    fun armRetry(approvalId: String, toolName: String) {
        armed[approvalId] = toolName
    }

    /** An armed, still usable approval for exactly this tool and content, or null. */
    suspend fun armedApprovalFor(toolName: String, binding: String): String? {
        for ((id, armedTool) in armed) {
            if (armedTool != toolName || !isBoundTo(id, binding)) continue
            if (usable(id)) return id
        }
        return null
    }

    private suspend fun usable(id: String): Boolean {
        val request = store.find(id) ?: return false
        return request.resolution == ApprovalResolution.APPROVED &&
            request.expiresAtEpochMs >= clock() && !store.isTokenConsumed(id)
    }

    fun isBoundTo(approvalId: String, binding: String): Boolean = bindings[approvalId] == binding

    fun scopeOf(approvalId: String): SandboxApprovalScope? = scopes[approvalId]

    suspend fun find(approvalId: String): HumanApprovalRequest? = store.find(approvalId)

    /** The pending request for (execution, tool) if it exists, whatever its content. */
    suspend fun pendingScopeFor(executionId: String, toolName: String): SandboxApprovalScope? =
        store.findPendingFor(executionId, toolName)?.let { scopes[it.approvalId] }

    suspend fun requestApproval(
        executionId: String,
        toolName: String,
        riskLevel: String,
        prompt: String,
        justification: String,
        ttlMs: Long = HumanApprovalRequest.DEFAULT_TTL_MS,
        binding: String? = null,
        scope: SandboxApprovalScope? = null
    ): HumanApprovalRequest {
        require(scope == null || scope.executionId == executionId && scope.toolName == toolName) {
            "نطاق الموافقة يجب أن يخص التنفيذ والأداة نفسيهما."
        }
        // Re-use a still-pending request for the same (execution, tool) instead of stacking duplicates —
        // but only when it asks for exactly the same content and scope.
        val existing = store.findPendingFor(executionId, toolName)
        if (existing != null && existing.expiresAtEpochMs > clock()) {
            val sameContent = binding == null || isBoundTo(existing.approvalId, binding)
            val sameScope = scope == null || scopes[existing.approvalId] == scope
            if (sameContent && sameScope) return existing
            store.resolve(existing.approvalId, ApprovalResolution.REJECTED, "system:content-changed")
            record(existing, "APPROVAL_SUPERSEDED", "طلب جديد بمحتوى أو نطاق مختلف")
        }
        val request = HumanApprovalRequest(
            approvalId = "apr_${UUID.randomUUID()}",
            executionId = executionId,
            toolName = toolName,
            riskLevel = riskLevel,
            prompt = prompt,
            justification = justification,
            requestedAtEpochMs = clock(),
            expiresAtEpochMs = clock() + ttlMs,
            principalId = scope?.principalId,
            workspaceId = scope?.workspaceId,
            projectId = scope?.projectId,
            toolCallId = scope?.toolCallId,
            runId = scope?.runId,
            runnerId = scope?.runnerId,
            runnerPolicyDigest = scope?.runnerPolicyDigest,
            contentBinding = scope?.contentBinding ?: binding,
            manifestDigest = scope?.manifestDigest,
            resourceLimits = scope?.resourceLimits
        )
        if (binding != null) bindings[request.approvalId] = binding
        if (scope != null) scopes[request.approvalId] = scope
        waiters[request.approvalId] = CompletableDeferred()
        val created = store.create(request)
        record(created, "APPROVAL_REQUESTED", "طُلب قرار المستخدم")
        return created
    }

    /** User approves. The token remains valid until consumed ONCE. */
    suspend fun approve(approvalId: String, resolvedBy: String): ApprovalResolution {
        require(resolvedBy.isNotBlank()) { "المُوافق يجب أن يكون هوية مستخدم حقيقية وغير فارغة." }
        return resolveInternal(approvalId, ApprovalResolution.APPROVED, resolvedBy)
    }

    suspend fun reject(approvalId: String, resolvedBy: String): ApprovalResolution {
        require(resolvedBy.isNotBlank()) { "الرافض يجب أن يكون هوية مستخدم حقيقية وغير فارغة." }
        return resolveInternal(approvalId, ApprovalResolution.REJECTED, resolvedBy)
    }

    /** Ends a pending request on behalf of the system (execution cancelled, content superseded). */
    suspend fun cancel(approvalId: String, reason: String): ApprovalResolution =
        resolveInternal(approvalId, ApprovalResolution.REJECTED, "system:$reason")

    /**
     * Suspends until [approvalId] is resolved or expires; resolves it as EXPIRED on timeout.
     * The caller's cancellation propagates unchanged (it cancels the wait, not the request).
     */
    suspend fun awaitDecision(approvalId: String): ApprovalResolution {
        while (true) {
            val request = store.find(approvalId) ?: return ApprovalResolution.EXPIRED
            if (request.resolution != ApprovalResolution.PENDING) return request.resolution
            val remaining = request.expiresAtEpochMs - clock()
            if (remaining <= 0) {
                store.resolve(approvalId, ApprovalResolution.EXPIRED, "system:ttl")
                record(request, "APPROVAL_EXPIRED", "انتهت المهلة دون قرار")
                return ApprovalResolution.EXPIRED
            }
            val waiter = waiters.getOrPut(approvalId) { CompletableDeferred() }
            val decided = withTimeoutOrNull(remaining.coerceAtMost(1_000L)) { waiter.await() }
            if (decided != null) return decided
        }
    }

    /**
     * Validates that [approvalId] is a usable APPROVED token for exactly (executionId, toolName,
     * [binding], [scope]) and CONSUMES it atomically. Every bound field must match; a mismatch is
     * audited and refuses the consumption.
     */
    suspend fun tryConsumeToken(
        approvalId: String,
        executionId: String,
        toolName: String,
        binding: String? = null,
        scope: SandboxApprovalScope? = null
    ): Boolean {
        if (binding != null && !isBoundTo(approvalId, binding)) return refuse(approvalId, "content-binding")
        if (scope != null && scopes[approvalId] != scope) return refuse(approvalId, "scope")
        val request = store.find(approvalId) ?: return false
        if (request.toolName != toolName) return refuse(approvalId, "tool")
        val armedForRetry = armed[approvalId] == toolName
        // A bound approval lives in exactly one execution; only a legacy (unbound) retry token may cross ids.
        if (request.executionId != executionId && !(armedForRetry && scope == null)) return refuse(approvalId, "execution")
        if (request.resolution != ApprovalResolution.APPROVED) return refuse(approvalId, "not-approved")
        if (scope != null && !matchesScope(request, scope)) return refuse(approvalId, "scope-fields")
        if (store.isTokenConsumed(approvalId)) return refuse(approvalId, "consumed")
        if (request.expiresAtEpochMs < clock()) {
            store.resolve(approvalId, ApprovalResolution.EXPIRED, "system:ttl")
            record(request, "APPROVAL_EXPIRED", "انتهت المهلة قبل الاستهلاك")
            return false
        }
        val consumed = store.markTokenConsumed(approvalId)
        if (!consumed) return refuse(approvalId, "consumed-race")
        armed.remove(approvalId)
        bindings.remove(approvalId)
        scopes.remove(approvalId)
        waiters.remove(approvalId)
        record(request, "APPROVAL_CONSUMED", "استُهلك الرمز لمرة واحدة", mapOf(
            "consumedByExecution" to executionId, "consumedByTool" to toolName, "runId" to (scope?.runId ?: request.runId.orEmpty()),
            "toolCallId" to (scope?.toolCallId ?: request.toolCallId.orEmpty()), "contentBinding" to (scope?.contentBinding ?: binding.orEmpty())
        ))
        return true
    }

    private fun matchesScope(request: HumanApprovalRequest, scope: SandboxApprovalScope): Boolean =
        request.principalId == scope.principalId && request.workspaceId == scope.workspaceId &&
            request.projectId == scope.projectId && request.toolCallId == scope.toolCallId &&
            request.runId == scope.runId && request.runnerId == scope.runnerId &&
            request.runnerPolicyDigest == scope.runnerPolicyDigest && request.contentBinding == scope.contentBinding &&
            request.manifestDigest == scope.manifestDigest && request.resourceLimits == scope.resourceLimits

    private suspend fun refuse(approvalId: String, reason: String): Boolean {
        store.find(approvalId)?.let { record(it, "APPROVAL_CONSUME_REFUSED", "رفض استهلاك الرمز: $reason") }
        return false
    }

    /** Housekeeping: expire stale pending requests; returns how many. */
    suspend fun expireStale(): Int = store.expireStale(clock())

    /**
     * GAP-02 (Design Closure 2026, ADR-2c): the token TRANSPORT — the id of an APPROVED, unconsumed,
     * unexpired request for (executionId, toolName), or null. Does NOT consume: the one-shot
     * consumption stays inside AdmissionControlService.tryConsumeToken, exactly once, atomically.
     */
    suspend fun findApprovedToken(executionId: String, toolName: String): String? =
        store.findApprovedFor(executionId, toolName, clock())?.approvalId
            ?: armed.entries.firstOrNull { (id, tool) -> tool == toolName && usable(id) }?.key

    /**
     * REPAIR ORDER §3B/§2.2 — the approval SURFACE: all pending requests (the user can finally SEE
     * and RESOLVE consent requests).
     */
    suspend fun pendingApprovals(limit: Int = 50): List<HumanApprovalRequest> = store.findPending(limit)

    /** CLOSURE §10 (Governance Center): the full decision history. */
    suspend fun approvalHistory(limit: Int = 200): List<HumanApprovalRequest> = store.recentHistory(limit)

    private suspend fun resolveInternal(
        approvalId: String,
        resolution: ApprovalResolution,
        resolvedBy: String
    ): ApprovalResolution {
        val request = store.find(approvalId)
            ?: return ApprovalResolution.EXPIRED // unknown id: honest non-success
        if (request.resolution != ApprovalResolution.PENDING) {
            return request.resolution // already resolved — idempotent
        }
        if (request.expiresAtEpochMs < clock()) {
            store.resolve(approvalId, ApprovalResolution.EXPIRED, "system:ttl")
            record(request, "APPROVAL_EXPIRED", "انتهت المهلة قبل القرار")
            waiters.remove(approvalId)?.complete(ApprovalResolution.EXPIRED)
            return ApprovalResolution.EXPIRED
        }
        store.resolve(approvalId, resolution, resolvedBy)
        record(request, if (resolution == ApprovalResolution.APPROVED) "APPROVAL_APPROVED" else "APPROVAL_REJECTED",
            if (resolution == ApprovalResolution.APPROVED) "وافق المستخدم" else "رفض المستخدم أو أُلغي الطلب",
            mapOf("resolvedBy" to resolvedBy))
        waiters.remove(approvalId)?.complete(resolution)
        return resolution
    }

    private suspend fun record(request: HumanApprovalRequest, action: String, reason: String, extra: Map<String, String> = emptyMap()) {
        val sink = audit ?: return
        runCatching {
            sink.record(
                severity = if (action.endsWith("REFUSED") || action == "APPROVAL_REJECTED") "WARN" else "INFO",
                actor = request.principalId?.let { "AGENT:$it" } ?: "SYSTEM",
                action = action,
                resourceType = "TOOL",
                resourceId = request.toolName,
                decision = action.removePrefix("APPROVAL_"),
                reason = reason,
                workspaceId = request.workspaceId,
                attributes = buildMap {
                    put("approvalId", request.approvalId)
                    put("executionId", request.executionId)
                    put("riskLevel", request.riskLevel)
                    put("runId", request.runId.orEmpty())
                    put("toolCallId", request.toolCallId.orEmpty())
                    put("projectId", request.projectId?.toString().orEmpty())
                    put("runnerId", request.runnerId.orEmpty())
                    put("contentBinding", request.contentBinding.orEmpty())
                    putAll(extra)
                }
            )
        }
    }
}
