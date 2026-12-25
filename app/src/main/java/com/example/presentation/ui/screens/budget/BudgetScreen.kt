package com.example.presentation.ui.screens.budget

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockClock
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.presentation.ui.format.uiString
import com.example.R
import com.example.domain.core.budget.PricingEntry
import com.example.infrastructure.persistence.dao.PeriodBalanceRow
import com.example.presentation.ui.format.displayDateTime
import com.example.presentation.ui.format.displayMicroCurrency
import com.example.presentation.viewmodel.BudgetViewModel

/**
 * ============================================================================
 * BudgetScreen — STAGE 7 observatory + STAGE 2 governance activation
 * ============================================================================
 *
 * STAGE 7 (unchanged): the READ-ONLY projection of the accounting core —
 * period balances with the live equation (limit / posted / holds /
 * available), the selected period's append-only ledger feed, its holds,
 * and the calculated cost by provider (I-37).
 *
 * STAGE 2 (this stage): the screen becomes the AUTHORITATIVE budget
 * management surface:
 *
 *  - THE AUTHORITY CARD: which budget governs this workspace RIGHT NOW — a
 *    modern accounting policy (name, version, window, limit, currency,
 *    overage behavior, live equation), a modern policy whose period has
 *    ENDED (honest warning: spending denied until a new period opens), the
 *    legacy allocation (transition not started), or NO authority (costs
 *    tracked, never denied — honest absence, never "unlimited").
 *  - THE BUDGET EDITOR: configure the modern policy through the production
 *    path (BudgetPolicyManagementService) — first policy, immutable new
 *    version on edit, new period on rollover; repeated identical saves are
 *    verified no-ops.
 *  - PRICING MANAGEMENT: the verified pricing path — list the evidence
 *    (prices, currency, provenance, effective windows) and register
 *    USER_CONFIG pricing; a live probe answers honestly whether a
 *    provider/model's price is KNOWN or UNKNOWN.
 *
 * Honesty contract (I-3): a monetary hard limit is only enforceable when
 * pricing is KNOWN; unknown-priced interactions proceed without a hold and
 * their actual cost lands at settlement — the UI says so explicitly.
 */
@Composable
fun BudgetScreen(
    viewModel: BudgetViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    val periodBalances by viewModel.periodBalances.collectAsState()
    val costByProvider by viewModel.costByProvider.collectAsState()
    // D-FIW-4 (continuation round 2): the actual-cost dimensions — ONE
    // atomic snapshot (model/agent/task).
    val costDimensions by viewModel.costDimensions.collectAsState()
    val ledgerEntries by viewModel.ledgerEntries.collectAsState()
    val holds by viewModel.holds.collectAsState()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("budget_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ---------- Header ----------
        item {
            Column(modifier = Modifier.padding(top = 8.dp, start = 16.dp, end = 16.dp)) {
                Text(
                    text = stringResource(R.string.budget_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.budget_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ---------- STAGE 2: the authority card ----------
        item {
            AuthorityCard(
                authority = state.authority,
                workspaceId = state.authorityWorkspaceId,
                onRefresh = { viewModel.refreshManagementState() }
            )
        }

        // ---------- STAGE 2: the budget editor (modern policy path) ----------
        item {
            BudgetEditorCard(
                state = state,
                onConfigure = { amount, currency, overage, days ->
                    viewModel.configureWorkspaceBudget(amount, currency, overage, days)
                }
            )
        }

        // ---------- Period balances ----------
        item {
            SectionTitle(text = stringResource(R.string.budget_section_periods, periodBalances.size))
        }
        if (periodBalances.isEmpty()) {
            item {
                HonestEmptyCard(
                    text = stringResource(R.string.budget_periods_empty)
                )
            }
        }
        items(periodBalances, key = { it.periodId }) { row ->
            PeriodBalanceCard(
                row = row,
                selected = row.periodId == state.selectedPeriodId,
                utilization = viewModel.utilization(row),
                lifecycle = viewModel.lifecycleOf(row),
                onClick = { viewModel.selectPeriod(row.periodId) }
            )
        }

        // ---------- Ledger (selected period) ----------
        if (state.selectedPeriodId != null) {
            item {
                SectionTitle(text = stringResource(R.string.budget_section_ledger, state.selectedPeriodId ?: ""))
            }
            if (ledgerEntries.isEmpty()) {
                item { HonestEmptyCard(text = stringResource(R.string.budget_ledger_empty)) }
            } else {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .testTag("budget_ledger_card"),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        )
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            ledgerEntries.take(50).forEachIndexed { index, entry ->
                                LedgerEntryRow(entry = entry)
                                if (index < minOf(ledgerEntries.size, 50) - 1) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                        modifier = Modifier.padding(vertical = 4.dp)
                                    )
                                }
                            }
                            if (ledgerEntries.size > 50) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = stringResource(R.string.budget_ledger_older, ledgerEntries.size - 50),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // ---------- Holds (selected period) ----------
            item {
                SectionTitle(text = stringResource(R.string.budget_section_holds, holds.size))
            }
            if (holds.isEmpty()) {
                item { HonestEmptyCard(text = stringResource(R.string.budget_holds_empty)) }
            } else {
                items(holds, key = { it.holdId }) { hold ->
                    HoldRow(hold = hold)
                }
            }
        }

        // ---------- STAGE 2: pricing management ----------
        item {
            SectionTitle(text = stringResource(R.string.budget_section_pricing, state.pricingEntries.size))
        }
        item {
            PricingManagementCard(
                state = state,
                onCheck = { provider, service, model ->
                    viewModel.checkPricing(provider, service, model)
                },
                onSave = { provider, service, model, inPrice, outPrice, currency, evidence ->
                    viewModel.savePricing(
                        providerId = provider,
                        serviceId = service,
                        modelId = model,
                        inputPricePerMillionText = inPrice,
                        outputPricePerMillionText = outPrice,
                        cachedInputPricePerMillionText = null,
                        currencyText = currency,
                        evidenceReference = evidence
                    )
                },
                onResync = { viewModel.resyncPricingCatalog() }
            )
        }
        if (state.pricingEntries.isEmpty()) {
            item {
                HonestEmptyCard(
                    text = stringResource(R.string.budget_pricing_empty)
                )
            }
        } else {
            items(state.pricingEntries, key = { it.id }) { entry ->
                PricingEntryCard(entry = entry)
            }
        }

        // ---------- STAGE 2C: FX rule management ----------
        item {
            SectionTitle(text = stringResource(R.string.budget_section_fx, state.fxRules.size))
        }
        item {
            FxManagementCard(
                state = state,
                onRegister = { from, to, rate, fromEpoch, untilEpoch, authority ->
                    viewModel.registerFxRule(from, to, rate, fromEpoch, untilEpoch, authority)
                }
            )
        }
        if (state.fxRules.isEmpty()) {
            item {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier.testTag("fx_empty_state")
                ) {
                    HonestEmptyCard(
                        text = stringResource(R.string.budget_fx_empty)
                    )
                }
            }
        } else {
            items(state.fxRules, key = { it.ruleId }) { rule ->
                FxRuleCard(rule = rule)
            }
        }

        // ---------- FIW Stage 3: entitlements management ----------
        item {
            SectionTitle(text = stringResource(R.string.budget_section_entitlements, state.entitlements.size))
        }
        item {
            EntitlementRegistrationCard(
                state = state,
                onRegister = { providerId, scopeId, type, valueKind, quantity, unit, monetary, currency, credit, creditUnit, startsAt, expiresAt, resetPolicy ->
                    viewModel.registerEntitlement(
                        providerId, scopeId, type, valueKind, quantity, unit,
                        monetary, currency, credit, creditUnit, startsAt, expiresAt, resetPolicy
                    )
                }
            )
        }
        if (state.entitlements.isEmpty()) {
            item {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier.testTag("entitlements_empty_state")
                ) {
                    HonestEmptyCard(
                        text = stringResource(R.string.budget_entitlements_empty)
                    )
                }
            }
        } else {
            items(state.entitlements, key = { it.entitlementId }) { entitlement ->
                EntitlementCard(entitlement = entitlement)
            }
        }

        // ---------- Cost by provider ----------
        item {
            SectionTitle(text = stringResource(R.string.budget_section_cost_by_provider, costByProvider.size))
        }
        if (costByProvider.isEmpty()) {
            item { HonestEmptyCard(text = stringResource(R.string.budget_cost_empty)) }
        } else {
            items(costByProvider, key = { it.providerId }) { row ->
                ProviderCostCard(row = row)
            }
        }

        // ---------- D-FIW-4 (continuation round 2): the ACTUAL-cost
        // dimensions (model / agent / task) — workspace-scoped,
        // (dimKey, currency)-grouped, ACTUAL and ESTIMATED sums in
        // SEPARATE fields, UNKNOWN counted. Currencies never merge.
        item {
            SectionTitle(text = stringResource(R.string.budget_section_cost_dims))
        }
        if (costDimensions.byModel.isEmpty() && costDimensions.byAgent.isEmpty() && costDimensions.byTask.isEmpty()) {
            item {
                HonestEmptyCard(
                    text = stringResource(R.string.budget_cost_dims_empty)
                )
            }
        } else {
            if (costDimensions.byModel.isNotEmpty()) {
                item { DimensionSectionHeader(stringResource(R.string.budget_dim_by_model)) }
                items(costDimensions.byModel, key = { "m_${it.dimKey}_${it.currency}" }) { row ->
                    CostDimensionCard(row = row, dimKind = stringResource(R.string.budget_dim_kind_model))
                }
            }
            if (costDimensions.byAgent.isNotEmpty()) {
                item { DimensionSectionHeader(stringResource(R.string.budget_dim_by_agent)) }
                items(costDimensions.byAgent, key = { "a_${it.dimKey}_${it.currency}" }) { row ->
                    CostDimensionCard(row = row, dimKind = stringResource(R.string.budget_dim_kind_agent))
                }
            }
            if (costDimensions.byTask.isNotEmpty()) {
                item { DimensionSectionHeader(stringResource(R.string.budget_dim_by_task)) }
                items(costDimensions.byTask, key = { "t_${it.dimKey}_${it.currency}" }) { row ->
                    CostDimensionCard(row = row, dimKind = stringResource(R.string.budget_dim_kind_task))
                }
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

// ---------------------------------------------------------------------------
// STAGE 2 — authority card, budget editor, pricing management
// ---------------------------------------------------------------------------

@Composable
private fun AuthorityCard(
    authority: com.example.application.budget.BudgetPolicyManagementService.WorkspaceBudgetAuthority?,
    workspaceId: String?,
    onRefresh: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("budget_authority_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = when (authority?.kind) {
                com.example.application.budget.BudgetPolicyManagementService.WorkspaceBudgetAuthority.AuthorityKind.MODERN_ACCOUNTING ->
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                com.example.application.budget.BudgetPolicyManagementService.WorkspaceBudgetAuthority.AuthorityKind.MODERN_PERIOD_ENDED ->
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            }
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = when (authority?.kind) {
                        com.example.application.budget.BudgetPolicyManagementService.WorkspaceBudgetAuthority.AuthorityKind.MODERN_ACCOUNTING -> Icons.Default.Savings
                        com.example.application.budget.BudgetPolicyManagementService.WorkspaceBudgetAuthority.AuthorityKind.MODERN_PERIOD_ENDED -> Icons.Default.LockClock
                        else -> Icons.Default.AttachMoney
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = workspaceId?.let { stringResource(R.string.budget_authority_title_ws, it) }
                        ?: stringResource(R.string.budget_authority_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            when (authority?.kind) {
                com.example.application.budget.BudgetPolicyManagementService.WorkspaceBudgetAuthority.AuthorityKind.MODERN_ACCOUNTING -> {
                    val policy = authority.modernPolicy
                    val balance = authority.modernBalance
                    Text(
                        text = stringResource(
                            R.string.budget_authority_modern,
                            policy?.budgetName ?: "—",
                            policy?.policyVersion ?: "—",
                            policy?.policyFamilyId?.takeLast(8) ?: "—"
                        ),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = stringResource(
                            R.string.budget_authority_period,
                            authority.modernPeriod?.let { displayDateTime(it.periodStartEpochMs) } ?: "—",
                            authority.modernPeriod?.let { displayDateTime(it.periodEndEpochMs) } ?: "—"
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    // Narrow layouts: the four equation stats reflow into a 2x2
                    // grid so each money value keeps >= 2x width at any size.
                    val statLimit: @Composable RowScope.() -> Unit = {
                        BalanceStat(
                            icon = Icons.Default.Savings,
                            label = stringResource(R.string.budget_stat_limit),
                            value = displayMicroCurrency(balance?.limitMicroUnits, policy?.currency ?: "USD"),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    val statPosted: @Composable RowScope.() -> Unit = {
                        BalanceStat(
                            icon = Icons.Default.Payments,
                            label = stringResource(R.string.budget_stat_posted),
                            value = displayMicroCurrency(balance?.postedEffectsMicroUnits, policy?.currency ?: "USD"),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    val statHolds: @Composable RowScope.() -> Unit = {
                        BalanceStat(
                            icon = Icons.Default.LockClock,
                            label = stringResource(R.string.budget_stat_holds),
                            value = displayMicroCurrency(balance?.activeHoldRemainingMicroUnits, policy?.currency ?: "USD"),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    val statAvailable: @Composable RowScope.() -> Unit = {
                        BalanceStat(
                            icon = Icons.Default.CheckCircle,
                            label = stringResource(R.string.budget_stat_available),
                            value = displayMicroCurrency(balance?.availableMicroUnits, policy?.currency ?: "USD"),
                            modifier = Modifier.weight(1f),
                            highlight = true
                        )
                    }
                    BoxWithConstraints {
                        if (maxWidth < 480.dp) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    statLimit()
                                    statPosted()
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    statHolds()
                                    statAvailable()
                                }
                            }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                statLimit()
                                statPosted()
                                statHolds()
                                statAvailable()
                            }
                        }
                    }
                    Text(
                        text = stringResource(R.string.budget_authority_overage, policy?.overagePolicy ?: "—"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                com.example.application.budget.BudgetPolicyManagementService.WorkspaceBudgetAuthority.AuthorityKind.MODERN_PERIOD_ENDED -> {
                    Text(
                        text = stringResource(R.string.budget_authority_period_ended, authority.modernPolicy?.budgetName ?: "—"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                com.example.application.budget.BudgetPolicyManagementService.WorkspaceBudgetAuthority.AuthorityKind.LEGACY_ALLOCATION -> {
                    val alloc = authority.legacyAllocation
                    Text(
                        text = stringResource(
                            R.string.budget_authority_legacy,
                            alloc?.allocated?.amountMicro?.toString() ?: stringResource(R.string.value_unknown),
                            alloc?.policy?.primaryAction()?.name ?: "—"
                        ),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = stringResource(R.string.budget_authority_legacy_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                com.example.application.budget.BudgetPolicyManagementService.WorkspaceBudgetAuthority.AuthorityKind.NONE -> {
                    Text(
                        text = stringResource(R.string.budget_authority_none),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                null -> {
                    Text(
                        text = stringResource(R.string.budget_authority_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.budget_authority_honesty_note),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BudgetEditorCard(
    state: com.example.presentation.viewmodel.BudgetViewModel.BudgetUiState,
    onConfigure: (String, String, String, String) -> Unit
) {
    var amountInput by remember { mutableStateOf("") }
    var currencyInput by remember { mutableStateOf("USD") }
    var overagePolicy by remember {
        mutableStateOf(com.example.application.budget.BudgetLedgerService.OVERAGE_HARD_LIMIT)
    }
    var periodDaysInput by remember { mutableStateOf("30") }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("budget_editor_card"),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = stringResource(R.string.budget_editor_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.budget_editor_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { amountInput = it },
                    label = { Text(stringResource(R.string.budget_editor_amount_label)) },
                    placeholder = { Text(stringResource(R.string.budget_editor_amount_hint)) },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("budget_editor_amount")
                )
                OutlinedTextField(
                    value = currencyInput,
                    onValueChange = { currencyInput = it },
                    label = { Text(stringResource(R.string.budget_currency_label)) },
                    placeholder = { Text("USD") },
                    singleLine = true,
                    modifier = Modifier
                        .width(96.dp)
                        .testTag("budget_editor_currency")
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.budget_editor_overage_title),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    com.example.application.budget.BudgetLedgerService.OVERAGE_HARD_LIMIT to stringResource(R.string.budget_overage_hard),
                    com.example.application.budget.BudgetLedgerService.OVERAGE_SOFT_LIMIT to stringResource(R.string.budget_overage_soft),
                    com.example.application.budget.BudgetLedgerService.OVERAGE_REQUIRE_APPROVAL to stringResource(R.string.budget_overage_approval)
                ).forEach { (value, label) ->
                    FilterChip(
                        selected = overagePolicy == value,
                        onClick = { overagePolicy = value },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("budget_editor_overage_$value")
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = periodDaysInput,
                onValueChange = { periodDaysInput = it },
                label = { Text(stringResource(R.string.budget_editor_period_days)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("budget_editor_period_days")
            )
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = {
                    // STAGE 2B (WS-F): raw strings — the ViewModel validates
                    // with exact decimal arithmetic and surfaces a VISIBLE
                    // error; nothing invalid is silently ignored or coerced.
                    onConfigure(amountInput, currencyInput, overagePolicy, periodDaysInput)
                },
                enabled = amountInput.isNotBlank() && !state.isSavingBudget,
                modifier = Modifier.testTag("budget_editor_save")
            ) {
                if (state.isSavingBudget) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.budget_editor_save))
                }
            }
            // STAGE 2B (WS-F): the editor's validation error channel —
            // invalid input is DISPLAYED, never silently dropped.
            state.inputError?.let { error ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = uiString(error),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("budget_editor_validation")
                )
            }
            state.managementMessage?.let {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    // PHASE 3 (closure wave): the bilingual UiText value.
                    text = uiString(it),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun PricingManagementCard(
    state: com.example.presentation.viewmodel.BudgetViewModel.BudgetUiState,
    onCheck: (String, String?, String?) -> Unit,
    onSave: (String, String?, String?, String?, String?, String, String?) -> Unit,
    onResync: () -> Unit
) {
    var providerInput by remember { mutableStateOf("") }
    var serviceInput by remember { mutableStateOf("") }
    var modelInput by remember { mutableStateOf("") }
    var inputPriceInput by remember { mutableStateOf("") }
    var outputPriceInput by remember { mutableStateOf("") }
    var currencyInput by remember { mutableStateOf("USD") }
    var evidenceInput by remember { mutableStateOf("") }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("pricing_management_card"),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = stringResource(R.string.budget_pricing_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.budget_pricing_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = providerInput,
                onValueChange = {
                    providerInput = it
                    onCheck(providerInput, serviceInput, modelInput)
                },
                label = { Text(stringResource(R.string.budget_pricing_provider_label)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pricing_form_provider")
            )
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = serviceInput,
                onValueChange = {
                    serviceInput = it
                    onCheck(providerInput, serviceInput, modelInput)
                },
                label = { Text(stringResource(R.string.budget_pricing_service_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = modelInput,
                onValueChange = {
                    modelInput = it
                    onCheck(providerInput, serviceInput, modelInput)
                },
                label = { Text(stringResource(R.string.budget_pricing_model_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(6.dp))
            val resolution = state.formPricingResolution
            if (providerInput.isNotBlank()) {
                Text(
                    text = when {
                        resolution == null -> stringResource(R.string.budget_pricing_unknown)
                        resolution.isUnknown -> stringResource(R.string.budget_pricing_unknown)
                        else -> stringResource(
                            R.string.budget_pricing_known,
                            resolution.matchedScope ?: "—",
                            resolution.resolvedEntry?.provenance ?: "—"
                        )
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        resolution?.isUnknown == false -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.testTag("pricing_form_knowledge")
                )
                Spacer(modifier = Modifier.height(6.dp))
            }
            // Narrow layouts: the two prices pair up and the currency code
            // drops to its own full-width line.
            val inputPriceField: @Composable RowScope.() -> Unit = {
                OutlinedTextField(
                    value = inputPriceInput,
                    onValueChange = { inputPriceInput = it },
                    label = { Text(stringResource(R.string.budget_pricing_input_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pricing_form_input_price")
                )
            }
            val outputPriceField: @Composable RowScope.() -> Unit = {
                OutlinedTextField(
                    value = outputPriceInput,
                    onValueChange = { outputPriceInput = it },
                    label = { Text(stringResource(R.string.budget_pricing_output_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pricing_form_output_price")
                )
            }
            BoxWithConstraints {
                if (maxWidth < 460.dp) {
                    Column {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            inputPriceField()
                            outputPriceField()
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = currencyInput,
                            onValueChange = { currencyInput = it },
                            label = { Text(stringResource(R.string.budget_currency_label)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pricing_form_currency")
                        )
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        inputPriceField()
                        outputPriceField()
                        OutlinedTextField(
                            value = currencyInput,
                            onValueChange = { currencyInput = it },
                            label = { Text(stringResource(R.string.budget_currency_label)) },
                            singleLine = true,
                            modifier = Modifier
                                .width(88.dp)
                                .testTag("pricing_form_currency")
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = evidenceInput,
                onValueChange = { evidenceInput = it },
                label = { Text(stringResource(R.string.budget_pricing_evidence_label)) },
                placeholder = { Text("https://provider.example.com/pricing") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pricing_form_evidence")
            )
            // STAGE 2B (WS-F/WS-C): the pricing form's validation + sync-
            // failure channels (the resync action is the recovery path).
            state.inputError?.let { error ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = uiString(error),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("pricing_form_validation")
                )
            }
            // PHASE 3 (closure wave): the recovery hint is keyed by MESSAGE
            // IDENTITY (the Res key), never by matching localized text —
            // the Arabic substring match could not survive translation.
            if (state.managementMessage carriesResKey "budget_vm_pricing_registered_sync_failed") {
                Spacer(modifier = Modifier.height(6.dp))
                TextButton(onClick = onResync, modifier = Modifier.testTag("pricing_form_resync")) {
                    Text(stringResource(R.string.budget_pricing_resync))
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = {
                    // STAGE 2B (WS-F): raw strings — the ViewModel parses with
                    // exact decimal arithmetic and shows a visible error for
                    // invalid input; the currency default is EXPLICIT here in
                    // the UI (never silently guessed downstream).
                    onSave(
                        providerInput.trim(),
                        serviceInput.trim(),
                        modelInput.trim(),
                        inputPriceInput,
                        outputPriceInput,
                        currencyInput.ifBlank { "USD" },
                        evidenceInput.trim().ifBlank { null }
                    )
                },
                enabled = providerInput.isNotBlank() &&
                    (inputPriceInput.isNotBlank() || outputPriceInput.isNotBlank()) &&
                    !state.isSavingPricing,
                modifier = Modifier.testTag("pricing_form_save")
            ) {
                if (state.isSavingPricing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.budget_pricing_save))
                }
            }
        }
    }
}

@Composable
private fun PricingEntryCard(entry: com.example.domain.core.budget.PricingEntry) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("pricing_entry_${entry.id}"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Icon(
                Icons.Default.AttachMoney,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${entry.providerId} • ${entry.scope.name}" +
                        (entry.modelId?.let { " • $it" } ?: "") +
                        (entry.serviceId?.let { " • $it" } ?: ""),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = buildString {
                        entry.inputPricePerMillion?.let { price ->
                            append(stringResource(R.string.budget_pricing_input_price_line, displayMicroCurrency(price.amountMicro, price.currency)))
                        }
                        entry.outputPricePerMillion?.let { price ->
                            append(stringResource(R.string.budget_pricing_output_price_line, displayMicroCurrency(price.amountMicro, price.currency)))
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.budget_pricing_source_line, entry.provenance, displayDateTime(entry.effectiveFromEpochMs)) +
                        (entry.effectiveToEpochMs?.let { stringResource(R.string.budget_until, displayDateTime(it)) }
                            ?: stringResource(R.string.budget_no_end)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = if (entry.provenance.startsWith("USER_CONFIG")) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                }
            ) {
                // STAGE 2B (WS-D): honest provenance — user-entered evidence is
                // NOT independently verified. The badge says exactly that;
                // the evidence reference (if recorded) is shown beneath it.
                Text(
                    text = if (entry.provenance.startsWith("USER_CONFIG")) {
                        stringResource(R.string.budget_pricing_user_config_badge)
                    } else entry.provenance,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .widthIn(max = 96.dp)
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                )
            }
        }
    }
    if (entry.provenance.startsWith("USER_CONFIG") && entry.provenance.contains("|ref=")) {
        Text(
            text = stringResource(R.string.budget_pricing_evidence_ref, entry.provenance.substringAfter("|ref=")),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 28.dp)
        )
    }
}

// ---------------------------------------------------------------------------
// STAGE 2C — FX rule management (registered operator evidence, never
// independently verified exchange rates; rules are IMMUTABLE — a correction
// is a NEW rule with a NEW window)
// ---------------------------------------------------------------------------

@Composable
private fun FxManagementCard(
    state: com.example.presentation.viewmodel.BudgetViewModel.BudgetUiState,
    onRegister: (String, String, String, String, String, String) -> Unit
) {
    var fromInput by remember { mutableStateOf("") }
    var toInput by remember { mutableStateOf("") }
    var rateInput by remember { mutableStateOf("") }
    var fromEpochInput by remember { mutableStateOf("") }
    var untilEpochInput by remember { mutableStateOf("") }
    var authorityInput by remember { mutableStateOf("") }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("fx_management_card"),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = stringResource(R.string.budget_fx_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.budget_fx_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("fx_form_honesty_note")
            )
            Spacer(modifier = Modifier.height(10.dp))
            // Narrow layouts: from/to pair up and the rate takes its own
            // full-width line.
            val fxFromField: @Composable RowScope.() -> Unit = {
                OutlinedTextField(
                    value = fromInput,
                    onValueChange = { fromInput = it },
                    label = { Text(stringResource(R.string.budget_fx_from_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("fx_form_from")
                )
            }
            val fxToField: @Composable RowScope.() -> Unit = {
                OutlinedTextField(
                    value = toInput,
                    onValueChange = { toInput = it },
                    label = { Text(stringResource(R.string.budget_fx_to_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("fx_form_to")
                )
            }
            BoxWithConstraints {
                if (maxWidth < 460.dp) {
                    Column {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            fxFromField()
                            fxToField()
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = rateInput,
                            onValueChange = { rateInput = it },
                            label = { Text(stringResource(R.string.budget_fx_rate_label)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("fx_form_rate")
                        )
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        fxFromField()
                        fxToField()
                        OutlinedTextField(
                            value = rateInput,
                            onValueChange = { rateInput = it },
                            label = { Text(stringResource(R.string.budget_fx_rate_label)) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("fx_form_rate")
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = fromEpochInput,
                    onValueChange = { fromEpochInput = it },
                    label = { Text(stringResource(R.string.budget_fx_from_epoch_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("fx_form_from_epoch")
                )
                OutlinedTextField(
                    value = untilEpochInput,
                    onValueChange = { untilEpochInput = it },
                    label = { Text(stringResource(R.string.budget_fx_until_epoch_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("fx_form_until_epoch")
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = authorityInput,
                onValueChange = { authorityInput = it },
                label = { Text(stringResource(R.string.budget_fx_authority_label)) },
                placeholder = { Text("operator") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("fx_form_authority")
            )
            state.inputError?.let { error ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = uiString(error),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("fx_form_validation")
                )
            }
            state.managementMessage?.let { message ->
                // PHASE 3 (closure wave): the FX-rule outcome card keys on
                // MESSAGE IDENTITY (the Res keys), never localized text.
                val isFxOutcome = message carriesResKey "budget_vm_fx_registered" ||
                    message carriesResKey "budget_vm_fx_replayed" ||
                    message carriesResKey "budget_vm_fx_rejected"
                if (isFxOutcome) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = uiString(message),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("fx_form_message")
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = {
                    onRegister(
                        fromInput.trim(),
                        toInput.trim(),
                        rateInput,
                        fromEpochInput.trim(),
                        untilEpochInput.trim(),
                        authorityInput.trim()
                    )
                },
                enabled = fromInput.isNotBlank() &&
                    toInput.isNotBlank() &&
                    rateInput.isNotBlank() &&
                    !state.isSavingFxRule,
                modifier = Modifier.testTag("fx_form_save")
            ) {
                if (state.isSavingFxRule) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.budget_fx_save))
                }
            }
        }
    }
}

@Composable
private fun FxRuleCard(rule: com.example.application.budget.FxRuleManagementService.FxRuleView) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("fx_rule_${rule.ruleId}"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Icon(
                Icons.Default.CurrencyExchange,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${rule.fromCurrency} ← ${rule.toCurrency} • ${rule.ratePrecise}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.budget_fx_effective_from, displayDateTime(rule.effectiveFromEpochMs)) +
                        (rule.effectiveUntilEpochMs?.let { stringResource(R.string.budget_until, displayDateTime(it)) }
                            ?: stringResource(R.string.budget_fx_open_ended_suffix)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.budget_fx_evidence_line, rule.sourceAuthority, rule.rateDirection, rule.roundingPolicy),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = when (rule.applicability) {
                    com.example.application.budget.FxRuleManagementService.RuleApplicability.ACTIVE_NOW,
                    com.example.application.budget.FxRuleManagementService.RuleApplicability.OPEN_ENDED_ACTIVE ->
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                }
            ) {
                Text(
                    text = when (rule.applicability) {
                        com.example.application.budget.FxRuleManagementService.RuleApplicability.ACTIVE_NOW -> stringResource(R.string.budget_fx_applicability_active)
                        com.example.application.budget.FxRuleManagementService.RuleApplicability.OPEN_ENDED_ACTIVE -> stringResource(R.string.budget_fx_applicability_open)
                        com.example.application.budget.FxRuleManagementService.RuleApplicability.NOT_YET_EFFECTIVE -> stringResource(R.string.budget_fx_applicability_not_yet)
                        com.example.application.budget.FxRuleManagementService.RuleApplicability.EXPIRED -> stringResource(R.string.budget_fx_applicability_expired)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .widthIn(max = 96.dp)
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                        .testTag("fx_rule_applicability")
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Pieces
// ---------------------------------------------------------------------------

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

@Composable
private fun HonestEmptyCard(text: String) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(14.dp)
        )
    }
}

@Composable
private fun PeriodBalanceCard(
    row: PeriodBalanceRow,
    selected: Boolean,
    utilization: com.example.application.budget.BudgetDashboardService.Utilization,
    lifecycle: com.example.application.budget.BudgetDashboardService.PeriodLifecycle,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clickable(onClick = onClick)
            .testTag("budget_period_${row.periodId}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (selected) Icons.Default.Savings else Icons.Default.AttachMoney,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = row.periodId,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                // STAGE 2B (WS-B): the DERIVED lifecycle badge — the period's
                // displayed state reflects its actual lifecycle (a window that
                // passed never shows as merely OPEN; outstanding obligations
                // are named).
                PeriodLifecycleBadge(lifecycle = lifecycle)
                if (selected) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                    ) {
                        Text(
                            text = stringResource(R.string.budget_period_selected_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.budget_period_window, displayDateTime(row.periodStartEpochMs), displayDateTime(row.periodEndEpochMs)) +
                    // STAGE 2B (WS-E): the scope of every displayed period is
                    // distinguishable (workspace id when the row carries it).
                    (row.scopePlatformObjectId?.let { stringResource(R.string.budget_period_scope, it) } ?: ""),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            // Narrow layouts: the four equation stats reflow into a 2x2 grid
            // so each money value keeps >= 2x width at any size.
            val statLimit: @Composable RowScope.() -> Unit = {
                BalanceStat(
                    icon = Icons.Default.Savings,
                    label = stringResource(R.string.budget_stat_limit),
                    value = displayMicroCurrency(row.limitMicroUnits, stringResource(R.string.budget_micro_unit)),
                    modifier = Modifier.weight(1f)
                )
            }
            val statPosted: @Composable RowScope.() -> Unit = {
                BalanceStat(
                    icon = Icons.Default.Payments,
                    label = stringResource(R.string.budget_stat_posted),
                    value = displayMicroCurrency(row.postedEffectsMicroUnits, stringResource(R.string.budget_micro_unit)),
                    modifier = Modifier.weight(1f)
                )
            }
            val statHolds: @Composable RowScope.() -> Unit = {
                BalanceStat(
                    icon = Icons.Default.LockClock,
                    label = stringResource(R.string.budget_stat_holds),
                    value = displayMicroCurrency(row.remainingHoldMicroUnits, stringResource(R.string.budget_micro_unit)),
                    modifier = Modifier.weight(1f)
                )
            }
            val statAvailable: @Composable RowScope.() -> Unit = {
                BalanceStat(
                    icon = Icons.Default.CheckCircle,
                    label = stringResource(R.string.budget_stat_available),
                    value = displayMicroCurrency(row.availableMicroUnits(), stringResource(R.string.budget_micro_unit)),
                    modifier = Modifier.weight(1f),
                    highlight = true
                )
            }
            BoxWithConstraints {
                if (maxWidth < 480.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            statLimit()
                            statPosted()
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            statHolds()
                            statAvailable()
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        statLimit()
                        statPosted()
                        statHolds()
                        statAvailable()
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            UtilizationLine(
                postedToLimit = utilization.postedToLimit,
                holdsToLimit = utilization.holdsToLimit
            )
        }
    }
}

/** The utilization derivation type alias keeps the card decoupled from VM internals. */

/** STAGE 2B (WS-B) — the derived lifecycle badge of a displayed period. */
@Composable
private fun PeriodLifecycleBadge(
    lifecycle: com.example.application.budget.BudgetDashboardService.PeriodLifecycle
) {
    val (label, color) = when (lifecycle) {
        com.example.application.budget.BudgetDashboardService.PeriodLifecycle.ACTIVE ->
            stringResource(R.string.budget_lifecycle_active) to MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        com.example.application.budget.BudgetDashboardService.PeriodLifecycle.ENDED ->
            stringResource(R.string.budget_lifecycle_ended) to MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        com.example.application.budget.BudgetDashboardService.PeriodLifecycle.ENDED_WITH_OUTSTANDING_HOLDS ->
            stringResource(R.string.budget_lifecycle_ended_with_holds) to MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
        com.example.application.budget.BudgetDashboardService.PeriodLifecycle.SUPERSEDED ->
            stringResource(R.string.budget_lifecycle_superseded) to MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        com.example.application.budget.BudgetDashboardService.PeriodLifecycle.SUPERSEDED_WITH_OUTSTANDING_HOLDS ->
            stringResource(R.string.budget_lifecycle_superseded_with_holds) to MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
        com.example.application.budget.BudgetDashboardService.PeriodLifecycle.CLOSED ->
            stringResource(R.string.budget_lifecycle_closed) to MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color,
        modifier = Modifier.testTag("period_lifecycle_badge")
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun UtilizationLine(postedToLimit: Float, holdsToLimit: Float) {
    val postedPct = if (postedToLimit.isNaN()) null else (postedToLimit * 100).toInt()
    val holdsPct = if (holdsToLimit.isNaN()) null else (holdsToLimit * 100).toInt()
    val text = when {
        postedPct == null && holdsPct == null -> stringResource(R.string.budget_utilization_no_limit)
        else -> buildString {
            append(stringResource(R.string.budget_utilization_prefix))
            append(postedPct?.let { "$it%" } ?: "—")
            append(stringResource(R.string.budget_utilization_posted))
            append(holdsPct?.let { "$it%" } ?: "—")
            append(stringResource(R.string.budget_utilization_holds))
        }
    }
    val warning = (postedPct ?: 0) >= 80 || (holdsPct ?: 0) >= 80
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = when {
            warning -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    )
}

@Composable
private fun BalanceStat(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = if (highlight) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
        else MaterialTheme.colorScheme.surface.copy(alpha = 0.5f)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LedgerEntryRow(entry: com.example.infrastructure.persistence.entities.BudgetLedgerEntryEntity) {
    val (typeLabel, typeColor) = when (entry.entryType) {
        "SETTLE" -> stringResource(R.string.budget_entry_settle) to MaterialTheme.colorScheme.primary
        "RELEASE" -> stringResource(R.string.budget_entry_release) to MaterialTheme.colorScheme.tertiary
        "CONSUMPTION" -> stringResource(R.string.budget_entry_consumption) to MaterialTheme.colorScheme.secondary
        "REVERSAL" -> stringResource(R.string.budget_entry_reversal) to MaterialTheme.colorScheme.error
        "ADJUSTMENT" -> stringResource(R.string.budget_entry_adjustment) to Color(0xFFF59E0B)
        else -> entry.entryType to MaterialTheme.colorScheme.outline
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .testTag("budget_entry_${entry.entryId}")
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = typeLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = typeColor
            )
            Text(
                text = stringResource(R.string.budget_entry_meta, displayDateTime(entry.entryTimestampEpochMs), entry.entryBasis, entry.currency),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            text = displayMicroCurrency(entry.availableEffectMicroUnits, entry.currency),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = if (entry.availableEffectMicroUnits >= 0) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.error,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(min = 72.dp)
        )
    }
}

@Composable
private fun HoldRow(hold: com.example.infrastructure.persistence.entities.BudgetHoldEntity) {
    val (statusLabel, statusColor) = when (hold.status) {
        "ACTIVE" -> stringResource(R.string.budget_hold_active) to MaterialTheme.colorScheme.primary
        "SETTLED" -> stringResource(R.string.budget_hold_settled) to MaterialTheme.colorScheme.tertiary
        "PARTIALLY_SETTLED" -> stringResource(R.string.budget_hold_partially_settled) to Color(0xFFF59E0B)
        "RELEASED" -> stringResource(R.string.budget_hold_released) to MaterialTheme.colorScheme.outline
        "EXPIRED" -> stringResource(R.string.budget_hold_expired) to MaterialTheme.colorScheme.outline
        else -> hold.status to MaterialTheme.colorScheme.outline
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("budget_hold_${hold.holdId}"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Icon(
                if (hold.status == "ACTIVE") Icons.Default.Lock else Icons.Default.LockClock,
                contentDescription = null,
                tint = statusColor,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = hold.reason ?: stringResource(R.string.budget_hold_default_reason, hold.holdId.takeLast(8)),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        append(displayDateTime(hold.createdAtEpochMs))
                        hold.expiresAtEpochMs?.let { append(stringResource(R.string.budget_hold_expires, displayDateTime(it))) }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = displayMicroCurrency(hold.holdAmountMicroUnits, hold.currency),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = statusColor.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// D-FIW-4 (continuation round 2) — the ACTUAL-cost dimension cards
// ---------------------------------------------------------------------------

@Composable
private fun DimensionSectionHeader(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 4.dp)
    )
}

@Composable
private fun CostDimensionCard(
    row: com.example.infrastructure.persistence.dao.CostDimensionRow,
    dimKind: String
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("budget_cost_dim_${row.dimKey}_${row.currency}"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "$dimKind: ${row.dimKey}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                // The currency label rides the amount — currencies never
                // merge across rows (each row is ONE currency's aggregate).
                Text(
                    text = displayMicroCurrency(row.knownCostMicro, row.currency),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (row.estimatedCostMicro > 0) {
                Text(
                    text = stringResource(
                        R.string.budget_dim_estimated,
                        displayMicroCurrency(row.estimatedCostMicro, row.currency),
                        row.estimatedEntries
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
            if (row.unknownEntries > 0) {
                Text(
                    text = stringResource(R.string.budget_dim_unknown, row.unknownEntries),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = stringResource(R.string.budget_dim_counts, row.entries, row.tokens),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ProviderCostCard(row: com.example.infrastructure.persistence.dao.ProviderCostRow) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("budget_provider_cost_${row.providerId}"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Icon(
                Icons.Default.AttachMoney,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = row.providerId,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.budget_provider_calc_count, row.calculationCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = displayMicroCurrency(row.calculatedCostMicroUnits, stringResource(R.string.budget_micro_unit)),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

// ---------------------------------------------------------------------------
// FIW Stage 3 — the entitlements management surface (view + registration)
// ---------------------------------------------------------------------------

@Composable
private fun EntitlementRegistrationCard(
    state: com.example.presentation.viewmodel.BudgetViewModel.BudgetUiState,
    onRegister: (
        providerId: String, scopeId: String, type: String, valueKind: String,
        quantity: String, unit: String, monetary: String, currency: String,
        credit: String, creditUnit: String, startsAt: String, expiresAt: String,
        resetPolicy: String
    ) -> Unit
) {
    var providerInput by remember { mutableStateOf("") }
    var scopeInput by remember { mutableStateOf("") }
    var typeInput by remember {
        mutableStateOf(com.example.application.budget.EntitlementManagementService.ENTITLEMENT_TYPES.first().first)
    }
    var valueKindInput by remember {
        mutableStateOf(com.example.application.budget.EntitlementManagementService.VALUE_KINDS.first())
    }
    var quantityInput by remember { mutableStateOf("") }
    var unitInput by remember { mutableStateOf("") }
    var monetaryInput by remember { mutableStateOf("") }
    var currencyInput by remember { mutableStateOf("") }
    var creditInput by remember { mutableStateOf("") }
    var creditUnitInput by remember { mutableStateOf("") }
    var startsAtInput by remember { mutableStateOf("") }
    var expiresAtInput by remember { mutableStateOf("") }
    var resetPolicyInput by remember { mutableStateOf("") }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("entitlement_registration_card"),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = stringResource(R.string.budget_entitlement_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.budget_entitlement_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("entitlement_form_honesty_note")
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = providerInput,
                    onValueChange = { providerInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_provider_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("entitlement_provider_input")
                )
                OutlinedTextField(
                    value = scopeInput,
                    onValueChange = { scopeInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_scope_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("entitlement_scope_input")
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            // Narrow layouts: the two dropdown buttons stack vertically so
            // neither is crushed (their internal buttons stay untouched).
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                EntitlementTypeDropdown(
                    selected = typeInput,
                    onSelect = { typeInput = it }
                )
                EntitlementValueKindDropdown(
                    selected = valueKindInput,
                    onSelect = { valueKindInput = it }
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            // The value fields follow the chosen shape (the engine's
            // exactly-one-of contract guides the form).
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = quantityInput,
                    onValueChange = { quantityInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_quantity_label)) },
                    singleLine = true,
                    enabled = valueKindInput == com.example.application.budget.EntitlementService.VALUE_QUANTITY_LIMIT,
                    modifier = Modifier.weight(1f).testTag("entitlement_quantity_input")
                )
                OutlinedTextField(
                    value = unitInput,
                    onValueChange = { unitInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_unit_label)) },
                    singleLine = true,
                    enabled = valueKindInput == com.example.application.budget.EntitlementService.VALUE_QUANTITY_LIMIT,
                    modifier = Modifier.weight(1f).testTag("entitlement_unit_input")
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = monetaryInput,
                    onValueChange = { monetaryInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_monetary_label)) },
                    singleLine = true,
                    enabled = valueKindInput == com.example.application.budget.EntitlementService.VALUE_MONETARY_CREDIT,
                    modifier = Modifier.weight(1f).testTag("entitlement_monetary_input")
                )
                OutlinedTextField(
                    value = currencyInput,
                    onValueChange = { currencyInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_currency_label)) },
                    singleLine = true,
                    enabled = valueKindInput == com.example.application.budget.EntitlementService.VALUE_MONETARY_CREDIT,
                    modifier = Modifier.weight(1f).testTag("entitlement_currency_input")
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = creditInput,
                    onValueChange = { creditInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_credit_label)) },
                    singleLine = true,
                    enabled = valueKindInput == com.example.application.budget.EntitlementService.VALUE_PROVIDER_CREDIT,
                    modifier = Modifier.weight(1f).testTag("entitlement_credit_input")
                )
                OutlinedTextField(
                    value = creditUnitInput,
                    onValueChange = { creditUnitInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_credit_unit_label)) },
                    singleLine = true,
                    enabled = valueKindInput == com.example.application.budget.EntitlementService.VALUE_PROVIDER_CREDIT,
                    modifier = Modifier.weight(1f).testTag("entitlement_credit_unit_input")
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = startsAtInput,
                    onValueChange = { startsAtInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_starts_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("entitlement_starts_input")
                )
                OutlinedTextField(
                    value = expiresAtInput,
                    onValueChange = { expiresAtInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_expires_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("entitlement_expires_input")
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = resetPolicyInput,
                onValueChange = { resetPolicyInput = it },
                label = { Text(stringResource(R.string.budget_entitlement_reset_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("entitlement_reset_input")
            )
            state.inputError?.let { error ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = uiString(error),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("entitlement_input_error")
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = {
                    onRegister(
                        providerInput, scopeInput, typeInput, valueKindInput,
                        quantityInput, unitInput, monetaryInput, currencyInput,
                        creditInput, creditUnitInput, startsAtInput, expiresAtInput,
                        resetPolicyInput
                    )
                },
                enabled = !state.isSavingEntitlement && providerInput.isNotBlank() && scopeInput.isNotBlank(),
                modifier = Modifier.testTag("entitlement_register_button")
            ) {
                Text(if (state.isSavingEntitlement) stringResource(R.string.budget_entitlement_saving) else stringResource(R.string.budget_entitlement_save))
            }
        }
    }
}

/**
 * The entitlement-type label map — the KNOWN protocol codes resolve through
 * the wave-3 resources (AR/EN); an UNRECOGNIZED code passes through honestly
 * (D-16: unknown protocol values are never masked behind a generic label).
 */
@Composable
private fun entitlementTypeLabel(type: String): String = when (type) {
    "FREE_QUOTA" -> stringResource(R.string.budget_ent_type_free_quota)
    "TRIAL" -> stringResource(R.string.budget_ent_type_trial)
    "PROMOTIONAL_CREDIT" -> stringResource(R.string.budget_ent_type_promo_credit)
    "INCLUDED_SUBSCRIPTION_USAGE" -> stringResource(R.string.budget_ent_type_included)
    "PROVIDER_CREDIT" -> stringResource(R.string.budget_ent_type_provider_credit)
    "LOCAL_USAGE" -> stringResource(R.string.budget_ent_type_local)
    "PAID_USAGE" -> stringResource(R.string.budget_ent_type_paid)
    "UNKNOWN" -> stringResource(R.string.budget_ent_type_unknown)
    else -> type
}

@Composable
private fun EntitlementTypeDropdown(selected: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val types = com.example.application.budget.EntitlementManagementService.ENTITLEMENT_TYPES
    OutlinedButton(onClick = { expanded = true }, modifier = Modifier.testTag("entitlement_type_dropdown")) {
        Text(stringResource(R.string.budget_entitlement_type, entitlementTypeLabel(selected)))
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        types.forEach { (value, _) ->
            DropdownMenuItem(
                text = { Text(entitlementTypeLabel(value)) },
                onClick = {
                    onSelect(value)
                    expanded = false
                }
            )
        }
    }
}

@Composable
private fun EntitlementValueKindDropdown(selected: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val kinds = com.example.application.budget.EntitlementManagementService.VALUE_KINDS
    OutlinedButton(onClick = { expanded = true }, modifier = Modifier.testTag("entitlement_valuekind_dropdown")) {
        Text(stringResource(R.string.budget_entitlement_value_kind, selected))
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        kinds.forEach { value ->
            DropdownMenuItem(
                text = { Text(value) },
                onClick = {
                    onSelect(value)
                    expanded = false
                }
            )
        }
    }
}

@Composable
private fun EntitlementCard(
    entitlement: com.example.application.budget.EntitlementManagementService.EntitlementView
) {
    val typeLabel = entitlementTypeLabel(entitlement.entitlementType)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("entitlement_card_${entitlement.entitlementId}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (entitlement.isWindowActive) {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
            }
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$typeLabel • ${entitlement.providerId}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(R.string.budget_entitlement_scope, entitlement.applicabilityScopeId),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = if (entitlement.isWindowActive) stringResource(R.string.budget_entitlement_active) else stringResource(R.string.budget_entitlement_out_of_window),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (entitlement.isWindowActive) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = buildString {
                    append(stringResource(R.string.budget_entitlement_remaining, entitlement.remainingLabel))
                    append(stringResource(R.string.budget_entitlement_consumption, entitlement.consumptionCount))
                },
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = buildString {
                    append(stringResource(R.string.budget_entitlement_value_kind, entitlement.valueKind))
                    entitlement.resetPolicy?.let { append(stringResource(R.string.budget_entitlement_reset, it)) }
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            // The honest verification line — a user-registered record is
            // NEVER provider evidence.
            Text(
                text = stringResource(
                    R.string.budget_entitlement_verification,
                    if (entitlement.verificationStatus == "VERIFIED") stringResource(R.string.budget_entitlement_verified)
                    else stringResource(R.string.budget_entitlement_unverified)
                ) + if (!entitlement.isWindowActive) stringResource(R.string.budget_entitlement_window_ended_suffix) else "",
                style = MaterialTheme.typography.labelSmall,
                color = if (entitlement.isWindowActive) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("entitlement_verification_line")
            )
        }
    }
}

/**
 * PHASE 3 (closure wave): does this UiText carry the given Res key at its
 * top level or inside a Joined composition? (The recovery hint's identity
 * check — replaces the old Arabic substring match.)
 */
private infix fun com.example.presentation.state.UiText?.carriesResKey(key: String): Boolean =
    when (this) {
        is com.example.presentation.state.UiText.Res -> this.key == key
        is com.example.presentation.state.UiText.Joined ->
            this.parts.any { it carriesResKey key }
        else -> false
    }
