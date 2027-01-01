package com.example.domain.ports.governed

import com.example.domain.core.security.governance.PrincipalType
import com.example.domain.core.security.governance.Permission
import com.example.domain.core.security.governance.SecurableResourceType
import com.example.domain.core.security.governance.ApprovalResolution

/**
 * ============================================================================
 * Governed Runtime Ports — Phase 1
 * ============================================================================
 * Hexagonal boundaries for the admission control pipeline. The application
 * service depends ONLY on these ports; production wiring lives in
 * AppContainer (Room-backed, telemetry-backed adapters), tests use fakes.
 */

/**
 * Principal authorization check: does principal [principalId] of type
 * [principalType] hold [permission] on resource [resourceId]?
 * Production adapter delegates to PermissionGrantService (Room-backed).
 *
 * P0-1/P1-11 FIX (audit 2026 §15/§33): the check is WORKSPACE-AWARE — a
 * grant authorizes only when it is explicitly GLOBAL (workspaceId null) or
 * scoped to the SAME workspace as the request. A grant scoped to another
 * workspace can never authorize. Production wiring additionally applies
 * the canonical policy: an explicit grant is REQUIRED for sensitive /
 * consent-requiring resources (fail closed); ordinary non-sensitive tools
 * remain permitted for authenticated principals (the security-ceiling and
 * approval stages still gate them).
 */
fun interface PrincipalAuthorizationPort {
    suspend fun check(
        principalType: PrincipalType,
        principalId: String,
        resourceType: SecurableResourceType,
        resourceId: String,
        permission: Permission,
        workspaceId: String?
    ): Boolean
}

/**
 * Persisted record of a human approval request (one-shot token).
 *
 * SCOPE BINDING (contract AI-V0-SEC-SBX-02 §A6): an approval is bound to the principal, workspace,
 * project, execution, tool call, run, runner identity/policy, content binding, input manifest and
 * resource limits it was requested for. A token may be consumed only when EVERY bound field matches
 * the request that presents it; null fields belong to unbound (non-sandbox) approvals and are not
 * checked.
 */
data class HumanApprovalRequest(
    val approvalId: String,
    val executionId: String,
    val toolName: String,
    val riskLevel: String,
    val prompt: String,
    val justification: String,
    val requestedAtEpochMs: Long = System.currentTimeMillis(),
    val expiresAtEpochMs: Long = requestedAtEpochMs + DEFAULT_TTL_MS,
    val resolution: ApprovalResolution = ApprovalResolution.PENDING,
    val resolvedBy: String? = null,
    val resolvedAtEpochMs: Long? = null,
    /** The principal whose tool call this approves; consumption requires the same principal. */
    val principalId: String? = null,
    val workspaceId: String? = null,
    val projectId: Long? = null,
    val toolCallId: String? = null,
    val runId: String? = null,
    val runnerId: String? = null,
    val runnerPolicyDigest: String? = null,
    val contentBinding: String? = null,
    val manifestDigest: String? = null,
    val resourceLimits: String? = null,
    /** Set atomically with the one-shot consumption; null while the token is unused. */
    val consumedAtEpochMs: Long? = null
) {
    companion object {
        const val DEFAULT_TTL_MS: Long = 10L * 60 * 1000 // 10 minutes
    }

    /** Whether this request carries a full sandbox scope (every bound field present). */
    val isScopeBound: Boolean
        get() = principalId != null && workspaceId != null && projectId != null && runId != null &&
            runnerId != null && contentBinding != null && manifestDigest != null && resourceLimits != null
}

/**
 * Durable store for approval requests. A pending approval BLOCKS admission;
 * an APPROVED approval yields a one-shot token that satisfies exactly ONE
 * subsequent admission of the same (executionId, toolName).
 */
interface HumanApprovalStorePort {
    suspend fun create(request: HumanApprovalRequest): HumanApprovalRequest
    suspend fun find(approvalId: String): HumanApprovalRequest?
    suspend fun findPendingFor(executionId: String, toolName: String): HumanApprovalRequest?
    /** REPAIR ORDER §3B/§2.2 — the approval SURFACE query: all pending requests. */
    suspend fun findPending(limit: Int = 50): List<HumanApprovalRequest>
    /**
     * GAP-02 (Design Closure 2026, ADR-2c): the token TRANSPORT query — an
     * APPROVED, unconsumed, unexpired request for (executionId, toolName).
     * The retry path consults this so an approved consent can actually be
     * consumed one-shot on the model's/tool's next admission (previously an
     * approved request satisfied NOTHING: requestApproval only re-uses
     * PENDING rows, so a retry minted a NEW request forever).
     */
    suspend fun findApprovedFor(executionId: String, toolName: String, nowEpochMs: Long): HumanApprovalRequest?
    /**
     * CLOSURE §10 (Governance Center — approval history): every decision the
     * gate ever recorded, newest first (pending + resolved + expired).
     */
    suspend fun recentHistory(limit: Int = 200): List<HumanApprovalRequest> = emptyList()
    suspend fun resolve(approvalId: String, resolution: ApprovalResolution, resolvedBy: String): HumanApprovalRequest?
    suspend fun expireStale(nowEpochMs: Long): Int
    /** ONE-SHOT: true only for the caller that turns an unconsumed token into a consumed one. */
    suspend fun markTokenConsumed(approvalId: String): Boolean
    suspend fun isTokenConsumed(approvalId: String): Boolean
}

/** Audit sink for admission decisions (deny OR allow — both are recorded). */
fun interface AdmissionAuditPort {
    suspend fun record(
        severity: String,
        actor: String,
        action: String,
        resourceType: String,
        resourceId: String,
        decision: String,
        reason: String,
        workspaceId: String?,
        attributes: Map<String, String>
    )
}
