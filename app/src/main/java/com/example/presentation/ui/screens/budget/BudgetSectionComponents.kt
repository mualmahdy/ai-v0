package com.example.presentation.ui.screens.budget

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockClock
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.infrastructure.persistence.dao.CostDimensionRow
import com.example.infrastructure.persistence.dao.PeriodBalanceRow
import com.example.presentation.state.Phase6SpacePolicy
import com.example.presentation.ui.format.displayDate
import com.example.presentation.ui.format.displayDateTime
import com.example.presentation.ui.format.displayMicroCurrency

/**
 * ============================================================================
 * BudgetSectionComponents — the shared pieces of the Economic Control
 * Center's sections (Phase 6 §6). Moved from the old single-file screen
 * VERBATIM (same bodies, same test tags) so the section files stay focused;
 * visibility widened to package-internal for multi-file reuse.
 * ============================================================================
 */

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

@Composable
internal fun HonestEmptyCard(text: String) {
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
internal fun PeriodBalanceCard(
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
                    // A date identifies the period to a person; the raw id stays in the tag.
                    text = displayDate(row.periodStartEpochMs),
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
            androidx.compose.foundation.layout.BoxWithConstraints {
                if (maxWidth < 480.dp) {
                    Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                            statLimit()
                            statPosted()
                        }
                        Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                            statHolds()
                            statAvailable()
                        }
                    }
                } else {
                    Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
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

/** STAGE 2B (WS-B) — the derived lifecycle badge of a displayed period. */
@Composable
internal fun PeriodLifecycleBadge(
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
internal fun UtilizationLine(postedToLimit: Float, holdsToLimit: Float) {
    // Signed ledger effects: the policy turns them into consumed/held shares.
    val usage = Phase6SpacePolicy.budgetUsage(postedToLimit, holdsToLimit)
    val text = if (usage.consumedPercent == null && usage.heldPercent == null) {
        stringResource(R.string.budget_utilization_no_limit)
    } else {
        buildString {
            append(stringResource(R.string.budget_utilization_prefix))
            append(usage.consumedPercent?.let { "$it%" } ?: "—")
            append(stringResource(R.string.budget_utilization_posted))
            append(usage.heldPercent?.let { "$it%" } ?: "—")
            append(stringResource(R.string.budget_utilization_holds))
        }
    }
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = if (usage.warning) MaterialTheme.colorScheme.error
        else MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
internal fun BalanceStat(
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
        // Label line over the amount: two rows instead of three stacked ones.
        Column(modifier = Modifier.padding(vertical = 6.dp, horizontal = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    icon,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = if (highlight) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun LedgerEntryRow(entry: com.example.infrastructure.persistence.entities.BudgetLedgerEntryEntity) {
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
internal fun HoldRow(hold: com.example.infrastructure.persistence.entities.BudgetHoldEntity) {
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

/**
 * D-FIW-4 (continuation round 2): one dimension's ACTUAL-cost card — the
 * (dimKey, currency)-scoped row with ACTUAL and ESTIMATED sums in SEPARATE
 * fields; currencies never merge; UNKNOWN rows stay counted.
 */
@Composable
internal fun CostDimensionCard(
    row: CostDimensionRow,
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
internal fun DimensionSectionHeader(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 4.dp)
    )
}

/**
 * PHASE 3 (closure wave): does this UiText carry the given Res key at its
 * top level or inside a Joined composition? (The recovery hint's identity
 * check — replaces the old Arabic substring match.)
 */
internal infix fun com.example.presentation.state.UiText?.carriesResKey(key: String): Boolean =
    when (this) {
        is com.example.presentation.state.UiText.Res -> this.key == key
        is com.example.presentation.state.UiText.Joined ->
            this.parts.any { it carriesResKey key }
        else -> false
    }

/** PHASE 6 (§6.2): a lazy-section spacer helper. */
@Composable
internal fun SectionBottomSpacer() {
    Box(modifier = Modifier.padding(bottom = 24.dp))
}
