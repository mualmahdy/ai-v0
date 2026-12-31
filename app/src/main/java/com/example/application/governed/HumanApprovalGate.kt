package com.example.application.governed

import com.example.domain.core.security.governance.ApprovalResolution
import com.example.domain.ports.governed.HumanApprovalRequest
import com.example.domain.ports.governed.HumanApprovalStorePort
import java.util.UUID

/**
 * ============================================================================
 * HumanApprovalGate — Phase 1
 * ============================================================================
 *
 * Explicit human-in-the-loop consent for high-risk admissions.
 *  - Approval requests are DURABLE (via [HumanApprovalStorePort]).
 *  - An approval is a ONE-SHOT token: consuming it satisfies exactly one
 *    admission for the same (executionId, toolName) — replay is impossible.
 *  - Requests EXPIRE (TTL) instead of blocking forever.
 *  - Nothing in the pipeline may self-approve (the actor resolving an
 *    approval must be a user identity, enforced by caller convention:
 *    resolution APIs require a non-blank resolvedBy).
 */
class HumanApprovalGate(
    private val store: HumanApprovalStorePort,
    private val clock: () -> Long = System::currentTimeMillis
) {

    // A one-shot approval is bound to the PAUSED execution id, but the user's
    // explicit "retry" runs under a new id: armRetry lets that next run use it once.
    private val armedRetries = java.util.concurrent.ConcurrentHashMap<String, String>()

    // Content hash of bound approvals. Deliberately volatile: after process death
    // the content can no longer be verified, so the approval is unusable.
    private val bindings = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * Synchronous on purpose: the retry is armed before the execution that
     * needs it is launched. Resolution, expiry and binding are all verified
     * again when the token is looked up and consumed.
     */
    fun armRetry(approvalId: String, toolName: String) {
        armedRetries[toolName] = approvalId
        armedIds.add(approvalId)
    }

    // Every armed approval, so that a replayed turn with two consented steps
    // does not lose the first arm when the second one is armed.
    private val armedIds: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** An armed, still usable approval for exactly this content, or null. */
    suspend fun armedApprovalFor(toolName: String, binding: String): String? {
        for (id in armedIds) {
            if (!isBoundTo(id, binding)) continue
            val request = store.find(id) ?: continue
            if (request.toolName == toolName && request.resolution == ApprovalResolution.APPROVED &&
                request.expiresAtEpochMs >= clock() && !store.isTokenConsumed(id)
            ) return id
        }
        return null
    }

    fun isBoundTo(approvalId: String, binding: String): Boolean = bindings[approvalId] == binding

    suspend fun requestApproval(
        executionId: String,
        toolName: String,
        riskLevel: String,
        prompt: String,
        justification: String,
        ttlMs: Long = HumanApprovalRequest.DEFAULT_TTL_MS,
        binding: String? = null
    ): HumanApprovalRequest {
        // Re-use a still-pending request for the same (execution, tool)
        // instead of stacking duplicates.
        val existing = store.findPendingFor(executionId, toolName)
        if (existing != null && existing.expiresAtEpochMs > clock()) {
            if (binding == null || isBoundTo(existing.approvalId, binding)) return existing
            store.resolve(existing.approvalId, ApprovalResolution.REJECTED, "system:content-changed")
        }

        val request = HumanApprovalRequest(
            approvalId = "apr_${UUID.randomUUID()}",
            executionId = executionId,
            toolName = toolName,
            riskLevel = riskLevel,
            prompt = prompt,
            justification = justification,
            requestedAtEpochMs = clock(),
            expiresAtEpochMs = clock() + ttlMs
        )
        if (binding != null) bindings[request.approvalId] = binding
        return store.create(request)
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

    /**
     * Validates that [approvalId] is a usable APPROVED token for
     * (executionId, toolName) and CONSUMES it atomically.
     */
    suspend fun tryConsumeToken(
        approvalId: String,
        executionId: String,
        toolName: String,
        binding: String? = null
    ): Boolean {
        if (binding != null && !isBoundTo(approvalId, binding)) return false
        val request = store.find(approvalId) ?: return false
        if (request.toolName != toolName) return false
        val armed = armedRetries[toolName] == approvalId || (binding != null && approvalId in armedIds)
        if (request.executionId != executionId && !armed) return false
        if (request.resolution != ApprovalResolution.APPROVED) return false
        if (store.isTokenConsumed(approvalId)) return false
        if (request.expiresAtEpochMs < clock()) {
            store.resolve(approvalId, ApprovalResolution.EXPIRED, "system:ttl")
            return false
        }
        armedRetries.remove(toolName, approvalId)
        armedIds.remove(approvalId)
        return store.markTokenConsumed(approvalId)
    }

    /** Housekeeping: expire stale pending requests; returns how many. */
    suspend fun expireStale(): Int = store.expireStale(clock())

    /**
     * GAP-02 (Design Closure 2026, ADR-2c): the token TRANSPORT — the id of
     * an APPROVED, unconsumed, unexpired request for (executionId, toolName),
     * or null. Does NOT consume: the one-shot consumption stays inside
     * AdmissionControlService.tryConsumeToken, exactly once, atomically.
     *
     * This is what makes the consent loop CLOSEABLE: after the user approves
     * (UI surface), the execution layer's next admission for the same
     * (executionId, toolName) can look the token up and pass it through —
     * previously an approved request satisfied nothing (requestApproval only
     * re-uses PENDING rows, so a retry minted a fresh request forever).
     */
    suspend fun findApprovedToken(executionId: String, toolName: String): String? =
        store.findApprovedFor(executionId, toolName, clock())?.approvalId
            ?: armedRetries[toolName]?.takeIf { id ->
                val armed = store.find(id)
                armed != null && armed.resolution == ApprovalResolution.APPROVED &&
                    armed.expiresAtEpochMs >= clock() && !store.isTokenConsumed(id)
            }

    /**
     * REPAIR ORDER §3B/§2.2 — the approval SURFACE: all pending requests
     * (the user can finally SEE and RESOLVE consent requests; previously
     * approve/reject had ZERO production callers — governance was enforced
     * with no possible human-in-the-loop).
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
            return ApprovalResolution.EXPIRED
        }
        store.resolve(approvalId, resolution, resolvedBy)
        return resolution
    }
}
