package com.example.presentation.ui.screens.budget

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.LockClock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.presentation.ui.format.displayDateTime
import com.example.presentation.ui.format.displayMicroCurrency
import com.example.presentation.viewmodel.BudgetViewModel

/**
 * ============================================================================
 * BudgetProvidersSection — the PROVIDERS & MODELS tab (Phase 6 §6.4 + §7)
 * ============================================================================
 *
 * One EXPANDABLE card per recorded provider/service/model identity (the honest
 * union of the feature's own sources — pricing evidence, attributed cost,
 * entitlements — never a fabricated identity). Each card shows:
 *
 *  - the price state through the ONE resolution authority (precedence
 *    MODEL > SERVICE > PROVIDER — never re-derived here): KNOWN with the
 *    resolved scope + provenance + currency + window, or UNKNOWN (never
 *    zero, never "free");
 *  - this workspace's ACTUAL attributed cost — one row PER CURRENCY with
 *    the ACTUAL/ESTIMATED/UNKNOWN separation (P6-R01's honest replacement
 *    of the old unscoped mixed-currency total);
 *  - the provider-matched, workspace-visible entitlements;
 *  - the two bridge actions: «فتح المورد» (Providers screen, focused) and
 *    «إدارة السعر» (the pricing editor, prefilled with this identity).
 *
 * The identity focus (a Provider/Studio deep link) filters the list; a
 * workspace switch clears it (§9.4).
 */
@Composable
internal fun BudgetProvidersSection(
    viewModel: BudgetViewModel,
    state: BudgetViewModel.BudgetUiState,
    units: List<BudgetViewModel.ProviderUnitEconomics>,
    costDimensions: BudgetViewModel.CostDimensions,
    onOpenProviderResource: (String) -> Unit
) {
    val filter = state.providerFilter
    val visibleUnits = if (filter != null) {
        units.filter { unit -> unit.providerId == filter.providerId }
    } else {
        units
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth().testTag("budget_providers_section"),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = stringResource(R.string.budget_providers_section_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
        // §7.2: the deep-link focus line — visible and clearable.
        if (filter != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .testTag("budget_providers_filter_banner")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = stringResource(
                                R.string.budget_providers_filter_active,
                                filter.modelId ?: filter.serviceId ?: filter.providerId
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(
                            onClick = { viewModel.clearProviderFilter() },
                            modifier = Modifier.testTag("budget_providers_clear_filter")
                        ) {
                            Text(stringResource(R.string.budget_providers_clear_filter))
                        }
                    }
                }
            }
        }
        if (visibleUnits.isEmpty()) {
            item { HonestEmptyCard(text = stringResource(R.string.budget_providers_empty)) }
        } else {
            items(visibleUnits, key = { "${it.providerId}|${it.serviceId}|${it.modelId}" }) { unit ->
                ProviderUnitCard(
                    unit = unit,
                    onOpenResource = { onOpenProviderResource(unit.providerId) },
                    onManagePrice = {
                        viewModel.prefillPricingEditor(
                            BudgetViewModel.ProviderIdentity(
                                providerId = unit.providerId,
                                serviceId = unit.serviceId,
                                resourceId = null,
                                modelId = unit.modelId
                            )
                        )
                    }
                )
            }
        }
        // ---------- §6.2: the ACTUAL-cost dimensions (model/agent/task)
        // — workspace-scoped, (dimKey, currency)-grouped, ACTUAL and
        // ESTIMATED separated, UNKNOWN counted (the D-FIW-4 feed). ----------
        if (costDimensions.byModel.isNotEmpty() || costDimensions.byAgent.isNotEmpty() ||
            costDimensions.byTask.isNotEmpty()
        ) {
            item {
                Text(
                    text = stringResource(R.string.budget_section_cost_dims),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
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

        item { SectionBottomSpacer() }
    }
}

@Composable
private fun ProviderUnitCard(
    unit: BudgetViewModel.ProviderUnitEconomics,
    onOpenResource: () -> Unit,
    onManagePrice: () -> Unit
) {
    var expanded by rememberSaveable(unit.providerId + (unit.serviceId ?: "") + (unit.modelId ?: "")) {
        mutableStateOf(false)
    }
    val cardTag = "budget_unit_${unit.providerId}_${unit.serviceId ?: "-"}_${unit.modelId ?: "-"}"

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag(cardTag)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // ---- The identity row + the expand toggle ----
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Dns,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = unit.providerId,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = listOfNotNull(unit.serviceId, unit.modelId).joinToString(" • "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.testTag("${cardTag}_expand")
                ) {
                    Icon(
                        if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = stringResource(R.string.budget_providers_expand_cd),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // ---- The price state (the ONE authority's resolution) ----
            val resolution = unit.priceResolution
            val priceLine = when {
                resolution == null ->
                    stringResource(R.string.budget_providers_price_authority_absent)
                resolution.isUnknown ->
                    stringResource(R.string.budget_providers_price_unknown)
                else -> stringResource(
                    R.string.budget_providers_price_known,
                    resolution.matchedScope ?: "—",
                    resolution.resolvedEntry?.provenance ?: "—"
                )
            }
            Text(
                text = priceLine,
                style = MaterialTheme.typography.labelSmall,
                color = when {
                    resolution?.isUnknown == false -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .testTag("${cardTag}_price_state")
            )
            // The resolved window + currency (KNOWN only — §6.4).
            if (resolution?.isUnknown == false) {
                val entry = resolution.resolvedEntry
                Text(
                    text = stringResource(
                        R.string.budget_providers_price_window,
                        displayDateTime(entry?.effectiveFromEpochMs ?: 0L),
                        entry?.effectiveToEpochMs?.let { displayDateTime(it) }
                            ?: stringResource(R.string.budget_no_end)
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // ---- This workspace's ACTUAL attributed cost (per currency) ----
            if (unit.costRows.isEmpty()) {
                Text(
                    text = stringResource(R.string.budget_providers_cost_empty),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp)
                )
            } else {
                unit.costRows.forEach { row ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp)
                            .testTag("${cardTag}_cost_${row.currency}")
                    ) {
                        Icon(
                            Icons.Default.AttachMoney,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = displayMicroCurrency(row.knownCostMicro, row.currency),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        // §7.4: kind + coverage travel WITH every number.
                        Text(
                            text = stringResource(
                                R.string.budget_providers_cost_kind_line,
                                row.entries,
                                row.estimatedEntries, row.unknownEntries
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // ---- The expansion: entitlements + the bridge actions ----
            AnimatedVisibility(visible = expanded) {
                Column {
                    Spacer(modifier = Modifier.height(6.dp))
                    if (unit.entitlements.isNotEmpty()) {
                        unit.entitlements.take(3).forEach { entitlement ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.LockClock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(
                                        R.string.budget_providers_entitlement_line,
                                        entitlementTypeLabel(entitlement.entitlementType),
                                        entitlement.remainingLabel
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onOpenResource,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("${cardTag}_open_resource")
                        ) {
                            Icon(
                                Icons.Default.CurrencyExchange,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.budget_providers_open_resource),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onManagePrice,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("${cardTag}_manage_price")
                        ) {
                            Text(
                                text = stringResource(R.string.budget_providers_manage_price),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
