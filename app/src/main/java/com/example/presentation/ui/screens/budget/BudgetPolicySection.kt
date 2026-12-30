package com.example.presentation.ui.screens.budget

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.presentation.ui.format.DateInput
import com.example.presentation.ui.format.displayDateTime
import com.example.presentation.ui.format.uiString
import com.example.presentation.viewmodel.BudgetViewModel

/**
 * ============================================================================
 * BudgetPolicySection — the POLICY tab (Phase 6 §6.5): the CURRENT policy's
 * summary, the immutable-version rule stated plainly, and the focused
 * editor (a full-height sheet with a pinned save — never a long form buried
 * in one scroll).
 * ============================================================================
 */
@Composable
internal fun BudgetPolicySection(
    state: BudgetViewModel.BudgetUiState,
    onConfigure: (String, String, String, String) -> Unit,
    onOpenEditor: (Boolean) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxWidth().testTag("budget_policy_section"),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            // ---- The CURRENT policy summary (the authority projection's
            // policy facts — never fabricated) ----
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .testTag("budget_policy_summary_card"),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                )
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = stringResource(R.string.budget_policy_current_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    val policy = state.authority?.modernPolicy
                    if (policy == null) {
                        Text(
                            text = stringResource(R.string.budget_authority_none),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    } else {
                        val period = state.authority?.modernPeriod
                        Text(
                            text = stringResource(
                                R.string.budget_policy_summary_line,
                                policy.budgetName, policy.policyVersion
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        Text(
                            text = stringResource(
                                R.string.budget_authority_period,
                                period?.let { displayDateTime(it.periodStartEpochMs) } ?: "—",
                                period?.let { displayDateTime(it.periodEndEpochMs) } ?: "—"
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = stringResource(R.string.budget_authority_overage, policy.overagePolicy),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    // §6.5: the immutable-version rule stated PLAINLY before
                    // any edit — an edit creates a NEW version; the history is
                    // never rewritten.
                    Text(
                        text = stringResource(R.string.budget_policy_immutable_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Button(
                        onClick = { onOpenEditor(true) },
                        enabled = !state.isSavingBudget,
                        modifier = Modifier.testTag("budget_policy_open_editor")
                    ) {
                        Text(stringResource(R.string.budget_edit_policy_action))
                    }
                    // The last honest outcome of the editor's action (Created /
                    // NewVersion / NewPeriod / Unchanged / Failed — the VM
                    // maps the service's real outcomes; nothing fake).
                    state.managementMessage?.let { message ->
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = uiString(message),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
        item { SectionBottomSpacer() }
    }

    if (state.isPolicyEditorOpen) {
        BudgetPolicyEditorSheet(
            state = state,
            onConfigure = onConfigure,
            onDismiss = { onOpenEditor(false) }
        )
    }
}

// ---------------------------------------------------------------------------
// The focused policy editor (§6.5): amount + explicit currency + overage
// behavior with each option's consequence + the period length — and a live
// PREVIEW of the window the values produce (formatted dates, never epoch
// millis). Save is an EXPLICIT confirm; the sheet keeps the draft while it
// is open (rotation-safe).
// ---------------------------------------------------------------------------

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun BudgetPolicyEditorSheet(
    state: BudgetViewModel.BudgetUiState,
    onConfigure: (String, String, String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var amountInput by rememberSaveable { mutableStateOf("") }
    var currencyInput by rememberSaveable { mutableStateOf("USD") }
    var overagePolicy by rememberSaveable {
        mutableStateOf(com.example.application.budget.BudgetLedgerService.OVERAGE_HARD_LIMIT)
    }
    var periodDaysInput by rememberSaveable { mutableStateOf("30") }

    BudgetEditorSheet(
        title = stringResource(R.string.budget_editor_title),
        onDismiss = onDismiss,
        message = state.managementMessage?.let { uiString(it) },
        onSave = {
            onConfigure(amountInput, currencyInput, overagePolicy, periodDaysInput)
        },
        saveEnabled = amountInput.isNotBlank() && !state.isSavingBudget,
        tag = "budget_policy_editor"
    ) {
        item {
            Text(
                text = stringResource(R.string.budget_editor_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { amountInput = it },
                    label = { Text(stringResource(R.string.budget_editor_amount_label)) },
                    placeholder = { Text(stringResource(R.string.budget_editor_amount_hint)) },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                    ),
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
        }
        item {
            Text(
                text = stringResource(R.string.budget_editor_overage_title),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
        item {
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
        }
        item {
            // §6.5: each overage option's CONSEQUENCE, stated on the form.
            Text(
                text = when (overagePolicy) {
                    com.example.application.budget.BudgetLedgerService.OVERAGE_HARD_LIMIT ->
                        stringResource(R.string.budget_overage_hard_hint)
                    com.example.application.budget.BudgetLedgerService.OVERAGE_SOFT_LIMIT ->
                        stringResource(R.string.budget_overage_soft_hint)
                    else -> stringResource(R.string.budget_overage_approval_hint)
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            OutlinedTextField(
                value = periodDaysInput,
                onValueChange = { periodDaysInput = it },
                label = { Text(stringResource(R.string.budget_editor_period_days)) },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("budget_editor_period_days")
            )
        }
        item {
            // §6.5: the change-effect PREVIEW — the concrete window the
            // values produce (formatted, live), and the version rule.
            val days = periodDaysInput.trim().toIntOrNull() ?: 0
            val startMs = System.currentTimeMillis()
            val endMs = startMs + days * 86_400_000L
            Text(
                text = if (days in 1..3650) {
                    stringResource(
                        R.string.budget_policy_preview_window,
                        DateInput.preview(startMs), DateInput.preview(endMs)
                    )
                } else {
                    stringResource(R.string.budget_policy_preview_invalid_days)
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary
            )
        }
        item {
            if (state.isSavingBudget) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.width(16.dp).height(16.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.budget_editor_saving), style = MaterialTheme.typography.labelSmall)
                }
            }
            // STAGE 2B (WS-F): the editor's validation error channel —
            // invalid input is DISPLAYED, never silently dropped.
            state.inputError?.let { error ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = uiString(error),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("budget_editor_validation")
                )
            }
        }
    }
}
