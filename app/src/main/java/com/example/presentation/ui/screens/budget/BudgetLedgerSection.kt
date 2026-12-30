package com.example.presentation.ui.screens.budget

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.infrastructure.persistence.dao.PeriodBalanceRow
import com.example.infrastructure.persistence.dao.ProviderCostRow
import com.example.presentation.ui.format.displayDate
import com.example.presentation.ui.format.displayMicroCurrency
import com.example.presentation.viewmodel.BudgetViewModel

/**
 * ============================================================================
 * BudgetLedgerSection — the LEDGER tab (Phase 6 §6.2/§6.7)
 * ============================================================================
 * The selected period's append-only entries, its holds, and the GLOBAL
 * CALCULATED-cost block (P6-R01's honest containment: the pricing chain
 * carries NO workspace attribution, so its totals may ONLY appear here —
 * explicitly tagged GLOBAL, one row per (provider, currency), never merged
 * and never presented as this workspace's cost).
 */
@Composable
internal fun BudgetLedgerSection(
    viewModel: BudgetViewModel,
    state: BudgetViewModel.BudgetUiState,
    periodBalances: List<PeriodBalanceRow>,
    ledgerEntries: List<com.example.infrastructure.persistence.entities.BudgetLedgerEntryEntity>,
    holds: List<com.example.infrastructure.persistence.entities.BudgetHoldEntity>,
    globalCalculatedCost: List<ProviderCostRow>
) {
    LazyColumn(
        modifier = Modifier.fillMaxWidth().testTag("budget_ledger_section"),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ---------- The period chooser (the honest current selection) ----------
        item {
            Text(
                text = stringResource(R.string.budget_ledger_pick_period),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("budget_ledger_period_chips")
            ) {
                periodBalances.forEach { row ->
                    FilterChip(
                        selected = row.periodId == state.selectedPeriodId,
                        onClick = { viewModel.selectPeriod(row.periodId) },
                        label = {
                            Text(
                                text = displayDate(row.periodStartEpochMs) + " – " + displayDate(row.periodEndEpochMs),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.testTag("budget_ledger_period_chip_${row.periodId}")
                    )
                }
            }
        }

        // ---------- The append-only ledger (the selected period) ----------
        item {
            val selectedStart = periodBalances
                .firstOrNull { it.periodId == state.selectedPeriodId }?.periodStartEpochMs
            SectionTitle(
                text = stringResource(
                    R.string.budget_section_ledger,
                    selectedStart?.let { displayDate(it) } ?: "—"
                )
            )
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
                                androidx.compose.material3.HorizontalDivider(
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

        // ---------- Holds (lifecycle + TTL honestly; never "spent") ----------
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

        // ---------- §6.2/§7.4: the GLOBAL calculated-cost block ----------
        item {
            GlobalCalculatedCostBlock(rows = globalCalculatedCost)
        }

        item { SectionBottomSpacer() }
    }
}

/**
 * P6-R01's containment surface: the pricing-chain CALCULATED cost, labeled
 * GLOBAL and never attributed to this workspace. Every row is ONE
 * (provider, currency) aggregate (P6-R02: the currencies never merge);
 * NULL-amount lines are COUNTED (coverage honesty), never summed as zero.
 */
@Composable
private fun GlobalCalculatedCostBlock(rows: List<ProviderCostRow>) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("budget_global_calculated_card"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.30f)
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Public,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.budget_ledger_global_calculated_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = stringResource(R.string.budget_ledger_global_calculated_note),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))
            if (rows.isEmpty()) {
                Text(
                    text = stringResource(R.string.budget_cost_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                rows.forEach { row ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .testTag("budget_global_cost_${row.providerId}_${row.currency}")
                    ) {
                        Icon(
                            Icons.Default.AttachMoney,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = row.providerId,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(
                                    R.string.budget_provider_calc_count, row.calculationCount
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (row.unpricedLineCount > 0) {
                                Text(
                                    text = stringResource(R.string.budget_global_cost_unpriced, row.unpricedLineCount),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }
                        // ONE currency per row — the currency is explicit on
                        // the amount (never a shared pseudo-currency).
                        Text(
                            text = displayMicroCurrency(row.calculatedCostMicroUnits, row.currency),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
