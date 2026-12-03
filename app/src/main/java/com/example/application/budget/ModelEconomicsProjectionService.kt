package com.example.application.budget

import com.example.domain.core.resource.ResourceRecord
import com.example.infrastructure.persistence.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * ============================================================================
 * ModelEconomicsProjectionService — D-FIW-10 (FIW Stage 3: the FULL economic
 * card in the model picker)
 * ============================================================================
 *
 * Projects, for each materialized LLM resource the picker lists, the
 * economics the system can PROVE from its recorded stores — never a
 * fabricated number:
 *
 *  - PRICE ......... the REAL resolution the budget form's check uses
 *                    ([EconomicGovernanceService.resolvePricing], precedence
 *                    MODEL > SERVICE > PROVIDER over the pricing repository)
 *                    — fixed in the continuation round: the resource's
 *                    DISCOVERED offering id is passed as the MODEL identity,
 *                    so a registered MODEL-scope price actually resolves
 *                    (before this fix the call passed null and every model
 *                    fell through to the provider scope — the precedence
 *                    chain never ran). Unresolved ⇒ the honest «غير مسجل»
 *                    line + the pointer to the verified registration surface.
 *  - ENTITLEMENTS .. the ACTIVE entitlements whose RECORDED providerId
 *                    matches the resource's provider, with the ENGINE's
 *                    conservative remaining. Workspace-scoped applicability
 *                    (scope_descriptor platform_object_type=WORKSPACE) is
 *                    honored — another workspace's entitlement never leaks
 *                    into this projection.
 *  - CONTEXT WINDOW the DISCOVERED offering row (service_offerings.
 *                    contextWindowTokens) when the resource's offeringId
 *                    resolves; absent ⇒ «غير معروفة» (never guessed).
 *  - RATE LIMITS ... [EconomicGovernanceService.rateLimitStatusFor] — shown
 *                    ONLY when limits were actually configured for this
 *                    provider/resource; unconfigured ⇒ the dimension is
 *                    omitted rather than shown as an invented value.
 *
 * Every dimension that has no provable source renders as an explicit
 * UNKNOWN (or is omitted when the whole dimension is unpopulated), which is
 * exactly the order's «لا تعرض أي معلومة مجهولة على أنها حقيقة».
 */
class ModelEconomicsProjectionService(
    private val database: AppDatabase,
    private val economics: EconomicGovernanceService?,
    private val entitlementManagement: EntitlementManagementService? = null,
    private val clock: () -> Long = System::currentTimeMillis
) {

    data class ModelEconomicsCard(
        val resourceId: String,
        val providerId: String,
        /** The honest price line (resolved numbers or the unknown pointer). */
        val pricingLine: String,
        /** True only when a pricing entry actually resolved. */
        val pricingResolved: Boolean,
        /** Active, provider-matched, workspace-authorized entitlement lines. */
        val entitlementLines: List<String>,
        /** Discovered context window; null = not discovered (honest). */
        val contextWindowTokens: Long?,
        /** Configured rate-limit line; null = limits never configured. */
        val rateLimitLine: String?
    )

    suspend fun project(
        workspaceId: String?,
        resources: List<ResourceRecord>
    ): Map<String, ModelEconomicsCard> = withContext(Dispatchers.IO) {
        if (resources.isEmpty()) return@withContext emptyMap()
        val now = clock()
        val entitlements = runCatching {
            entitlementManagement?.listEntitlements().orEmpty()
        }.getOrDefault(emptyList())

        resources.associate { record ->
            val resourceId = record.resourceId.value
            val providerId = record.providerId
            val serviceId = record.serviceId.takeIf { it.isNotBlank() }
            val offeringId = record.metadata["offeringId"]

            // ---- Price: the SAME resolution authority the budget check uses.
            // D-FIW-10 continuation fix: the offering (model) identity is
            // passed so the precedence MODEL > SERVICE > PROVIDER actually
            // runs — a model-scoped price beats the service/provider ones.
            val resolution = runCatching {
                economics?.resolvePricing(
                    providerId = providerId,
                    serviceId = serviceId,
                    modelId = offeringId?.takeIf { it.isNotBlank() }
                )
            }.getOrNull()
            val entry = resolution?.resolvedEntry
            val pricingLine = when {
                entry != null -> {
                    val input = entry.inputPricePerMillion
                    val output = entry.outputPricePerMillion
                    val currency = input?.currency ?: output?.currency ?: "USD"
                    "السعر: مسجّل — إدخال ${moneyLabel(input?.amountMicro)} / " +
                        "إخراج ${moneyLabel(output?.amountMicro)} لكل مليون رمز ($currency، ${entry.billingClass.name})"
                }
                else -> "السعر: غير مسجل — يمكن تسجيله مُتحقَّقاً من شاشة الميزانية"
            }

            // ---- Entitlements: provider-matched + active + scope-authorized.
            val matchedEntitlements = entitlements.filter { view ->
                view.providerId == providerId && view.isWindowActive
            }.filter { view ->
                // Workspace-scoped applicability: another workspace's
                // entitlement must NOT appear in this projection.
                val descriptor = runCatching {
                    database.scopeDescriptorDao().byId(view.applicabilityScopeId)
                }.getOrNull()
                descriptor == null ||
                    descriptor.platformObjectType != "WORKSPACE" ||
                    descriptor.platformObjectId == workspaceId
            }
            val entitlementLines = matchedEntitlements.map { view ->
                "استحقاق ${entitlementTypeLabel(view.entitlementType)} نشط — المتبقي: ${view.remainingLabel}"
            }

            // ---- Context window: from the DISCOVERED offering row.
            val contextWindowTokens = offeringId?.let { id ->
                runCatching { database.serviceOfferingDao().getById(id) }.getOrNull()
                    ?.contextWindowTokens?.toLong()
            }

            // ---- Rate limits: only when actually configured. The probe
            // prefers the RESOURCE-scoped configuration and falls back to
            // the PROVIDER-scoped one (both are real governor probes).
            val rateStatus = runCatching {
                val resourceScoped = economics?.rateLimitStatusFor(providerId, null, resourceId)
                resourceScoped?.takeIf { it.rpmLimit != null || it.tpmLimit != null }
                    ?: economics?.rateLimitStatusFor(providerId, null, null)
            }.getOrNull()
            val rateLimitLine = when {
                rateStatus?.rpmLimit != null || rateStatus?.tpmLimit != null ->
                    "حدود الاستخدام: ${rateStatus?.rpmLimit ?: "—"} طلب/دقيقة · ${rateStatus?.tpmLimit ?: "—"} رمز/دقيقة"
                else -> null
            }

            resourceId to ModelEconomicsCard(
                resourceId = resourceId,
                providerId = providerId,
                pricingLine = pricingLine,
                pricingResolved = entry != null,
                entitlementLines = entitlementLines,
                contextWindowTokens = contextWindowTokens,
                rateLimitLine = rateLimitLine
            )
        }
    }

    private fun moneyLabel(micro: Long?): String =
        if (micro == null) "غير معلن" else {
            val whole = micro / 1_000_000
            val frac = (micro % 1_000_000) / 10_000
            "$whole.${frac.toString().padStart(2, '0')}"
        }

    private fun entitlementTypeLabel(type: String): String = when (type) {
        "FREE_QUOTA" -> "حصة مجانية"
        "TRIAL" -> "تجربة"
        "PROMOTIONAL_CREDIT" -> "رصيد ترويجي"
        "INCLUDED_SUBSCRIPTION_USAGE" -> "استخدام ضمن اشتراك"
        "PROVIDER_CREDIT" -> "رصيد مزوّد"
        "PAID_USAGE" -> "استخدام مدفوع"
        else -> type
    }
}
