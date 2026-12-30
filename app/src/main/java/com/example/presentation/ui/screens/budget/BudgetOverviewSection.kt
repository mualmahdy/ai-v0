package com.example.presentation.ui.screens.budget

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LockClock
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.infrastructure.persistence.dao.PeriodBalanceRow
import com.example.presentation.ui.format.displayDateTime
import com.example.presentation.ui.format.displayMicroCurrency
import com.example.presentation.viewmodel.BudgetViewModel

/**
 * ============================================================================
 * BudgetOverviewSection — the OVERVIEW tab of the Economic Control Center
 * (Phase 6 §6.3: the start surface: what governs the workspace now, the
 * balance equation, utilization, the honest actionable notices, and the
 * periods)
 * ============================================================================
 */
@Composable
internal fun BudgetOverviewSection(
    viewModel: BudgetViewModel,
    state: BudgetViewModel.BudgetUiState,
    periodBalances: List<PeriodBalanceRow>,
    onOpenPolicyEditor: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxWidth().testTag("budget_overview_section"),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ---------- The authority card (what governs RIGHT NOW) ----------
        item {
            AuthorityCard(
                authority = state.authority,
                workspaceId = state.authorityWorkspaceId,
                onRefresh = { viewModel.refreshManagementState() }
            )
        }

        // ---------- §6.3: the policy quick entry (the editor itself is a
        // focused sheet in the Policy tab — never a buried long form) ------
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .testTag("budget_policy_quick_entry"),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.30f)
                )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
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
                    }
                    TextButton(onClick = onOpenPolicyEditor, modifier = Modifier.testTag("budget_policy_quick_entry_open")) {
                        Text(stringResource(R.string.budget_edit_policy_action))
                    }
                }
            }
        }

        // ---------- §6.3: actionable notices (real truths only) ----------
        item { ActionableNotices(state = state) }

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

        item { SectionBottomSpacer() }
    }
}

/**
 * §6.3: the actionable-notices strip — every line is a REAL derived truth
 * (period ended, unknown pricing, standing holds, a missing FX rule); a
 * quiet workspace shows the honest quiet line, never a fabricated alert.
 */
@Composable
private fun ActionableNotices(state: BudgetViewModel.BudgetUiState) {
    val notices = buildList {
        if (state.authority?.kind ==
            com.example.application.budget.BudgetPolicyManagementService.WorkspaceBudgetAuthority.AuthorityKind.MODERN_PERIOD_ENDED
        ) {
            add(stringResource(R.string.budget_notice_period_ended))
        }
        if (state.pricingEntries.any { entry -> entry.provenance.startsWith("USER_CONFIG") }) {
            add(stringResource(R.string.budget_notice_unverified_pricing))
        }
        state.authority?.modernBalance?.let { balance ->
            if (balance.activeHoldRemainingMicroUnits > 0) {
                add(stringResource(R.string.budget_notice_active_holds))
            }
        }
        if (state.fxRules.isEmpty()) {
            add(stringResource(R.string.budget_notice_no_fx_rule))
        }
        if (state.entitlements.any { !it.isWindowActive }) {
            add(stringResource(R.string.budget_notice_expired_entitlement))
        }
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("budget_notices_card"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (notices.isEmpty()) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.30f)
            else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = if (notices.isEmpty()) stringResource(R.string.budget_notices_quiet)
                else stringResource(R.string.budget_notices_title, notices.size),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            notices.take(4).forEach { notice ->
                Text(
                    text = "• $notice",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// The authority card (VERBATIM from the pre-Phase-6 screen — same tags,
// same honesty contract: MODERN_ACCOUNTING / MODERN_PERIOD_ENDED /
// LEGACY_ALLOCATION / NONE, never a generic "active" badge)
// ---------------------------------------------------------------------------
@Composable
internal fun AuthorityCard(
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
