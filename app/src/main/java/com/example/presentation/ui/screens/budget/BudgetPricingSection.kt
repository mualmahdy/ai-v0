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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.core.budget.BillingClass
import com.example.presentation.ui.format.DateInput
import com.example.presentation.ui.format.displayDateTime
import com.example.presentation.ui.format.displayMicroCurrency
import com.example.presentation.ui.format.uiString
import com.example.presentation.viewmodel.BudgetViewModel

/**
 * ============================================================================
 * BudgetPricingSection — the PRICING & COMMITMENTS tab (Phase 6 §6.6/§6.7):
 * the pricing editor (input / output / CACHED-INPUT — P6-R09 — with the
 * explicit currency, BillingClass, effective window and evidence), the
 * recorded evidence list, the FX-rule editor (HUMAN dates — §6.7), and the
 * entitlements editor.
 * ============================================================================
 */
@Composable
internal fun BudgetPricingSection(
    viewModel: BudgetViewModel,
    state: BudgetViewModel.BudgetUiState,
    onCheck: (String, String?, String?) -> Unit,
    onSave: (String, String?, String?, String?, String?, String?, String?, BillingClass, Long?, String?) -> Unit,
    onResync: () -> Unit,
    onRegisterFx: (String, String, String, Long?, Long?, String) -> Unit,
    onRegisterEntitlement: (
        String, String, String, String, String, String, String, String,
        String, String, Long?, Long?, String
    ) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxWidth().testTag("budget_pricing_section"),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ---------- The pricing editor's entry ----------
        item {
            SectionEntryCard(
                title = stringResource(R.string.budget_pricing_title),
                hint = stringResource(R.string.budget_pricing_hint),
                openTag = "pricing_editor_entry",
                openLabel = stringResource(R.string.budget_pricing_register_action),
                inFlight = state.isSavingPricing,
                onOpen = { viewModel.setEditorOpen(BudgetViewModel.EditorKind.PRICING, true) }
            )
        }

        // ---------- The recorded evidence list ----------
        item {
            SectionTitle(text = stringResource(R.string.budget_section_pricing, state.pricingEntries.size))
        }
        if (state.pricingEntries.isEmpty()) {
            item { HonestEmptyCard(text = stringResource(R.string.budget_pricing_empty)) }
        } else {
            items(state.pricingEntries, key = { it.id }) { entry ->
                PricingEntryCard(entry = entry)
            }
        }

        // ---------- The FX-rule editor's entry ----------
        item {
            SectionTitle(text = stringResource(R.string.budget_section_fx, state.fxRules.size))
            SectionEntryCard(
                title = stringResource(R.string.budget_fx_title),
                hint = stringResource(R.string.budget_fx_hint),
                openTag = "fx_editor_entry",
                openLabel = stringResource(R.string.budget_fx_register_action),
                inFlight = state.isSavingFxRule,
                onOpen = { viewModel.setEditorOpen(BudgetViewModel.EditorKind.FX, true) }
            )
        }
        if (state.fxRules.isEmpty()) {
            item {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier.testTag("fx_empty_state")
                ) { HonestEmptyCard(text = stringResource(R.string.budget_fx_empty)) }
            }
        } else {
            items(state.fxRules, key = { it.ruleId }) { rule ->
                FxRuleCard(rule = rule)
            }
        }

        // ---------- The entitlements editor's entry ----------
        item {
            SectionTitle(text = stringResource(R.string.budget_section_entitlements, state.entitlements.size))
            SectionEntryCard(
                title = stringResource(R.string.budget_entitlement_title),
                hint = stringResource(R.string.budget_entitlement_hint),
                openTag = "entitlement_editor_entry",
                openLabel = stringResource(R.string.budget_entitlement_register_action),
                inFlight = state.isSavingEntitlement,
                onOpen = { viewModel.setEditorOpen(BudgetViewModel.EditorKind.ENTITLEMENT, true) }
            )
        }
        if (state.entitlements.isEmpty()) {
            item {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier.testTag("entitlements_empty_state")
                ) { HonestEmptyCard(text = stringResource(R.string.budget_entitlements_empty)) }
            }
        } else {
            items(state.entitlements, key = { it.entitlementId }) { entitlement ->
                EntitlementCard(entitlement = entitlement)
            }
        }

        item { SectionBottomSpacer() }
    }

    if (state.isPricingEditorOpen) {
        PricingEditorSheet(state = state, onCheck = onCheck, onSave = onSave, onResync = onResync,
            onDismiss = { viewModel.setEditorOpen(BudgetViewModel.EditorKind.PRICING, false) })
    }
    if (state.isFxEditorOpen) {
        FxEditorSheet(state = state, onRegister = onRegisterFx,
            onDismiss = { viewModel.setEditorOpen(BudgetViewModel.EditorKind.FX, false) })
    }
    if (state.isEntitlementEditorOpen) {
        EntitlementEditorSheet(state = state, onRegister = onRegisterEntitlement,
            onDismiss = { viewModel.setEditorOpen(BudgetViewModel.EditorKind.ENTITLEMENT, false) })
    }
}

/** A compact open-an-editor card (the section's focused sheet entry). */
@Composable
private fun SectionEntryCard(
    title: String,
    hint: String,
    openTag: String,
    openLabel: String,
    inFlight: Boolean,
    onOpen: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag(openTag),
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
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (inFlight) {
                CircularProgressIndicator(
                    modifier = Modifier.width(16.dp).height(16.dp),
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            TextButton(onClick = onOpen, modifier = Modifier.testTag("${openTag}_open")) {
                Text(openLabel)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// §6.6 — the PRICING editor: provider/service/model (free input stays
// possible for pre-registration — the service's identityStatus warning is
// the honest response), input / output / CACHED-INPUT prices (P6-R09 — the
// VM has supported the field all along; the surface finally shows it), the
// EXPLICIT currency, the BillingClass, the effective window as a human
// date, and the evidence reference. USER_CONFIG never renders as verified.
// ---------------------------------------------------------------------------
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PricingEditorSheet(
    state: BudgetViewModel.BudgetUiState,
    onCheck: (String, String?, String?) -> Unit,
    onSave: (String, String?, String?, String?, String?, String?, String?, BillingClass, Long?, String?) -> Unit,
    onResync: () -> Unit,
    onDismiss: () -> Unit
) {
    // PHASE 6 (§6.4): a unit card's «إدارة السعر» may have handed the editor
    // a TYPED prefill identity — the fields initialize from it (and reset
    // if a different prefill arrives while the sheet is open).
    val prefill = state.pricingPrefill
    var providerInput by rememberSaveable(prefill) { mutableStateOf(prefill?.providerId ?: "") }
    var serviceInput by rememberSaveable(prefill) { mutableStateOf(prefill?.serviceId ?: "") }
    var modelInput by rememberSaveable(prefill) { mutableStateOf(prefill?.modelId ?: "") }
    var inputPriceInput by rememberSaveable { mutableStateOf("") }
    var outputPriceInput by rememberSaveable { mutableStateOf("") }
    var cachedPriceInput by rememberSaveable { mutableStateOf("") }
    var currencyInput by rememberSaveable { mutableStateOf("USD") }
    var billingClass by rememberSaveable { mutableStateOf(BillingClass.PAID) }
    var untilDateInput by rememberSaveable { mutableStateOf("") }
    var evidenceInput by rememberSaveable { mutableStateOf("") }

    val untilEpoch = DateInput.parseToEpochMs(untilDateInput)
    val untilDateValid = untilDateInput.isBlank() || untilEpoch != null

    BudgetEditorSheet(
        title = stringResource(R.string.budget_pricing_register_action),
        onDismiss = onDismiss,
        message = state.managementMessage?.let { uiString(it) },
        onSave = {
            onSave(
                providerInput.trim(), serviceInput.trim(), modelInput.trim(),
                inputPriceInput, outputPriceInput, cachedPriceInput,
                currencyInput.ifBlank { "USD" }, billingClass, untilEpoch,
                evidenceInput.trim().ifBlank { null }
            )
        },
        saveEnabled = providerInput.isNotBlank() &&
            (inputPriceInput.isNotBlank() || outputPriceInput.isNotBlank() ||
                cachedPriceInput.isNotBlank()) && !state.isSavingPricing && untilDateValid,
        tag = "pricing_editor"
    ) {
        item {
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
        }
        item {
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
        }
        item {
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
        }
        item {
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
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = inputPriceInput,
                    onValueChange = { inputPriceInput = it },
                    label = { Text(stringResource(R.string.budget_pricing_input_label)) },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.Decimal
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pricing_form_input_price")
                )
                OutlinedTextField(
                    value = outputPriceInput,
                    onValueChange = { outputPriceInput = it },
                    label = { Text(stringResource(R.string.budget_pricing_output_label)) },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.Decimal
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pricing_form_output_price")
                )
            }
        }
        item {
            // P6-R09: the CACHED-INPUT price field — the ViewModel has parsed
            // and stored it since Stage 2B; the surface finally lets the
            // user enter it (previously a hardcoded null).
            OutlinedTextField(
                value = cachedPriceInput,
                onValueChange = { cachedPriceInput = it },
                label = { Text(stringResource(R.string.budget_pricing_cached_label)) },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = KeyboardType.Decimal
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pricing_form_cached_price")
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = currencyInput,
                    onValueChange = { currencyInput = it },
                    label = { Text(stringResource(R.string.budget_currency_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .width(120.dp)
                        .testTag("pricing_form_currency")
                )
                // §6.6: BillingClass is EXPLICIT (FREE/PAID/TRIAL/CREDIT/
                // LOCAL/UNKNOWN — the enum's own semantics; Local is never
                // relabeled "free").
                BillingClassPicker(
                    selected = billingClass,
                    onSelect = { billingClass = it },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        item {
            // §6.6: the optional effective-until window as a HUMAN date
            // (never raw epoch millis); the live preview shows exactly what
            // will be stored. Blank = open-ended (the field says so).
            OutlinedTextField(
                value = untilDateInput,
                onValueChange = { untilDateInput = it },
                label = { Text(stringResource(R.string.budget_fx_until_date_label)) },
                placeholder = { Text(stringResource(R.string.budget_date_placeholder)) },
                singleLine = true,
                supportingText = {
                    Text(
                        text = when {
                            !untilDateValid -> stringResource(R.string.budget_invalid_date)
                            untilEpoch != null -> stringResource(R.string.budget_date_preview, DateInput.preview(untilEpoch))
                            else -> stringResource(R.string.budget_fx_open_ended_suffix)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (!untilDateValid) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.tertiary
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pricing_form_until_date")
            )
        }
        item {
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
        }
        item {
            Text(
                text = stringResource(R.string.budget_pricing_user_config_badge_note),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            state.inputError?.let { error ->
                Text(
                    text = uiString(error),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("pricing_form_validation")
                )
            }
            if (state.managementMessage carriesResKey "budget_vm_pricing_registered_sync_failed") {
                TextButton(onClick = onResync, modifier = Modifier.testTag("pricing_form_resync")) {
                    Text(stringResource(R.string.budget_pricing_resync))
                }
            }
        }
    }
}

@Composable
private fun BillingClassPicker(
    selected: BillingClass,
    onSelect: (BillingClass) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(
        onClick = { expanded = true },
        modifier = modifier
            .testTag("pricing_form_billing_class")
    ) {
        Text(
            text = stringResource(R.string.budget_pricing_billing_class, selected.name),
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        BillingClass.entries.forEach { kind ->
            DropdownMenuItem(
                text = { Text(kind.name) },
                onClick = { onSelect(kind); expanded = false }
            )
        }
    }
}

// ---------------------------------------------------------------------------
// §6.7 — the FX-rule editor: from/to + rate + HUMAN effective dates + the
// rule's authority. No implicit 1:1 (the service rejects it); the preview
// shows the parsed window before the explicit save.
// ---------------------------------------------------------------------------
@Composable
private fun FxEditorSheet(
    state: BudgetViewModel.BudgetUiState,
    onRegister: (String, String, String, Long?, Long?, String) -> Unit,
    onDismiss: () -> Unit
) {
    var fromInput by rememberSaveable { mutableStateOf("") }
    var toInput by rememberSaveable { mutableStateOf("") }
    var rateInput by rememberSaveable { mutableStateOf("") }
    var fromDateInput by rememberSaveable { mutableStateOf("") }
    var untilDateInput by rememberSaveable { mutableStateOf("") }
    var authorityInput by rememberSaveable { mutableStateOf("") }

    // §6.7/§6.5: HUMAN dates parse to epoch-ms and stay NULL when BLANK —
    // the ViewModel (the one clock authority) resolves a blank "from" to
    // its own now, a blank "until" to open-ended. The supporting lines
    // preview EXACTLY what will be stored — never a silent default.
    val fromEpoch = DateInput.parseToEpochMs(fromDateInput)
    val untilEpoch = DateInput.parseToEpochMs(untilDateInput)
    val datesValid =
        (fromDateInput.isBlank() || fromEpoch != null) &&
        (untilDateInput.isBlank() || untilEpoch != null)

    BudgetEditorSheet(
        title = stringResource(R.string.budget_fx_register_action),
        onDismiss = onDismiss,
        message = state.managementMessage
            ?.takeIf {
                it carriesResKey "budget_vm_fx_registered" ||
                    it carriesResKey "budget_vm_fx_replayed" ||
                    it carriesResKey "budget_vm_fx_rejected"
            }
            ?.let { uiString(it) },
        onSave = {
            onRegister(fromInput.trim(), toInput.trim(), rateInput, fromEpoch, untilEpoch, authorityInput)
        },
        saveEnabled = fromInput.isNotBlank() && toInput.isNotBlank() &&
            rateInput.isNotBlank() && datesValid && !state.isSavingFxRule,
        tag = "fx_editor"
    ) {
        item {
            Text(
                text = stringResource(R.string.budget_fx_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("fx_form_honesty_note")
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = fromInput, onValueChange = { fromInput = it },
                    label = { Text(stringResource(R.string.budget_fx_from_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("fx_form_from")
                )
                OutlinedTextField(
                    value = toInput, onValueChange = { toInput = it },
                    label = { Text(stringResource(R.string.budget_fx_to_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("fx_form_to")
                )
            }
        }
        item {
            OutlinedTextField(
                value = rateInput, onValueChange = { rateInput = it },
                label = { Text(stringResource(R.string.budget_fx_rate_label)) },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = KeyboardType.Decimal
                ),
                modifier = Modifier.fillMaxWidth().testTag("fx_form_rate")
            )
        }
        item {
            // §6.7/§6.5: HUMAN dates with a live formatted preview — the
            // user sees what will be stored; blank = the documented default.
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = fromDateInput, onValueChange = { fromDateInput = it },
                    label = { Text(stringResource(R.string.budget_fx_from_date_label)) },
                    placeholder = { Text(stringResource(R.string.budget_date_placeholder)) },
                    singleLine = true,
                    supportingText = {
                        Text(
                            text = when {
                                !datesValid -> stringResource(R.string.budget_invalid_date)
                                fromEpoch != null ->
                                    stringResource(R.string.budget_date_preview, DateInput.preview(fromEpoch))
                                else -> stringResource(R.string.budget_fx_from_now_hint)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (!datesValid) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.tertiary
                        )
                    },
                    modifier = Modifier.weight(1f).testTag("fx_form_from_date")
                )
                OutlinedTextField(
                    value = untilDateInput, onValueChange = { untilDateInput = it },
                    label = { Text(stringResource(R.string.budget_fx_until_date_label)) },
                    placeholder = { Text(stringResource(R.string.budget_date_placeholder)) },
                    singleLine = true,
                    supportingText = {
                        Text(
                            text = if (!datesValid) stringResource(R.string.budget_invalid_date)
                            else if (untilEpoch != null) stringResource(R.string.budget_date_preview, DateInput.preview(untilEpoch))
                            else stringResource(R.string.budget_fx_open_ended_suffix),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (!datesValid) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.tertiary
                        )
                    },
                    modifier = Modifier.weight(1f).testTag("fx_form_until_date")
                )
            }
        }
        item {
            OutlinedTextField(
                value = authorityInput, onValueChange = { authorityInput = it },
                label = { Text(stringResource(R.string.budget_fx_authority_label)) },
                placeholder = { Text("operator") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("fx_form_authority")
            )
        }
        item {
            state.inputError?.let { error ->
                Text(
                    text = uiString(error),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("fx_form_validation")
                )
            }
            state.managementMessage?.let { message ->
                val isFxOutcome = message carriesResKey "budget_vm_fx_registered" ||
                    message carriesResKey "budget_vm_fx_replayed" ||
                    message carriesResKey "budget_vm_fx_rejected"
                if (isFxOutcome) {
                    Text(
                        text = uiString(message),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("fx_form_message")
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// §6.7 — the entitlement editor: the type/value-kind shape drives the
// enabled fields; the validity window is a HUMAN date pair.
// ---------------------------------------------------------------------------
@Composable
private fun EntitlementEditorSheet(
    state: BudgetViewModel.BudgetUiState,
    onRegister: (
        String, String, String, String, String, String, String, String,
        String, String, Long?, Long?, String
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var providerInput by rememberSaveable { mutableStateOf("") }
    var scopeInput by rememberSaveable { mutableStateOf("") }
    var typeInput by rememberSaveable {
        mutableStateOf(com.example.application.budget.EntitlementManagementService.ENTITLEMENT_TYPES.first().first)
    }
    var valueKindInput by rememberSaveable {
        mutableStateOf(com.example.application.budget.EntitlementManagementService.VALUE_KINDS.first())
    }
    var quantityInput by rememberSaveable { mutableStateOf("") }
    var unitInput by rememberSaveable { mutableStateOf("") }
    var monetaryInput by rememberSaveable { mutableStateOf("") }
    var currencyInput by rememberSaveable { mutableStateOf("") }
    var creditInput by rememberSaveable { mutableStateOf("") }
    var creditUnitInput by rememberSaveable { mutableStateOf("") }
    var startsDateInput by rememberSaveable { mutableStateOf("") }
    var expiresDateInput by rememberSaveable { mutableStateOf("") }
    var resetPolicyInput by rememberSaveable { mutableStateOf("") }

    val startsEpoch = DateInput.parseToEpochMs(startsDateInput)
    val expiresEpoch = DateInput.parseToEpochMs(expiresDateInput)
    val datesValid =
        (startsDateInput.isBlank() || startsEpoch != null) &&
        (expiresDateInput.isBlank() || expiresEpoch != null)

    BudgetEditorSheet(
        title = stringResource(R.string.budget_entitlement_register_action),
        onDismiss = onDismiss,
        message = state.managementMessage
            ?.takeIf {
                it carriesResKey "budget_vm_entitlement_registered" ||
                    it carriesResKey "budget_vm_entitlement_replayed" ||
                    it carriesResKey "budget_vm_entitlement_rejected"
            }
            ?.let { uiString(it) },
        onSave = {
            onRegister(
                providerInput, scopeInput, typeInput, valueKindInput,
                quantityInput, unitInput, monetaryInput, currencyInput,
                creditInput, creditUnitInput, startsEpoch, expiresEpoch,
                resetPolicyInput
            )
        },
        saveEnabled = !state.isSavingEntitlement && providerInput.isNotBlank() &&
            scopeInput.isNotBlank() && datesValid,
        tag = "entitlement_editor"
    ) {
        item {
            Text(
                text = stringResource(R.string.budget_entitlement_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("entitlement_form_honesty_note")
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = providerInput, onValueChange = { providerInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_provider_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("entitlement_provider_input")
                )
                OutlinedTextField(
                    value = scopeInput, onValueChange = { scopeInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_scope_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("entitlement_scope_input")
                )
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EntitlementTypeDropdown(
                    selected = typeInput,
                    onSelect = { typeInput = it },
                    modifier = Modifier.weight(1f)
                )
                EntitlementValueKindDropdown(
                    selected = valueKindInput,
                    onSelect = { valueKindInput = it },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = quantityInput, onValueChange = { quantityInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_quantity_label)) },
                    singleLine = true,
                    enabled = valueKindInput == com.example.application.budget.EntitlementService.VALUE_QUANTITY_LIMIT,
                    modifier = Modifier.weight(1f).testTag("entitlement_quantity_input")
                )
                OutlinedTextField(
                    value = unitInput, onValueChange = { unitInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_unit_label)) },
                    singleLine = true,
                    enabled = valueKindInput == com.example.application.budget.EntitlementService.VALUE_QUANTITY_LIMIT,
                    modifier = Modifier.weight(1f).testTag("entitlement_unit_input")
                )
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = monetaryInput, onValueChange = { monetaryInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_monetary_label)) },
                    singleLine = true,
                    enabled = valueKindInput == com.example.application.budget.EntitlementService.VALUE_MONETARY_CREDIT,
                    modifier = Modifier.weight(1f).testTag("entitlement_monetary_input")
                )
                OutlinedTextField(
                    value = currencyInput, onValueChange = { currencyInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_currency_label)) },
                    singleLine = true,
                    enabled = valueKindInput == com.example.application.budget.EntitlementService.VALUE_MONETARY_CREDIT,
                    modifier = Modifier.weight(1f).testTag("entitlement_currency_input")
                )
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = creditInput, onValueChange = { creditInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_credit_label)) },
                    singleLine = true,
                    enabled = valueKindInput == com.example.application.budget.EntitlementService.VALUE_PROVIDER_CREDIT,
                    modifier = Modifier.weight(1f).testTag("entitlement_credit_input")
                )
                OutlinedTextField(
                    value = creditUnitInput, onValueChange = { creditUnitInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_credit_unit_label)) },
                    singleLine = true,
                    enabled = valueKindInput == com.example.application.budget.EntitlementService.VALUE_PROVIDER_CREDIT,
                    modifier = Modifier.weight(1f).testTag("entitlement_credit_unit_input")
                )
            }
        }
        item {
            // §6.7: the validity window as HUMAN dates with live previews.
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = startsDateInput, onValueChange = { startsDateInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_starts_date_label)) },
                    placeholder = { Text(stringResource(R.string.budget_date_placeholder)) },
                    singleLine = true,
                    supportingText = {
                        Text(
                            text = if (startsEpoch != null) stringResource(R.string.budget_date_preview, DateInput.preview(startsEpoch))
                            else stringResource(R.string.budget_entitlement_window_open_start),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    },
                    modifier = Modifier.weight(1f).testTag("entitlement_starts_input")
                )
                OutlinedTextField(
                    value = expiresDateInput, onValueChange = { expiresDateInput = it },
                    label = { Text(stringResource(R.string.budget_entitlement_expires_date_label)) },
                    placeholder = { Text(stringResource(R.string.budget_date_placeholder)) },
                    singleLine = true,
                    supportingText = {
                        Text(
                            text = if (!datesValid) stringResource(R.string.budget_invalid_date)
                            else if (expiresEpoch != null) stringResource(R.string.budget_date_preview, DateInput.preview(expiresEpoch))
                            else stringResource(R.string.budget_entitlement_window_open_end),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (!datesValid) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.tertiary
                        )
                    },
                    modifier = Modifier.weight(1f).testTag("entitlement_expires_input")
                )
            }
        }
        item {
            OutlinedTextField(
                value = resetPolicyInput, onValueChange = { resetPolicyInput = it },
                label = { Text(stringResource(R.string.budget_entitlement_reset_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("entitlement_reset_input")
            )
        }
        item {
            state.inputError?.let { error ->
                Text(
                    text = uiString(error),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("entitlement_input_error")
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// The recorded-evidence rows (VERBATIM from the pre-Phase-6 screen — the
// provenance badge stays honest: USER_CONFIG is never rendered "verified")
// ---------------------------------------------------------------------------
@Composable
internal fun PricingEntryCard(entry: com.example.domain.core.budget.PricingEntry) {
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
                modifier = Modifier.width(16.dp)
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
                        entry.cachedInputPricePerMillion?.let { price ->
                            append(stringResource(R.string.budget_pricing_cached_price_line, displayMicroCurrency(price.amountMicro, price.currency)))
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

/** VERBATIM from the pre-Phase-6 screen (immutable rules, applicability derived). */
@Composable
internal fun FxRuleCard(rule: com.example.application.budget.FxRuleManagementService.FxRuleView) {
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
                modifier = Modifier.width(16.dp)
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

/** The entitlement-type label map (AR/EN resources; unknown codes pass through honestly). */
@Composable
internal fun entitlementTypeLabel(type: String): String = when (type) {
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
private fun EntitlementTypeDropdown(
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val types = com.example.application.budget.EntitlementManagementService.ENTITLEMENT_TYPES
    OutlinedButton(
        onClick = { expanded = true },
        modifier = modifier.testTag("entitlement_type_dropdown")
    ) {
        Text(stringResource(R.string.budget_entitlement_type, entitlementTypeLabel(selected)))
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        types.forEach { (value, _) ->
            DropdownMenuItem(
                text = { Text(entitlementTypeLabel(value)) },
                onClick = { onSelect(value); expanded = false }
            )
        }
    }
}

@Composable
private fun EntitlementValueKindDropdown(
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val kinds = com.example.application.budget.EntitlementManagementService.VALUE_KINDS
    OutlinedButton(
        onClick = { expanded = true },
        modifier = modifier.testTag("entitlement_valuekind_dropdown")
    ) {
        Text(stringResource(R.string.budget_entitlement_value_kind, selected))
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        kinds.forEach { value ->
            DropdownMenuItem(
                text = { Text(value) },
                onClick = { onSelect(value); expanded = false }
            )
        }
    }
}

/** VERBATIM from the pre-Phase-6 screen (verification honesty preserved). */
@Composable
internal fun EntitlementCard(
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$typeLabel • ${entitlement.providerId}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(R.string.budget_entitlement_scope, entitlement.applicabilityScopeId),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = if (entitlement.isWindowActive) stringResource(R.string.budget_entitlement_active)
                    else stringResource(R.string.budget_entitlement_out_of_window),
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
