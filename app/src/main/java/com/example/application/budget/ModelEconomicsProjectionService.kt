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
 *                    — the resource's DISCOVERED offering id is passed as
 *                    the MODEL identity so a registered MODEL-scope price
 *                    actually resolves. Unresolved ⇒ the typed UNKNOWN state.
 *  - ENTITLEMENTS .. the ACTIVE entitlements whose RECORDED providerId
 *                    matches the resource's provider, with the ENGINE's
 *                    conservative remaining. Workspace-scoped applicability
 *                    (scope_descriptor platform_object_type=WORKSPACE) is
 *                    honored — another workspace's entitlement never leaks
 *                    into this projection.
 *  - CONTEXT WINDOW the DISCOVERED offering row (service_offerings.
 *                    contextWindowTokens) when the resource's offeringId
 *                    resolves; absent ⇒ null (never guessed).
 *  - RATE LIMITS ... [EconomicGovernanceService.rateLimitStatusFor] — shown
 *                    ONLY when limits were actually configured for this
 *                    provider/resource; unconfigured ⇒ nulls.
 *
 * PHASE 6 (P6-R08 — §9.5/D-16): the card is TYPED — numbers, codes and
 * enums travel to the presentation layer, which composes the localized
 * lines from ITS OWN resources. No Arabic presentation strings are
 * produced here (the old `pricingLine`/`entitlementLines`/`rateLimitLine`
 * composed-text fields are gone).
 */
class ModelEconomicsProjectionService(
    private val database: AppDatabase,
    private val economics: EconomicGovernanceService?,
    private val entitlementManagement: EntitlementManagementService? = null,
    private val clock: () -> Long = System::currentTimeMillis
) {

    /**
     * The typed price dimension. [resolution] is the authority's own
     * resolution (null = the authority is absent in this build — an honest
     * distinct state, never "unknown price" collapsed into it).
     */
    data class TypedPrice(
        val resolution: com.example.domain.core.budget.PriceResolution?,
        val inputPriceMicroPerMillion: Long? = null,
        val outputPriceMicroPerMillion: Long? = null,
        val cachedInputPriceMicroPerMillion: Long? = null,
        val currency: String? = null,
        val billingClass: String? = null,
        val matchedScope: com.example.domain.core.budget.PricingScope? = null,
        val provenance: String? = null
    )

    /** One matched entitlement's typed fact (codes + the engine's values). */
    data class TypedEntitlement(
        val entitlementType: String,
        /** The ENTIRE VIEW's derived label (the management service's own field). */
        val remainingLabel: String,
        val isWindowActive: Boolean
    )

    /** The typed economics card (P6-R08): values + codes, never prose. */
    data class ModelEconomicsCard(
        val resourceId: String,
        val providerId: String,
        /** The typed price dimension (null fields = honestly unknown). */
        val price: TypedPrice,
        /** True only when a pricing entry actually resolved. */
        val pricingResolved: Boolean,
        /** The active, provider-matched, workspace-authorized entitlements. */
        val entitlements: List<TypedEntitlement>,
        /** Discovered context window; null = not discovered (honest). */
        val contextWindowTokens: Long?,
        /** Configured rate limits; nulls = limits never configured. */
        val rpmLimit: Int? = null,
        val tpmLimit: Int? = null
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
            // The offering (model) identity is passed so the precedence
            // MODEL > SERVICE > PROVIDER actually runs.
            val resolution = runCatching {
                economics?.resolvePricing(
                    providerId = providerId,
                    serviceId = serviceId,
                    modelId = offeringId?.takeIf { it.isNotBlank() }
                )
            }.getOrNull()
            val entry = resolution?.resolvedEntry
            val price = TypedPrice(
                resolution = resolution,
                inputPriceMicroPerMillion = entry?.inputPricePerMillion?.amountMicro,
                outputPriceMicroPerMillion = entry?.outputPricePerMillion?.amountMicro,
                cachedInputPriceMicroPerMillion = entry?.cachedInputPricePerMillion?.amountMicro,
                currency = entry?.inputPricePerMillion?.currency
                    ?: entry?.outputPricePerMillion?.currency
                    ?: entry?.cachedInputPricePerMillion?.currency,
                billingClass = entry?.billingClass?.name,
                matchedScope = resolution?.matchedScope,
                provenance = entry?.provenance
            )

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
            }.map { view ->
                TypedEntitlement(
                    entitlementType = view.entitlementType,
                    remainingLabel = view.remainingLabel,
                    isWindowActive = view.isWindowActive
                )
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
            val rpmLimit = rateStatus?.rpmLimit
            val tpmLimit = rateStatus?.tpmLimit

            resourceId to ModelEconomicsCard(
                resourceId = resourceId,
                providerId = providerId,
                price = price,
                pricingResolved = entry != null,
                entitlements = matchedEntitlements,
                contextWindowTokens = contextWindowTokens,
                rpmLimit = if (rpmLimit != null || tpmLimit != null) rpmLimit else null,
                tpmLimit = if (rpmLimit != null || tpmLimit != null) tpmLimit else null
            )
        }
    }
}
