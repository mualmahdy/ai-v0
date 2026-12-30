package com.example.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.application.budget.BudgetDashboardService
import com.example.application.budget.BudgetPolicyManagementService
import com.example.application.budget.FxRateInput
import com.example.application.budget.FxRuleManagementService
import com.example.application.budget.MoneyInput
import com.example.application.budget.PricingManagementService
import com.example.application.budget.BudgetLedgerService
import com.example.application.budget.EconomicGovernanceService
import com.example.application.budget.EntitlementManagementService
import com.example.domain.core.budget.BillingClass
import com.example.domain.core.budget.PriceResolution
import com.example.domain.core.budget.PricingEntry
import com.example.infrastructure.persistence.dao.PeriodBalanceRow
import com.example.infrastructure.persistence.dao.ProviderCostRow
import com.example.infrastructure.persistence.entities.BudgetHoldEntity
import com.example.infrastructure.persistence.entities.BudgetLedgerEntryEntity
import com.example.domain.core.uitext.ServiceMessageCodec
import com.example.presentation.state.UiText
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ============================================================================
 * BudgetViewModel — STAGE 7 wiring + STAGE 2 governance activation + 2B
 * ============================================================================
 *
 * STAGE 7 (unchanged): the READ-ONLY projection over
 * [BudgetDashboardService] — period balance rows (limit / posted / holds /
 * available) with the service's utilization derivation, the selected
 * period's live ledger + holds feeds, and the calculated cost by provider
 * (I-37). Every feed is the service's Room-backed flow; nothing is cached
 * in the VM, nothing is fabricated.
 *
 * STAGE 2: the Budget screen becomes the AUTHORITATIVE budget management
 * surface (authority card, budget editor, pricing management — see the
 * class doc of [BudgetPolicyManagementService] / [PricingManagementService]).
 *
 * STAGE 2B:
 *  - WORKSPACE-AWARE STATE (WS-E): when constructed with the
 *    [activeWorkspace] STREAM (the production wiring), every
 *    workspace-specific projection — the authority card AND the period
 *    balances feed — re-binds to the CURRENT workspace as it changes;
 *    in-flight reads of the previous workspace are discarded (guarded
 *    before every state write); the selected period is cleared on switch;
 *    the balances feed is SCOPE-FILTERED (this workspace's periods only —
 *    another workspace's periods are never presented as this one's) and
 *    TTL-fresh (the service re-binds with a new clock value on its
 *    refresh signal — expired reservations stop counting WITHOUT any
 *    database mutation or ViewModel recreation).
 *  - MONETARY INPUT INTEGRITY (WS-F): the editors submit raw STRINGS;
 *    [MoneyInput] converts them with exact decimal arithmetic — NaN,
 *    ±Infinity, out-of-range values and >6-decimal precision are REJECTED
 *    with a visible error (never a silent no-op, never a double-multiply
 *    truncation); the currency is an explicit field (never a silent
 *    guess); period length is validated before persistence.
 *
 * Backward compatibility: a ViewModel constructed with only the one-shot
 * [activeWorkspaceId] provider (tests, legacy wiring) keeps the Stage-7
 * behavior — the unscoped observatory feed and refresh-on-action reads.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BudgetViewModel(
    private val dashboardService: BudgetDashboardService,
    /** Injectable clock for deterministic period snapshots (tests). */
    private val nowEpochMs: () -> Long = System::currentTimeMillis,
    /** Stage 2 — the modern budget policy authoring surface (optional). */
    private val policyManagement: BudgetPolicyManagementService? = null,
    /** Stage 2 — the verified pricing management surface (optional). */
    private val pricingManagement: PricingManagementService? = null,
    /** Stage 2 — the pricing RESOLUTION authority (read-only probe). */
    private val legacyEconomics: EconomicGovernanceService? = null,
    /** Legacy one-shot workspace provider (null = no workspace yet). */
    private val activeWorkspaceId: suspend () -> String? = { null },
    /** STAGE 2B (WS-E) — the active workspace as a REAL stream
     *  (production wiring: WorkspaceRuntimeService.activeWorkspace). When
     *  present, the feature observes workspace changes live. */
    private val activeWorkspace: Flow<String?>? = null,
    /** STAGE 2C — the FX-rule operational management surface (optional;
     *  null = the FX section is not wired in this build). */
    private val fxRuleManagement: FxRuleManagementService? = null,
    /**
     * FIW Stage 3 — the entitlements management surface (optional; null =
     * the الاستحقاقات section reports its honest absence instead of
     * pretending). The accruals ENGINE exists since Stage 3 of the
     * economic-governance roadmap; this is its first UI consumer.
     */
    private val entitlementManagement: EntitlementManagementService? = null
) : ViewModel() {

    /**
     * PHASE 6 (§7.2): a typed provider identity for the Providers & Models
     * section's focus — STABLE ids only (never display names), carried by
     * the deep-link handoff and re-verified against the LIVE stores on
     * every read (the route argument is never an authorization).
     */
    data class ProviderIdentity(
        val providerId: String,
        val serviceId: String? = null,
        val resourceId: String? = null,
        val modelId: String? = null
    )

    data class BudgetUiState(
        /** The selected period id (null = nothing selected yet). */
        val selectedPeriodId: String? = null,
        /**
         * PHASE 6 (§6.2): the ACTIVE section (tab) of the Economic Control
         * Center — feature state (survives recomposition; a workspace
         * switch keeps the section but re-scopes every feed).
         */
        val selectedTab: com.example.presentation.ui.navigation.WorkspaceRoutes.BudgetTab =
            com.example.presentation.ui.navigation.WorkspaceRoutes.BudgetTab.OVERVIEW,
        /**
         * PHASE 6 (§7.2): the Providers & Models section's identity focus
         * (null = the full list). Cleared on workspace switch (§9.4: a
         * workspace change never carries the previous filter).
         */
        val providerFilter: ProviderIdentity? = null,
        /** The feature's honest error channel. */
        val errorMessage: UiText? = null,
        /** Stage 2 — what governs the workspace right now (null = not yet loaded
         *  or the management surface is not wired — read-only mode). */
        val authority: BudgetPolicyManagementService.WorkspaceBudgetAuthority? = null,
        /** Stage 2 — the workspace id the authority projection belongs to. */
        val authorityWorkspaceId: String? = null,
        /** Stage 2 — all pricing evidence (config + discovery), live list. */
        val pricingEntries: List<PricingEntry> = emptyList(),
        /** Stage 2 — the pricing form's live knowledge probe result. */
        val formPricingResolution: PriceResolution? = null,
        /** Stage 2 — management action in flight (budget editor). */
        val isSavingBudget: Boolean = false,
        /** Stage 2 — management action in flight (pricing editor). */
        val isSavingPricing: Boolean = false,
        /** Stage 2 — the last management outcome (transient, honest). */
        val managementMessage: UiText? = null,
        /** STAGE 2B (WS-F) — a validation error of the editors, shown next
         *  to the offending input (never a silent no-op). */
        val inputError: UiText? = null,
        /** STAGE 2B (WS-E) — the workspace id the period feed is scoped to
         *  (null in legacy observatory mode = unscoped feed). */
        val periodsWorkspaceId: String? = null,
        /** STAGE 2C — every registered FX rule with its derived
         *  applicability state (live; empty when the surface is absent). */
        val fxRules: List<FxRuleManagementService.FxRuleView> = emptyList(),
        /** STAGE 2C — FX rule registration in flight. */
        val isSavingFxRule: Boolean = false,
        /** FIW Stage 3 — every recorded entitlement, derived state included. */
        val entitlements: List<EntitlementManagementService.EntitlementView> = emptyList(),
        /** FIW Stage 3 — entitlement registration in flight. */
        val isSavingEntitlement: Boolean = false,
        /**
         * PHASE 6 (§6.2/§6.8): the focused editors' open flags — the
         * sheets are the Budget screen's own full-height surfaces (the
         * ProvidersViewModel wizard-flag precedent); a flag false means
         * the editor is not composed (its draft is the sheet's own
         * rememberSaveable state while open).
         */
        val isPolicyEditorOpen: Boolean = false,
        val isPricingEditorOpen: Boolean = false,
        val isFxEditorOpen: Boolean = false,
        val isEntitlementEditorOpen: Boolean = false,
        /**
         * PHASE 6 (§6.4): the typed identity the pricing editor was asked
         * to prefill from (a provider unit's «إدارة السعر» action). The
         * sheet consumes it ONCE when it opens and the prefill clears.
         */
        val pricingPrefill: ProviderIdentity? = null
    )

    private val _state = MutableStateFlow(BudgetUiState())
    val state: StateFlow<BudgetUiState> = _state.asStateFlow()

    /** STAGE 2B (WS-E) — the live workspace context. In STREAM mode this is
     *  the collected stream; in legacy mode it is the one-shot provider's
     *  cached value (refreshed by management actions, Stage-2 behavior). */
    private val currentWorkspace = MutableStateFlow<String?>(null)

    /** True when the real workspace STREAM drives the feature. */
    private val workspaceStreamMode = activeWorkspace != null

    /** Management refresh signal — initial, after every write, and on
     *  workspace switch (STREAM mode re-reads authority per workspace). */
    private val refreshes = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 16)

    /** All period balance rows (live, Room-backed).
     *  STREAM mode: SCOPE-FILTERED to the current workspace + TTL-fresh
     *  (the service re-binds its Room query with a new clock value on the
     *  refresh signal). Legacy mode: the Stage-7 unscoped observatory. */
    val periodBalances: StateFlow<List<PeriodBalanceRow>> =
        if (workspaceStreamMode) {
            currentWorkspace.flatMapLatest { ws ->
                if (ws == null) flowOf(emptyList())
                else dashboardService.periodBalancesForScope(
                    scopeType = BudgetPolicyManagementService.WORKSPACE_SCOPE_TYPE,
                    scopePlatformObjectId = ws
                )
            }
        } else {
            dashboardService.periodBalances(nowEpochMs())
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * PHASE 6 (P6-R01 — the P0 closure): the WORKSPACE-SCOPED ACTUAL cost by
     * provider (the attribution-ledger feed — currencies never merge,
     * ACTUAL/ESTIMATED separated, UNKNOWN counted). THIS is the only feed
     * the Providers & Models section may label as this workspace's cost.
     */
    val workspaceCostByProvider: StateFlow<List<com.example.infrastructure.persistence.dao.CostDimensionRow>> =
        currentWorkspace.flatMapLatest { ws ->
            if (ws == null) flowOf(emptyList())
            else dashboardService.costByProviderForWorkspace(ws)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * PHASE 6 (P6-R01/R02): the GLOBAL CALCULATED cost by provider over the
     * pricing chain — currency-grouped, explicitly LABELED global by its
     * consumer (the chain's `calculation_scope_id` is NULL on every written
     * row, so nothing here may be presented as a workspace total). Displayed
     * only as the tagged global block in the Ledger section.
     */
    val globalCalculatedCostByProvider: StateFlow<List<ProviderCostRow>> =
        dashboardService.costByProvider()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // ------------------------------------------------------------------
    // D-FIW-4 (continuation round 2) — the ACTUAL-cost dimension feeds
    // (workspace-scoped, live): (dimKey, currency)-grouped rows with the
    // ACTUAL and ESTIMATED sums in SEPARATE fields. Currencies never
    // merge; an estimate never wears the "actual" label; UNKNOWN rows
    // stay counted.
    //
    // ONE combined StateFlow (not three): a workspace switch produces ONE
    // atomic emission per re-query — three independent flows emitting
    // mid-measure raced the Lazy recomposition (the governance-flow test
    // pinned the crash: "measure is called on a deactivated node").
    // ------------------------------------------------------------------

    /** The three cost dimensions as ONE atomic snapshot. */
    data class CostDimensions(
        val byModel: List<com.example.infrastructure.persistence.dao.CostDimensionRow> = emptyList(),
        val byAgent: List<com.example.infrastructure.persistence.dao.CostDimensionRow> = emptyList(),
        val byTask: List<com.example.infrastructure.persistence.dao.CostDimensionRow> = emptyList()
    )

    /** The ACTUAL-cost dimensions (by model/agent/task) for the active workspace. */
    val costDimensions: StateFlow<CostDimensions> =
        currentWorkspace.flatMapLatest { ws ->
            if (ws == null) flowOf(CostDimensions())
            else kotlinx.coroutines.flow.combine(
                dashboardService.costByModel(ws),
                dashboardService.costByAgent(ws),
                dashboardService.costByTask(ws)
            ) { byModel, byAgent, byTask -> CostDimensions(byModel, byAgent, byTask) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CostDimensions())

    /** The selected period's live ledger feed (empty until a period is chosen). */
    val ledgerEntries: StateFlow<List<BudgetLedgerEntryEntity>> =
        state.flatMapLatest { s ->
            if (s.selectedPeriodId == null) flowOf(emptyList())
            else dashboardService.entries(s.selectedPeriodId)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The selected period's live holds feed (empty until a period is chosen). */
    val holds: StateFlow<List<BudgetHoldEntity>> =
        state.flatMapLatest { s ->
            if (s.selectedPeriodId == null) flowOf(emptyList())
            else dashboardService.holds(s.selectedPeriodId)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * PHASE 6 (§6.4): one provider/service/model unit's TYPED economics for
     * the Providers & Models section — the price resolution comes from the
     * ONE authority ([EconomicGovernanceService.resolvePricing] — precedence
     * MODEL > SERVICE > PROVIDER, never re-derived in the UI), the
     * entitlements are the workspace-visible provider matches, and the cost
     * rows are this workspace's ACTUAL attributed cost per (provider,
     * currency). The unit set is the honest UNION of what the feature's own
     * sources record (pricing evidence, attributed cost, entitlements) — no
     * fabricated identities.
     */
    data class ProviderUnitEconomics(
        val providerId: String,
        val serviceId: String? = null,
        val modelId: String? = null,
        /** The authority's resolution (null = the authority is absent in this build). */
        val priceResolution: com.example.domain.core.budget.PriceResolution? = null,
        /** This workspace's visible, provider-matched, active entitlements. */
        val entitlements: List<com.example.application.budget.EntitlementManagementService.EntitlementView> = emptyList(),
        /** This workspace's ACTUAL attributed cost rows (one per currency). */
        val costRows: List<com.example.infrastructure.persistence.dao.CostDimensionRow> = emptyList()
    )

    val providerUnits: StateFlow<List<ProviderUnitEconomics>> =
        combine(
            state.map { it.pricingEntries to it.entitlements },
            workspaceCostByProvider,
            currentWorkspace
        ) { (pricing, entitlements), costs, ws ->
            val economics = legacyEconomics
            // The honest unit set: distinct typed identities recorded by
            // this feature's own sources.
            val identities = buildSet {
                pricing.forEach { e -> add(Triple(e.providerId, e.serviceId, e.modelId)) }
                costs.forEach { row -> add(Triple(row.dimKey, null, null)) }
                entitlements.forEach { view -> add(Triple(view.providerId, null, null)) }
            }
            identities.mapNotNull { (providerId, serviceId, modelId) ->
                if (providerId.isBlank()) return@mapNotNull null
                val resolution = economics?.let { eco ->
                    runCatching { eco.resolvePricing(providerId, serviceId, modelId) }.getOrNull()
                }
                ProviderUnitEconomics(
                    providerId = providerId,
                    serviceId = serviceId,
                    modelId = modelId,
                    priceResolution = resolution,
                    entitlements = entitlements.filter {
                        it.providerId == providerId && it.isWindowActive
                    },
                    costRows = costs.filter { it.dimKey == providerId }
                )
            }
                // Count-based ordering only (entries) — a cross-currency sum
                // would itself mix currencies (P6-R02).
                .sortedWith(
                    compareByDescending<ProviderUnitEconomics> { u -> u.costRows.sumOf { it.entries } }
                        .thenBy { it.providerId }
                )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        // Auto-select the first period once rows arrive (the user lands on a
        // real period, not an empty pane next to existing data).
        viewModelScope.launch {
            periodBalances.collect { rows ->
                if (_state.value.selectedPeriodId == null && rows.isNotEmpty()) {
                    _state.update { it.copy(selectedPeriodId = rows.first().periodId) }
                }
            }
        }
        if (workspaceStreamMode) {
            // STAGE 2B (WS-E): the active workspace as a REAL stream — every
            // switch rebinds authority + scoped projections, clears the stale
            // selected period, and requests a fresh authority read.
            viewModelScope.launch {
                activeWorkspace!!.collect { ws ->
                    val previous = currentWorkspace.value
                    currentWorkspace.value = ws
                    if (previous != ws) {
                        // A stale selected period of the PREVIOUS workspace
                        // must never carry over (WS-E requirement 8) — and
                        // PHASE 6 (§9.4): a workspace switch also never
                        // carries the Providers & Models identity focus of
                        // the PREVIOUS workspace.
                        _state.update {
                            it.copy(
                                selectedPeriodId = null,
                                providerFilter = null,
                                periodsWorkspaceId = ws,
                                authority = if (ws == null) null else it.authority,
                                authorityWorkspaceId = if (ws == null) null else it.authorityWorkspaceId
                            )
                        }
                        refreshes.tryEmit(Unit)
                    }
                }
            }
            // Authority + pricing re-projection per (workspace, refresh).
            viewModelScope.launch {
                combine(currentWorkspace, refreshes) { ws, _ -> ws }
                    .flatMapLatest { ws -> authorityAndPricingFor(ws) }
                    .collect { projection ->
                        // WS-E requirement 3: an in-flight read of a PREVIOUS
                        // workspace must never overwrite the new one's state.
                        if (currentWorkspace.value == projection.workspaceId) {
                            _state.update {
                                it.copy(
                                    authority = projection.authority,
                                    authorityWorkspaceId = projection.workspaceId,
                                    pricingEntries = projection.pricingEntries,
                                    fxRules = projection.fxRules
                                )
                            }
                        }
                    }
            }
            _state.update { it.copy(periodsWorkspaceId = currentWorkspace.value) }
        } else {
            // Legacy mode: the Stage-2 one-shot reads (refresh on entry and
            // after management actions). Observing never writes.
            refreshManagementState()
        }
        refreshes.tryEmit(Unit)
    }

    /** Selects the period whose ledger + holds feeds the screen renders. */
    fun selectPeriod(periodId: String) {
        _state.update { it.copy(selectedPeriodId = periodId) }
    }

    /** PHASE 6 (§6.2): selects the ACTIVE section (tab). */
    fun selectTab(tab: com.example.presentation.ui.navigation.WorkspaceRoutes.BudgetTab) {
        _state.update { it.copy(selectedTab = tab) }
    }

    /** PHASE 6 (§6.8): opens/closes one of the focused editor sheets. */
    fun setEditorOpen(editor: EditorKind, open: Boolean) {
        _state.update {
            val cleared = if (!open && editor == EditorKind.PRICING) {
                it.copy(pricingPrefill = null)
            } else {
                it
            }
            when (editor) {
                EditorKind.POLICY -> cleared.copy(isPolicyEditorOpen = open)
                EditorKind.PRICING -> cleared.copy(isPricingEditorOpen = open)
                EditorKind.FX -> cleared.copy(isFxEditorOpen = open)
                EditorKind.ENTITLEMENT -> cleared.copy(isEntitlementEditorOpen = open)
            }
        }
    }

    /**
     * PHASE 6 (§6.4 — the Budget→Budget direction of the bridge): opens the
     * pricing editor PREFILLED with one unit's typed identity (the card's
     * «إدارة السعر» action). The prefill is consumed by the sheet when it
     * composes; closing the editor clears it.
     */
    fun prefillPricingEditor(identity: ProviderIdentity) {
        _state.update {
            it.copy(pricingPrefill = identity, isPricingEditorOpen = true)
        }
    }

    /** PHASE 6 (§6.8): the Budget focused editors. */
    enum class EditorKind { POLICY, PRICING, FX, ENTITLEMENT }

    /** PHASE 6 (§7.2): clears the Providers & Models identity focus. */
    fun clearProviderFilter() {
        _state.update { it.copy(providerFilter = null) }
    }

    /**
     * PHASE 6 (§7.2 — P6-LINK): applies a TYPED deep-link handoff (from
     * Providers or Studio). An explicit tab selects that section; a typed
     * identity routes to the Providers & Models section focused on that
     * identity (the section re-verifies against its LIVE feeds — a stale
     * identity simply finds no matching card, never fabricated content).
     */
    fun applyDeepLink(
        tab: com.example.presentation.ui.navigation.WorkspaceRoutes.BudgetTab?,
        providerId: String?,
        serviceId: String?,
        resourceId: String?,
        modelId: String?
    ) {
        val identity = if (providerId.isNullOrBlank() && serviceId.isNullOrBlank() &&
            resourceId.isNullOrBlank() && modelId.isNullOrBlank()
        ) {
            null
        } else {
            ProviderIdentity(
                providerId = providerId?.takeIf { it.isNotBlank() } ?: "",
                serviceId = serviceId?.takeIf { it.isNotBlank() },
                resourceId = resourceId?.takeIf { it.isNotBlank() },
                modelId = modelId?.takeIf { it.isNotBlank() }
            )
        }
        _state.update {
            it.copy(
                selectedTab = when {
                    tab != null -> tab
                    identity != null ->
                        com.example.presentation.ui.navigation.WorkspaceRoutes.BudgetTab.PROVIDERS
                    else -> it.selectedTab
                },
                providerFilter = when {
                    // An identity always REPLACES the focus; a PROVIDERS-tab
                    // link with NO identity explicitly clears it.
                    identity != null -> identity
                    tab == com.example.presentation.ui.navigation.WorkspaceRoutes.BudgetTab.PROVIDERS -> null
                    else -> it.providerFilter
                }
            )
        }
    }

    /** The service's own utilization derivation for a balance row. */
    fun utilization(row: PeriodBalanceRow): BudgetDashboardService.Utilization =
        dashboardService.utilization(row)

    /** STAGE 2B (WS-B) — the derived lifecycle of a displayed period. */
    fun lifecycleOf(row: PeriodBalanceRow): BudgetDashboardService.PeriodLifecycle =
        dashboardService.lifecycleOf(row, nowEpochMs())

    /**
     * Stage 2 — reload the authority projection and the pricing list.
     * READ-ONLY: repeated calls never create or mutate anything. In STREAM
     * mode the flows already rebind; this forces an immediate re-read.
     */
    fun refreshManagementState() {
        if (workspaceStreamMode) {
            refreshes.tryEmit(Unit)
            return
        }
        viewModelScope.launch {
            val wsId = runCatching { activeWorkspaceId() }.getOrNull()
            currentWorkspace.value = wsId
            loadAuthorityAndPricing(wsId)?.let { projection ->
                if (currentWorkspace.value == projection.workspaceId) {
                    _state.update {
                        it.copy(
                            authority = projection.authority,
                            authorityWorkspaceId = projection.workspaceId,
                            pricingEntries = projection.pricingEntries,
                            fxRules = projection.fxRules
                        )
                    }
                }
            }
        }
    }

    private data class ManagementProjection(
        val workspaceId: String?,
        val authority: BudgetPolicyManagementService.WorkspaceBudgetAuthority?,
        val pricingEntries: List<PricingEntry>,
        val fxRules: List<FxRuleManagementService.FxRuleView> = emptyList()
    )

    private fun authorityAndPricingFor(wsId: String?): Flow<ManagementProjection> = flow {
        emit(loadAuthorityAndPricing(wsId) ?: ManagementProjection(wsId, null, emptyList()))
    }

    private suspend fun loadAuthorityAndPricing(wsId: String?): ManagementProjection? {
        var authority: BudgetPolicyManagementService.WorkspaceBudgetAuthority? = null
        val management = policyManagement
        if (wsId != null && management != null) {
            runCatching { management.workspaceAuthority(wsId) }
                .onSuccess { authority = it }
                .onFailure { failure ->
                    // A cancelled load (workspace switched mid-read — the
                    // flatMapLatest cancellation) is NOT an error: the next
                    // projection for the NEW workspace is already loading.
                    if (failure !is kotlinx.coroutines.CancellationException) {
                        _state.update {
                            it.copy(errorMessage = UiText.Res("budget_vm_authority_load_failed", listOf(failure.localizedMessage ?: "")))
                        }
                    }
                }
        }
        var pricing: List<PricingEntry> = emptyList()
        val pricingService = pricingManagement
        if (pricingService != null) {
            runCatching { pricingService.listPricing() }
                .onSuccess { pricing = it }
                .onFailure { failure ->
                    if (failure !is kotlinx.coroutines.CancellationException) {
                        _state.update {
                            it.copy(errorMessage = UiText.Res("budget_vm_pricing_load_failed", listOf(failure.localizedMessage ?: "")))
                        }
                    }
                }
        }
        // STAGE 2C — the registered FX rules (pure read; the applicability
        // state is derived against the injectable clock).
        var fxRules: List<FxRuleManagementService.FxRuleView> = emptyList()
        val fxManagement = fxRuleManagement
        if (fxManagement != null) {
            runCatching { fxManagement.listRules(nowEpochMs()) }
                .onSuccess { fxRules = it }
                .onFailure { failure ->
                    if (failure !is kotlinx.coroutines.CancellationException) {
                        _state.update {
                            it.copy(errorMessage = UiText.Res("budget_vm_fx_rules_load_failed", listOf(failure.localizedMessage ?: "")))
                        }
                    }
                }
        }
        // FIW Stage 3 — the recorded entitlements, scoped to the CURRENT
        // workspace's visibility (PHASE 6 §7.1/§9.4: a WORKSPACE-scoped
        // entitlement of ANOTHER workspace never appears in this one's
        // surface; workspace-agnostic scopes stay visible — the service
        // owns the semantics, the same one the model picker's projection
        // uses).
        val entitlementManagementService = entitlementManagement
        if (entitlementManagementService != null) {
            runCatching { entitlementManagementService.listEntitlementsForWorkspace(wsId) }
                .onSuccess { views ->
                    _state.update { it.copy(entitlements = views) }
                }
                .onFailure { failure ->
                    if (failure !is kotlinx.coroutines.CancellationException) {
                        _state.update {
                            it.copy(errorMessage = UiText.Res("budget_vm_entitlements_load_failed", listOf(failure.localizedMessage ?: "")))
                        }
                    }
                }
        }
        return ManagementProjection(wsId, authority, pricing, fxRules)
    }

    /**
     * STAGE 2B (WS-F) — the production authoring action with EXACT decimal
     * input integrity: [amountText] and [currencyText] are raw editor
     * strings parsed by [MoneyInput.parseMicroUnits] / [parseCurrency]
     * (NaN, ±Infinity, negatives, >6-decimal precision and out-of-range
     * values are rejected with a VISIBLE error; the currency is explicit);
     * [periodDaysText] is validated in 1..3650 (never silently coerced).
     */
    fun configureWorkspaceBudget(
        amountText: String,
        currencyText: String,
        overagePolicy: String = BudgetLedgerService.OVERAGE_HARD_LIMIT,
        periodDaysText: String = "30"
    ) {
        val management = policyManagement
        if (management == null) {
            _state.update { it.copy(errorMessage = UiText.Res("budget_vm_policy_mgmt_unavailable")) }
            return
        }
        // ---- WS-F: validate BEFORE any write; display errors, never
        //      silently ignore an invalid submission.
        val amount = when (val parsed = MoneyInput.parseMicroUnits(amountText)) {
            is MoneyInput.Parsed.Micro -> parsed.microUnits
            is MoneyInput.Parsed.Invalid -> {
                _state.update { it.copy(inputError = UiText.Raw(parsed.reason)) }
                return
            }
        }
        val currency = MoneyInput.parseCurrency(currencyText)
        if (currency == null) {
            _state.update { it.copy(inputError = UiText.Res("budget_vm_invalid_currency")) }
            return
        }
        val days = periodDaysText.trim().toIntOrNull()
        if (days == null || days < 1 || days > 3650) {
            _state.update { it.copy(inputError = UiText.Res("budget_vm_invalid_period_days")) }
            return
        }
        _state.update { it.copy(isSavingBudget = true, managementMessage = null, inputError = null) }
        viewModelScope.launch {
            val wsId = currentWorkspace.value
                ?: runCatching { activeWorkspaceId() }.getOrNull()
            if (wsId == null) {
                _state.update {
                    it.copy(
                        isSavingBudget = false,
                        errorMessage = UiText.Res("budget_vm_workspace_not_ready")
                    )
                }
                return@launch
            }
            runCatching {
                management.configureWorkspaceBudget(
                    BudgetPolicyManagementService.ConfigureWorkspaceBudgetRequest(
                        workspaceId = wsId,
                        limitMicroUnits = amount,
                        currency = currency,
                        overagePolicy = overagePolicy,
                        periodStartEpochMs = nowEpochMs(),
                        periodEndEpochMs = nowEpochMs() + days.toLong() * 86_400_000L
                    )
                )
            }.onSuccess { outcome ->
                _state.update {
                    it.copy(
                        isSavingBudget = false,
                        managementMessage = when (outcome) {
                            is BudgetPolicyManagementService.ConfigureOutcome.Created ->
                                UiText.Res("budget_vm_config_created")
                            is BudgetPolicyManagementService.ConfigureOutcome.NewVersion ->
                                UiText.Res("budget_vm_config_new_version")
                            is BudgetPolicyManagementService.ConfigureOutcome.NewPeriod ->
                                UiText.Res("budget_vm_config_new_period")
                            is BudgetPolicyManagementService.ConfigureOutcome.Unchanged ->
                                UiText.Res("budget_vm_config_unchanged")
                        }
                    )
                }
                refreshManagementState()
            }.onFailure { failure ->
                _state.update {
                    it.copy(
                        isSavingBudget = false,
                        errorMessage = UiText.Res("budget_vm_config_failed", listOf(failure.localizedMessage ?: ""))
                    )
                }
            }
        }
    }

    /**
     * STAGE 2B (WS-F) — save verified pricing evidence through the
     * management path. Prices are per MILLION tokens entered as STRINGS
     * and parsed with exact decimal arithmetic; the currency is explicit
     * (WS-F: a missing currency is never silently guessed — the caller
     * supplies its explicit default and the parser validates it);
     * [evidenceReference] (WS-D) records what the price was attested
     * against (user-attested accuracy, never independent verification).
     */
    fun savePricing(
        providerId: String,
        serviceId: String?,
        modelId: String?,
        inputPricePerMillionText: String?,
        outputPricePerMillionText: String?,
        cachedInputPricePerMillionText: String?,
        currencyText: String,
        billingClass: BillingClass = BillingClass.PAID,
        effectiveUntilEpochMs: Long? = null,
        sourceNote: String? = null,
        evidenceReference: String? = null
    ) {
        val management = pricingManagement
        if (management == null) {
            _state.update { it.copy(errorMessage = UiText.Res("budget_vm_pricing_mgmt_unavailable")) }
            return
        }
        // ---- WS-F: exact-decimal parsing of the optional price fields.
        //      Empty text = price not published (null); invalid text =
        //      VISIBLE error, never a silent zero.
        fun parseOptional(text: String?, label: String): MoneyInput.Parsed? {
            val trimmed = text?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            return MoneyInput.parseMicroUnits(trimmed).also { parsed ->
                if (parsed is MoneyInput.Parsed.Invalid) {
                    _state.update {
                        // PHASE 3 (closure wave): label + parser reason ride as
                        // EMBEDDED durable envelopes — resolved together at the
                        // display boundary (decodeSpan), fixed label-first order.
                        it.copy(inputError = UiText.Raw("$label: ${parsed.reason}"))
                    }
                }
            }
        }

        val inputParsed = parseOptional(inputPricePerMillionText, ServiceMessageCodec.encode("budget_vm_label_input_price"))
        if (inputParsed is MoneyInput.Parsed.Invalid) return
        val outputParsed = parseOptional(outputPricePerMillionText, ServiceMessageCodec.encode("budget_vm_label_output_price"))
        if (outputParsed is MoneyInput.Parsed.Invalid) return
        val cachedParsed = parseOptional(cachedInputPricePerMillionText, ServiceMessageCodec.encode("budget_vm_label_cached_price"))
        if (cachedParsed is MoneyInput.Parsed.Invalid) return

        val currency = MoneyInput.parseCurrency(currencyText)
        if (currency == null) {
            _state.update { it.copy(inputError = UiText.Res("budget_vm_invalid_currency")) }
            return
        }
        val inputMicro = (inputParsed as? MoneyInput.Parsed.Micro)?.microUnits
        val outputMicro = (outputParsed as? MoneyInput.Parsed.Micro)?.microUnits
        val cachedMicro = (cachedParsed as? MoneyInput.Parsed.Micro)?.microUnits
        if (inputMicro == null && outputMicro == null && cachedMicro == null) {
            _state.update { it.copy(inputError = UiText.Res("budget_vm_pricing_needs_one_price")) }
            return
        }

        _state.update { it.copy(isSavingPricing = true, managementMessage = null, inputError = null) }
        viewModelScope.launch {
            runCatching {
                management.registerUserConfiguredPricing(
                    PricingManagementService.UserPricingRequest(
                        providerId = providerId,
                        serviceId = serviceId?.takeIf { it.isNotBlank() },
                        modelId = modelId?.takeIf { it.isNotBlank() },
                        inputPriceMicroPerMillion = inputMicro,
                        outputPriceMicroPerMillion = outputMicro,
                        cachedInputPriceMicroPerMillion = cachedMicro,
                        currency = currency,
                        billingClass = billingClass,
                        effectiveFromEpochMs = nowEpochMs(),
                        effectiveUntilEpochMs = effectiveUntilEpochMs,
                        sourceNote = sourceNote,
                        evidenceReference = evidenceReference?.takeIf { it.isNotBlank() }
                    )
                )
            }.onSuccess { outcome ->
                _state.update {
                    it.copy(
                        isSavingPricing = false,
                        managementMessage = when (outcome) {
                            is PricingManagementService.RegisterOutcome.Registered -> {
                                // PHASE 3 (closure wave): the composed outcome — the
                                // main sentence by sync result, the identity warning
                                // as an ordered Joined part (the established
                                // wave-2 mechanism).
                                val main = if (outcome.catalogSyncFailure != null) {
                                    UiText.Res("budget_vm_pricing_registered_sync_failed")
                                } else {
                                    UiText.Res("budget_vm_pricing_registered")
                                }
                                when (outcome.identityStatus) {
                                    PricingManagementService.PricingIdentityStatus.PROVIDER_UNKNOWN ->
                                        UiText.Joined(listOf(main, UiText.Res("budget_vm_pricing_warn_provider_unknown")))
                                    PricingManagementService.PricingIdentityStatus.PROVIDER_FOUND_SERVICE_UNKNOWN ->
                                        UiText.Joined(listOf(main, UiText.Res("budget_vm_pricing_warn_service_unknown")))
                                    else -> main
                                }
                            }
                            is PricingManagementService.RegisterOutcome.Unchanged ->
                                UiText.Res("budget_vm_pricing_unchanged")
                        }
                    )
                }
                refreshManagementState()
            }.onFailure { failure ->
                _state.update {
                    it.copy(
                        isSavingPricing = false,
                        errorMessage = UiText.Res("budget_vm_pricing_register_failed", listOf(failure.localizedMessage ?: ""))
                    )
                }
            }
        }
    }

    /** STAGE 2B (WS-C) — the catalog-mirror recovery action. */
    fun resyncPricingCatalog() {
        val management = pricingManagement ?: return
        viewModelScope.launch {
            runCatching { management.resyncPricingCatalog() }
                .onSuccess { sync ->
                    _state.update {
                        it.copy(
                            managementMessage = UiText.Res("budget_vm_resync_done", listOf(sync.versionsCreated))
                        )
                    }
                    refreshManagementState()
                }
                .onFailure { failure ->
                    _state.update {
                        it.copy(errorMessage = UiText.Res("budget_vm_resync_failed", listOf(failure.localizedMessage ?: "")))
                    }
                }
        }
    }

    /**
     * STAGE 2C — register an immutable FX rule through the management
     * surface. Raw editor STRINGS validated BEFORE any write (WS-F
     * discipline): currencies via [MoneyInput.parseCurrency], the rate via
     * [FxRateInput.parse] (exact decimal, strictly positive).
     *
     * PHASE 6 (§6.7 — no raw epoch-ms user fields): the effective window
     * arrives as PARSED EPOCH VALUES from the presentation layer (the
     * editor parses its human `yyyy-MM-dd` fields — blank "from" = now,
     * blank "until" = open-ended — and shows a live formatted preview);
     * the SEMANTIC contract stays HERE: from must strictly precede until.
     * Invalid input is a VISIBLE error; a conflicting duplicate / rejected
     * registration is surfaced honestly — never a silent overwrite.
     */
    fun registerFxRule(
        fromCurrencyText: String,
        toCurrencyText: String,
        rateText: String,
        effectiveFromEpochMs: Long?,
        effectiveUntilEpochMs: Long?,
        sourceAuthorityText: String
    ) {
        val management = fxRuleManagement
        if (management == null) {
            _state.update { it.copy(errorMessage = UiText.Res("budget_vm_fx_mgmt_unavailable")) }
            return
        }
        val from = MoneyInput.parseCurrency(fromCurrencyText)
        if (from == null) {
            _state.update { it.copy(inputError = UiText.Res("budget_vm_invalid_from_currency")) }
            return
        }
        val to = MoneyInput.parseCurrency(toCurrencyText)
        if (to == null) {
            _state.update { it.copy(inputError = UiText.Res("budget_vm_invalid_to_currency")) }
            return
        }
        if (from == to) {
            _state.update { it.copy(inputError = UiText.Res("budget_vm_same_currency")) }
            return
        }
        val rate = when (val parsed = FxRateInput.parse(rateText)) {
            is FxRateInput.Parsed.Rate -> parsed.ratePrecise
            is FxRateInput.Parsed.Invalid -> {
                _state.update { it.copy(inputError = UiText.Raw(parsed.reason)) }
                return
            }
        }
        // The ViewModel is the ONE clock authority of this form (the
        // pre-phase-6 contract preserved): a BLANK "from" = now (the
        // injected clock, never a wall clock), a blank "until" =
        // open-ended. The sheet's human date fields parse to epoch-ms and
        // pass NULL when blank — the resolution stays here.
        val effectiveFrom = effectiveFromEpochMs ?: nowEpochMs()
        val effectiveUntil = effectiveUntilEpochMs
        if (effectiveUntil != null && effectiveFrom >= effectiveUntil) {
            _state.update { it.copy(inputError = UiText.Res("budget_vm_invalid_fx_window")) }
            return
        }
        val authority = sourceAuthorityText.trim().ifBlank { "operator" }
        _state.update { it.copy(isSavingFxRule = true, managementMessage = null, inputError = null) }
        viewModelScope.launch {
            runCatching {
                management.registerRule(
                    fromCurrency = from,
                    toCurrency = to,
                    ratePrecise = rate,
                    effectiveFromEpochMs = effectiveFrom,
                    effectiveUntilEpochMs = effectiveUntil,
                    sourceAuthority = authority
                )
            }.onSuccess { outcome ->
                _state.update {
                    it.copy(
                        isSavingFxRule = false,
                        managementMessage = when (outcome) {
                            is FxRuleManagementService.RegisterOutcome.Registered ->
                                UiText.Res("budget_vm_fx_registered", listOf(outcome.ruleId))
                            is FxRuleManagementService.RegisterOutcome.Replayed ->
                                UiText.Res("budget_vm_fx_replayed", listOf(outcome.ruleId))
                            is FxRuleManagementService.RegisterOutcome.Rejected ->
                                UiText.Res("budget_vm_fx_rejected", listOf(outcome.reason))
                        }
                    )
                }
                refreshManagementState()
            }.onFailure { failure ->
                _state.update {
                    it.copy(
                        isSavingFxRule = false,
                        errorMessage = UiText.Res("budget_vm_fx_register_failed", listOf(failure.localizedMessage ?: ""))
                    )
                }
            }
        }
    }

    /**
     * FIW Stage 3 — the entitlement REGISTRATION action (the engine's own
     * shape validation; honest field-level errors; verification stays
     * UNKNOWN — a user-registered record is not provider evidence).
     *
     * PHASE 6 (§6.7 — no raw epoch-ms user fields): the validity window
     * arrives as PARSED EPOCH VALUES from the presentation layer (the
     * editor parses its human `yyyy-MM-dd` fields with a live formatted
     * preview); the ordering SEMANTIC stays HERE.
     */
    fun registerEntitlement(
        providerIdText: String,
        scopeIdText: String,
        entitlementType: String,
        valueKind: String,
        quantityLimitText: String,
        unitText: String,
        monetaryLimitText: String,
        currencyText: String,
        creditLimitText: String,
        creditUnitText: String,
        startsAtEpochMs: Long?,
        expiresAtEpochMs: Long?,
        resetPolicyText: String
    ) {
        val management = entitlementManagement
        if (management == null) {
            _state.update { it.copy(errorMessage = UiText.Res("budget_vm_entitlements_mgmt_unavailable")) }
            return
        }
        if (providerIdText.isBlank() || scopeIdText.isBlank()) {
            _state.update { it.copy(inputError = UiText.Res("budget_vm_entitlement_required_fields")) }
            return
        }
        // Value-shape fields are parsed to their typed forms EXACTLY (no
        // silent coercion): quantity/credit = decimal strings, monetary =
        // micro-units via the SAME MoneyInput parser the budget editor uses.
        val quantity = quantityLimitText.trim().takeIf { it.isNotEmpty() }
        if (quantity != null && quantity.toBigDecimalOrNull() == null) {
            _state.update { it.copy(inputError = UiText.Res("budget_vm_invalid_quantity")) }
            return
        }
        val credit = creditLimitText.trim().takeIf { it.isNotEmpty() }
        if (credit != null && credit.toBigDecimalOrNull() == null) {
            _state.update { it.copy(inputError = UiText.Res("budget_vm_invalid_credit")) }
            return
        }
        var monetaryMicro: Long? = null
        if (monetaryLimitText.isNotBlank()) {
            when (val parsed = MoneyInput.parseMicroUnits(monetaryLimitText)) {
                is MoneyInput.Parsed.Micro -> monetaryMicro = parsed.microUnits
                is MoneyInput.Parsed.Invalid -> {
                    _state.update { it.copy(inputError = UiText.Raw(
                                ServiceMessageCodec.encode("budget_vm_invalid_monetary") +
                                    ": " + parsed.reason
                            )) }
                    return
                }
            }
        }
        val currency = currencyText.trim().takeIf { it.isNotEmpty() }
        if (currency != null && MoneyInput.parseCurrency(currency) == null) {
            _state.update { it.copy(inputError = UiText.Res("budget_vm_invalid_currency_period")) }
            return
        }
        val startsAt = startsAtEpochMs
        val expiresAt = expiresAtEpochMs
        if (startsAt != null && expiresAt != null && startsAt >= expiresAt) {
            _state.update { it.copy(inputError = UiText.Res("budget_vm_invalid_entitlement_window")) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isSavingEntitlement = true, managementMessage = null, inputError = null) }
            runCatching {
                management.registerEntitlement(
                    com.example.application.budget.EntitlementManagementService.RegistrationSpec(
                        providerId = providerIdText.trim(),
                        applicabilityScopeId = scopeIdText.trim(),
                        entitlementType = entitlementType,
                        valueKind = valueKind,
                        quantityLimitPrecise = quantity,
                        unitId = unitText.trim().takeIf { it.isNotEmpty() },
                        monetaryLimitMicroUnits = monetaryMicro,
                        currency = currency,
                        creditLimitPrecise = credit,
                        creditUnitId = creditUnitText.trim().takeIf { it.isNotEmpty() },
                        startsAtEpochMs = startsAt,
                        expiresAtEpochMs = expiresAt,
                        resetPolicy = resetPolicyText.trim().takeIf { it.isNotEmpty() }
                    )
                )
            }.onSuccess { outcome ->
                _state.update {
                    it.copy(
                        isSavingEntitlement = false,
                        managementMessage = when (outcome) {
                            is com.example.application.budget.EntitlementManagementService.RegistrationOutcome.Registered ->
                                UiText.Res("budget_vm_entitlement_registered", listOf(outcome.entitlementId.take(18)))
                            is com.example.application.budget.EntitlementManagementService.RegistrationOutcome.Replayed ->
                                UiText.Res("budget_vm_entitlement_replayed")
                            is com.example.application.budget.EntitlementManagementService.RegistrationOutcome.Rejected ->
                                UiText.Res("budget_vm_entitlement_rejected", listOf(outcome.reason))
                        }
                    )
                }
                refreshManagementState()
            }.onFailure { failure ->
                _state.update {
                    it.copy(
                        isSavingEntitlement = false,
                        errorMessage = UiText.Res("budget_vm_entitlement_register_failed", listOf(failure.localizedMessage ?: ""))
                    )
                }
            }
        }
    }

    /**
     * Stage 2 — the honest knowledge probe behind the pricing form: is the
     * price for this provider/service/model KNOWN (and from where) or
     * UNKNOWN? UNKNOWN is a real answer, never a fabricated price.
     */
    fun checkPricing(providerId: String, serviceId: String?, modelId: String?) {
        val economics = legacyEconomics
        if (economics == null) {
            _state.update { it.copy(formPricingResolution = null) }
            return
        }
        viewModelScope.launch {
            runCatching {
                economics.resolvePricing(
                    providerId = providerId.takeIf { it.isNotBlank() },
                    serviceId = serviceId?.takeIf { it.isNotBlank() },
                    modelId = modelId?.takeIf { it.isNotBlank() }
                )
            }.onSuccess { resolution ->
                _state.update { it.copy(formPricingResolution = resolution) }
            }.onFailure {
                _state.update { it.copy(formPricingResolution = null) }
            }
        }
    }

    fun dismissError() {
        _state.update { it.copy(errorMessage = null) }
    }

    /** Dismisses the transient management message. */
    fun dismissManagementMessage() {
        _state.update { it.copy(managementMessage = null) }
    }

    /** Dismisses the editor validation error (WS-F). */
    fun dismissInputError() {
        _state.update { it.copy(inputError = null) }
    }
}
