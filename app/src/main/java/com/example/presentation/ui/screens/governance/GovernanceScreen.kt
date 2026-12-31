package com.example.presentation.ui.screens.governance

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Paid
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.presentation.ui.format.uiString
import com.example.R
import com.example.presentation.ui.format.uiString
import com.example.domain.core.budget.CostStatus
import com.example.presentation.ui.format.uiString
import com.example.domain.core.radar.CapabilityHealth
import com.example.presentation.ui.format.uiString
import com.example.domain.core.radar.CapabilityTrend
import com.example.presentation.ui.format.uiString
import com.example.domain.core.radar.OperationalCapabilityState
import com.example.presentation.ui.format.uiString
import com.example.domain.core.radar.RecommendationPriority
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.components.DonutChart
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.components.EmptyState
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.components.InfoRow
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.components.MiniBarChart
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.components.SectionHeader
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.components.StatusBadge
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.format.displayDateTime
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.format.displayMicroCurrency
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.format.displayTime
import com.example.presentation.ui.format.uiString
import com.example.presentation.viewmodel.GovernanceViewModel

/**
 * ============================================================================
 * GovernanceScreen — the observatory, now with REAL data visualization
 * ============================================================================
 *
 * Text-only lists become an actual observatory: budget utilization donut +
 * allocation editor, cost-ledger bar chart (tokens per entry) with per-entry
 * attribution rows, capability radar statuses with evidence bar chart,
 * dismissible recommendations and state-change history. All enum states are
 * rendered in Arabic; UNKNOWN is never faked (honesty contract).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun GovernanceScreen(
    viewModel: GovernanceViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    var budgetInput by remember(state.budgetAllocationInputUsd) {
        mutableStateOf(state.budgetAllocationInputUsd)
    }

    LazyColumn(
        modifier = modifier.testTag("governance_screen"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // ADR-6 slice 4: the feature's OWN transient diagnostic banner
        // (approval resolutions, refresh degradations, budget outcomes) —
        // same local-banner pattern as the knowledge feature; dismissed
        // from the feature's own state.
        state.diagnosticBanner?.let { banner ->
            item {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clickable { viewModel.dismissDiagnosticBanner() }
                        .testTag("governance_diagnostic_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            // PHASE 3 (closure wave): the banner is the bilingual
                            // UiText value — resolved at display.
                            text = uiString(banner),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            Icons.Default.Close,
                            contentDescription = stringResource(R.string.exd_hide),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
        item {
            SectionHeader(
                icon = Icons.Default.Radar,
                title = stringResource(R.string.gov_title),
                subtitle = stringResource(R.string.gov_subtitle),
                trailing = {
                    IconButton(
                        onClick = viewModel::refreshGovernance,
                        modifier = Modifier.testTag("btn_refresh_governance")
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.exd_cd_refresh),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }

        // ===================== BUDGET =====================
        item {
            SectionHeader(
                icon = Icons.Default.AccountBalance,
                title = stringResource(R.string.gov_budget_title)
            )
        }

        item {
            val budget = state.workspaceBudgetStatus
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    val budgetDonut: @Composable () -> Unit = {
                        DonutChart(
                            fraction = budget?.utilizationRatio,
                            centerValue = if (budget?.hasNoAllocation == true) stringResource(R.string.gov_center_unallocated)
                            else "${((budget?.utilizationRatio ?: 0f) * 100).toInt()}%",
                            centerLabel = stringResource(R.string.gov_utilization_label),
                            diameter = 112.dp,
                            ringTint = when {
                                budget == null -> MaterialTheme.colorScheme.outline
                                (budget.utilizationRatio ?: 0f) >= 0.9f -> MaterialTheme.colorScheme.error
                                (budget.utilizationRatio ?: 0f) >= 0.8f -> MaterialTheme.colorScheme.secondary
                                else -> MaterialTheme.colorScheme.tertiary
                            }
                        )
                    }
                    val budgetInfoRows: @Composable () -> Unit = {
                        if (budget == null) {
                            InfoRow(stringResource(R.string.gov_status_label), stringResource(R.string.gov_budget_no_data))
                        } else {
                            InfoRow(
                                label = stringResource(R.string.gov_allocated),
                                value = displayMicroCurrency(
                                    budget.allocation?.allocated?.amountMicro,
                                    budget.currency
                                )
                            )
                            InfoRow(
                                label = stringResource(R.string.gov_consumed),
                                value = displayMicroCurrency(budget.consumed.amountMicro, budget.currency)
                            )
                            InfoRow(
                                label = stringResource(R.string.gov_remaining),
                                value = budget.remaining?.let { displayMicroCurrency(it.amountMicro, budget.currency) }
                                    ?: stringResource(R.string.value_unknown)
                            )
                            InfoRow(
                                label = stringResource(R.string.gov_spending_policy),
                                value = budget.allocation?.let { policyText(it.policy.primaryAction().name) }
                                    ?: stringResource(R.string.gov_no_policy)
                            )
                            if (budget.hasNoAllocation) {
                                InfoRow(
                                    label = stringResource(R.string.gov_note),
                                    value = stringResource(R.string.gov_no_ceiling_note)
                                )
                            }
                            InfoRow(
                                label = stringResource(R.string.gov_workspace_tokens),
                                value = "${state.workspaceTokensConsumed}"
                            )
                        }
                    }
                    // Narrow layouts: the donut stacks above the utilization rows
                    BoxWithConstraints {
                        if (maxWidth < 460.dp) {
                            Column {
                                budgetDonut()
                                Spacer(modifier = Modifier.height(12.dp))
                                Column {
                                    budgetInfoRows()
                                }
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                budgetDonut()
                                Spacer(modifier = Modifier.width(16.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    budgetInfoRows()
                                }
                            }
                        }
                    }
                    // STAGE 2 — which budget ACTUALLY governs the workspace
                    // right now (the modern accounting policy vs this legacy
                    // allocation). Honest compatibility note: this card's
                    // numbers are the LEGACY projection.
                    when (state.modernBudgetAuthority?.kind) {
                        com.example.application.budget.BudgetPolicyManagementService.WorkspaceBudgetAuthority.AuthorityKind.MODERN_ACCOUNTING -> {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(
                                    R.string.gov_modern_authority_note,
                                    state.modernBudgetAuthority?.modernPolicy?.budgetName ?: "—",
                                    state.modernBudgetAuthority?.modernPolicy?.policyVersion?.toString() ?: "—"
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.testTag("governance_modern_authority_note")
                            )
                        }
                        com.example.application.budget.BudgetPolicyManagementService.WorkspaceBudgetAuthority.AuthorityKind.MODERN_PERIOD_ENDED -> {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.gov_modern_period_ended),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.testTag("governance_modern_authority_note")
                            )
                        }
                        else -> Unit
                    }
                }
            }
        }

        // Budget allocation editor — STAGE 2: honestly labeled as the LEGACY
        // allocation path. It keeps working (compatibility contract: legacy
        // workspaces keep the legacy authorization behavior), and the modern
        // accounting policy is configured from the Budget screen instead.
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = stringResource(R.string.gov_legacy_editor_title),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = budgetInput,
                            onValueChange = { budgetInput = it },
                            label = { Text(stringResource(R.string.gov_budget_ceiling_label)) },
                            placeholder = { Text(stringResource(R.string.budget_editor_amount_hint)) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("budget_allocation_input")
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Button(
                            onClick = { viewModel.setWorkspaceBudgetAllocationUsd(budgetInput.toDoubleOrNull() ?: 0.0) },
                            enabled = budgetInput.isNotBlank() && !state.isSavingBudgetAllocation,
                            modifier = Modifier.testTag("btn_save_budget_allocation")
                        ) {
                            if (state.isSavingBudgetAllocation) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }

        // ===================== MEASUREMENT HEALTH (GAP-24 / ADR-8) =====================
        // "صحة القياس" — the telemetry persistence layer's OWN failure
        // counters, rendered next to the data it records. A silent audit or
        // metric write outage is a governance failure and must be visible.
        val healthSnapshot = state.measurementHealth
        if (healthSnapshot != null) {
            item {
                SectionHeader(
                    icon = Icons.Default.MonitorHeart,
                    title = stringResource(R.string.gov_health_title),
                    subtitle = stringResource(R.string.gov_health_subtitle)
                )
            }
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (healthSnapshot.isHealthy)
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                    )
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        if (healthSnapshot.isHealthy) {
                            InfoRow(
                                label = stringResource(R.string.gov_write_status),
                                value = stringResource(R.string.gov_write_status_healthy)
                            )
                        } else {
                            if (healthSnapshot.metricPersistenceFailures > 0) {
                                InfoRow(
                                    label = stringResource(R.string.gov_metric_failures),
                                    value = "${healthSnapshot.metricPersistenceFailures}"
                                )
                                healthSnapshot.lastMetricPersistenceError?.let {
                                    InfoRow(label = stringResource(R.string.gov_last_metric_error), value = it)
                                }
                            }
                            if (healthSnapshot.auditPersistenceFailures > 0) {
                                InfoRow(
                                    label = stringResource(R.string.gov_audit_failures),
                                    value = "${healthSnapshot.auditPersistenceFailures}"
                                )
                                healthSnapshot.lastAuditPersistenceError?.let {
                                    InfoRow(label = stringResource(R.string.gov_last_audit_error), value = it)
                                }
                            }
                        }
                    }
                }
            }
        }

        // ===================== HUMAN APPROVALS (GAP-02) =====================
        // The consent loop surface: pending requests for sensitive tools,
        // with one-shot approve / reject AND a durable "allow always" grant
        // (ADR-2c hybrid: token for the single event, EXECUTE grant as
        // recorded standing consent). Previously NO reachable UI existed —
        // sensitive tools were fail-closed with no way for the user to
        // ever approve anything.
        if (state.pendingApprovals.isNotEmpty()) {
            item {
                SectionHeader(
                    icon = Icons.Default.VerifiedUser,
                    title = stringResource(R.string.gov_approvals_title, state.pendingApprovals.size),
                    subtitle = stringResource(R.string.gov_approvals_subtitle)
                )
            }
            items(state.pendingApprovals, key = { it.approvalId }) { approval ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("approval_request_card"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.GppMaybe,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = approval.toolName,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .testTag("approval_tool_name")
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.gov_risk, approval.riskLevel),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        if (!approval.justification.isNullOrBlank()) {
                            Text(
                                text = approval.justification,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 6,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                        }
                        Text(
                            text = stringResource(R.string.gov_expires_time, displayTime(approval.expiresAtEpochMs)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row {
                            Button(
                                onClick = { viewModel.approveSensitiveAction(approval.approvalId) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("btn_approve_request"),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)
                            ) { Text(stringResource(R.string.gov_approve_once), style = MaterialTheme.typography.labelMedium) }
                            Spacer(modifier = Modifier.width(6.dp))
                            if (approval.toolName !in com.example.domain.core.security.sandbox.SandboxProtocol.BOUND_TOOLS) {
                                OutlinedButton(
                                    onClick = { viewModel.grantAlwaysForApproval(approval.approvalId) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("btn_grant_always"),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)
                                ) { Text(stringResource(R.string.gov_grant_always), style = MaterialTheme.typography.labelMedium) }
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            TextButton(
                                onClick = { viewModel.rejectSensitiveAction(approval.approvalId) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("btn_reject_request"),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)
                            ) { Text(stringResource(R.string.gov_reject), style = MaterialTheme.typography.labelMedium) }
                        }
                    }
                }
            }
        }

        // ===================== ACTIVE GRANTS (CLOSURE §10) =====================
        // The discoverable standing-consent management surface: every ACTIVE
        // grant with its scope/expiry/granter and a REAL revoke path (the
        // "السماح دائماً" dialog always promised this surface; it now exists).
        item {
            SectionHeader(
                icon = Icons.Default.Key,
                title = stringResource(R.string.gov_grants_title, state.activeGrants.size),
                subtitle = stringResource(R.string.gov_grants_subtitle)
            )
        }
        if (state.activeGrants.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Default.Key,
                    title = stringResource(R.string.gov_grants_empty_title),
                    hint = stringResource(R.string.gov_grants_empty_hint)
                )
            }
        } else {
            items(state.activeGrants, key = { "grant_${it.id}" }) { grant ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("active_grant_card"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.Key,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = grant.resourceId,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .testTag("grant_resource")
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = grant.permission,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(
                                    R.string.gov_grant_scope_line,
                                    grant.workspaceId ?: stringResource(R.string.gov_grant_scope_global),
                                    grant.principalType,
                                    grant.principalId,
                                    grant.grantedBy
                                ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (grant.expiresAtEpochMs != null) {
                            Text(
                                text = stringResource(R.string.gov_expires_date, displayDateTime(grant.expiresAtEpochMs)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { viewModel.revokeGrant(grant.id) },
                            enabled = state.revokingGrantId != grant.id,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn_revoke_grant_${grant.id}"),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)
                        ) {
                            Text(
                                if (state.revokingGrantId == grant.id) stringResource(R.string.gov_revoking)
                                else stringResource(R.string.gov_revoke),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }
        }

        // ===================== APPROVAL HISTORY (CLOSURE §10) =====================
        item {
            SectionHeader(
                icon = Icons.Default.History,
                title = stringResource(R.string.gov_history_title, state.approvalHistory.size),
                subtitle = stringResource(R.string.gov_history_subtitle)
            )
        }
        if (state.approvalHistory.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Default.History,
                    title = stringResource(R.string.gov_history_empty_title),
                    hint = stringResource(R.string.gov_history_empty_hint)
                )
            }
        } else {
            items(state.approvalHistory, key = { "history_${it.approvalId}" }) { entry ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("approval_history_card"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val (tint, label) = when (entry.resolution.name) {
                                "APPROVED" -> MaterialTheme.colorScheme.primary to stringResource(R.string.gov_res_approved)
                                "REJECTED" -> MaterialTheme.colorScheme.error to stringResource(R.string.gov_res_rejected)
                                "EXPIRED" -> MaterialTheme.colorScheme.onSurfaceVariant to stringResource(R.string.gov_res_expired)
                                else -> MaterialTheme.colorScheme.tertiary to stringResource(R.string.gov_res_pending)
                            }
                            Icon(
                                Icons.Default.GppMaybe,
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "${entry.toolName} — $label",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.testTag("history_tool")
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.gov_history_execution, entry.executionId) +
                                    (entry.resolvedBy?.let { stringResource(R.string.gov_resolved_by, it) } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // ===================== COST LEDGER =====================
        item {
            SectionHeader(
                icon = Icons.Default.Paid,
                title = stringResource(R.string.gov_cost_ledger_title, state.costLedgerRecent.size)
            )
        }

        if (state.costLedgerRecent.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Default.Paid,
                    title = stringResource(R.string.gov_cost_empty_title),
                    hint = stringResource(R.string.gov_cost_empty_hint)
                )
            }
        } else {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    )
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = stringResource(R.string.gov_cost_chart_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        MiniBarChart(
                            values = state.costLedgerRecent.map { it.usage.totalTokens.toFloat() }
                        )
                    }
                }
            }
            items(state.costLedgerRecent, key = { it.id }) { record ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    )
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = record.modelId ?: stringResource(R.string.gov_model_unknown),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            StatusBadge(
                                text = when (record.costStatus) {
                                    CostStatus.ESTIMATED -> stringResource(R.string.gov_cost_estimated)
                                    CostStatus.ACTUAL -> stringResource(R.string.gov_cost_actual)
                                    CostStatus.UNKNOWN -> stringResource(R.string.gov_cost_unknown)
                                },
                                tint = when (record.costStatus) {
                                    CostStatus.ACTUAL -> MaterialTheme.colorScheme.tertiary
                                    CostStatus.ESTIMATED -> MaterialTheme.colorScheme.secondary
                                    CostStatus.UNKNOWN -> MaterialTheme.colorScheme.outline
                                }
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        InfoRow(
                            label = stringResource(R.string.gov_tokens_label),
                            value = stringResource(R.string.gov_tokens_line, record.usage.inputTokens, record.usage.outputTokens) +
                                (if (record.usage.cachedTokens > 0) stringResource(R.string.gov_tokens_cached_suffix, record.usage.cachedTokens) else "")
                        )
                        InfoRow(
                            label = stringResource(R.string.gov_cost_label),
                            value = displayMicroCurrency(record.cost?.amountMicro, record.cost?.currency ?: "USD"),
                            valueTint = if (record.cost?.amountMicro != null) MaterialTheme.colorScheme.secondary
                            else MaterialTheme.colorScheme.outline
                        )
                        InfoRow(
                            label = stringResource(R.string.gov_billing_label),
                            value = billingText(record.billingClass.name),
                            monospace = false
                        )
                        InfoRow(
                            label = stringResource(R.string.gov_attribution_label),
                            value = buildString {
                                record.agentId?.let { append(stringResource(R.string.gov_attribution_agent, it.take(12))) }
                                record.providerId?.let { if (isNotEmpty()) append(" • "); append(stringResource(R.string.gov_attribution_provider, it)) }
                                if (isEmpty()) append(stringResource(R.string.gov_attribution_unavailable))
                            },
                            monospace = true
                        )
                    }
                }
            }
        }

        // ===================== CAPABILITY RADAR =====================
        item {
            SectionHeader(
                icon = Icons.Default.Radar,
                title = stringResource(R.string.gov_radar_title, state.radarCapabilityStatuses.size)
            )
        }

        if (state.radarCapabilityStatuses.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Default.Radar,
                    title = stringResource(R.string.gov_radar_empty_title),
                    hint = stringResource(R.string.gov_radar_empty_hint)
                )
            }
        } else {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    )
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = stringResource(R.string.gov_evidence_chart_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        MiniBarChart(
                            values = state.radarCapabilityStatuses.map { it.evidenceCount.toFloat() },
                            barTint = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            }
            items(state.radarCapabilityStatuses, key = { it.capabilityKey }) { status ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    )
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = status.capabilityKey,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            StatusBadge(
                                text = stateText(status.state.name),
                                tint = stateTint(status.state)
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusBadge(
                                text = healthText(status.health.name),
                                tint = status.health.toTint()
                            )
                            StatusBadge(
                                text = trendText(status.trend.name),
                                tint = status.trend.toTint()
                            )
                            StatusBadge(
                                text = stringResource(R.string.gov_evidence_count, status.evidenceCount),
                                tint = MaterialTheme.colorScheme.outline
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = status.rationale,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // ===================== RECOMMENDATIONS =====================
        if (state.radarRecommendations.isNotEmpty()) {
            item {
                SectionHeader(
                    icon = Icons.Default.TrendingUp,
                    title = stringResource(R.string.gov_recommendations_title, state.radarRecommendations.size)
                )
            }
            items(state.radarRecommendations, key = { it.id }) { reco ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = when (reco.priority) {
                            RecommendationPriority.CRITICAL -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                            RecommendationPriority.HIGH -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        }
                    )
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                        Column(modifier = Modifier.weight(1f)) {
                            StatusBadge(
                                text = when (reco.priority) {
                                    RecommendationPriority.LOW -> stringResource(R.string.gov_priority_low)
                                    RecommendationPriority.MEDIUM -> stringResource(R.string.gov_priority_medium)
                                    RecommendationPriority.HIGH -> stringResource(R.string.gov_priority_high)
                                    RecommendationPriority.CRITICAL -> stringResource(R.string.gov_priority_critical)
                                },
                                tint = when (reco.priority) {
                                    RecommendationPriority.CRITICAL -> MaterialTheme.colorScheme.error
                                    RecommendationPriority.HIGH -> MaterialTheme.colorScheme.secondary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = reco.message,
                                style = MaterialTheme.typography.bodySmall
                            )
                            reco.actionHint?.let {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = stringResource(R.string.gov_action_hint, it),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(
                            onClick = { viewModel.dismissRadarRecommendation(reco.id) },
                            modifier = Modifier.testTag("radar_recommendation_${reco.id}")
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = stringResource(R.string.gov_dismiss_recommendation_cd),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // ===================== STATE CHANGES =====================
        if (state.radarChanges.isNotEmpty()) {
            item {
                SectionHeader(
                    icon = Icons.Default.TrendingUp,
                    title = stringResource(R.string.gov_changes_title, state.radarChanges.size)
                )
            }
            items(state.radarChanges, key = { it.id }) { change ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    )
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = change.capabilityKey,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${stateText(change.fromState.name)} ← ${stateText(change.toState.name)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (change.detail.isNotBlank()) {
                            Text(
                                text = change.detail,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}

// ---------------------------------------------------------------------------
// Resource-backed label maps (AR/EN, D-16) — honest UNKNOWN rendering
// preserved: unrecognized codes pass through raw, never masked.
// ---------------------------------------------------------------------------

@Composable
private fun policyText(action: String): String = when (action) {
    // GAP-05 (ADR-5b): honest text — the strict limit denies LLM generation
    // steps at BOTH the decision gate and the pre-execution gate (executeLlmStep);
    // LOCAL tools (ملفات/تشخيص) carry no cash cost and are not cash-denied.
    "HARD_LIMIT" -> stringResource(R.string.gov_policy_hard)
    "SOFT_LIMIT" -> stringResource(R.string.gov_policy_soft)
    "AUTO_DOWNGRADE" -> stringResource(R.string.gov_policy_downgrade)
    "AUTO_LOCAL_FALLBACK" -> stringResource(R.string.gov_policy_local_fallback)
    "REQUIRE_APPROVAL" -> stringResource(R.string.gov_policy_approval)
    else -> action
}

@Composable
private fun billingText(billing: String): String = when (billing) {
    "FREE" -> stringResource(R.string.gov_billing_free)
    "PAID" -> stringResource(R.string.gov_billing_paid)
    "TRIAL" -> stringResource(R.string.gov_billing_trial)
    "CREDIT" -> stringResource(R.string.gov_billing_credit)
    else -> stringResource(R.string.gov_billing_unset)
}

@Composable
private fun stateText(state: String): String = when (state) {
    "UNKNOWN" -> stringResource(R.string.gov_state_unknown)
    "PLANNED" -> stringResource(R.string.gov_state_planned)
    "AVAILABLE" -> stringResource(R.string.gov_state_available)
    "PARTIAL" -> stringResource(R.string.gov_state_partial)
    "DEGRADED" -> stringResource(R.string.gov_state_degraded)
    "BLOCKED" -> stringResource(R.string.gov_state_blocked)
    "FAILED" -> stringResource(R.string.gov_state_failed)
    "DISABLED" -> stringResource(R.string.gov_state_disabled)
    "DEPRECATED" -> stringResource(R.string.gov_state_deprecated)
    else -> state
}

@Composable
private fun stateTint(state: OperationalCapabilityState): androidx.compose.ui.graphics.Color = when (state) {
    OperationalCapabilityState.AVAILABLE -> MaterialTheme.colorScheme.tertiary
    OperationalCapabilityState.PARTIAL, OperationalCapabilityState.DEGRADED -> MaterialTheme.colorScheme.secondary
    OperationalCapabilityState.BLOCKED, OperationalCapabilityState.FAILED -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.outline
}

@Composable
private fun healthText(health: String): String = when (health) {
    "HEALTHY" -> stringResource(R.string.gov_health_healthy)
    "DEGRADED_HEALTH" -> stringResource(R.string.gov_health_degraded)
    "FAILING" -> stringResource(R.string.gov_health_failing)
    "UNAVAILABLE" -> stringResource(R.string.gov_health_unavailable)
    else -> stringResource(R.string.gov_health_unknown)
}

@Composable
private fun trendText(trend: String): String = when (trend) {
    "IMPROVING" -> stringResource(R.string.gov_trend_improving)
    "STABLE" -> stringResource(R.string.gov_trend_stable)
    "DETERIORATING" -> stringResource(R.string.gov_trend_deteriorating)
    else -> stringResource(R.string.gov_trend_unknown)
}

@Composable
private fun CapabilityHealth.toTint(): androidx.compose.ui.graphics.Color = when (this) {
    CapabilityHealth.HEALTHY -> MaterialTheme.colorScheme.tertiary
    CapabilityHealth.DEGRADED_HEALTH, CapabilityHealth.UNAVAILABLE -> MaterialTheme.colorScheme.secondary
    else -> MaterialTheme.colorScheme.outline
}

@Composable
private fun CapabilityTrend.toTint(): androidx.compose.ui.graphics.Color = when (this) {
    CapabilityTrend.IMPROVING -> MaterialTheme.colorScheme.tertiary
    CapabilityTrend.DETERIORATING -> MaterialTheme.colorScheme.secondary
    else -> MaterialTheme.colorScheme.outline
}
