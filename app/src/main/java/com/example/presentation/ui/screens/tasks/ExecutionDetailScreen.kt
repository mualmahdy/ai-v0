package com.example.presentation.ui.screens.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.application.execution.ExecutionInspectionService
import com.example.presentation.ui.format.displayDateTime
import com.example.presentation.ui.format.displayMicroCurrency
import com.example.presentation.viewmodel.ExecutionDetailViewModel

/**
 * ============================================================================
 * ExecutionDetailScreen — D-FIW-8 (FIW Stage 4: the unified EXECUTION CENTER)
 * ============================================================================
 *
 * ONE screen that aggregates what the system ACTUALLY recorded for one
 * execution (identity, source conversation/project, agent + model, live
 * state, real steps, tool calls, approvals, usage + cost, produced
 * artifacts) and offers the two controls with a REAL backend (resume via
 * the durable-checkpoint authority; cancel via the same triple the chat
 * surface applies).
 *
 * HONESTY CONTRACT — the screen never invents a row:
 *  - absent context ⇒ the identity block marks what is unknown;
 *  - empty section ⇒ "لا شيء مُسجَّل" (nothing recorded), never a spinner;
 *  - cost UNKNOWN ⇒ counted, never summed into a number;
 *  - controls disabled ⇒ the reason is displayed.
 */
@Composable
fun ExecutionDetailScreen(
    viewModel: ExecutionDetailViewModel,
    onOpenSession: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_execution_detail")
    ) {
        // ---- Header -------------------------------------------------------
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("btn_execution_detail_back")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.exd_cd_back))
            }
            Text(
                text = stringResource(R.string.exd_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = viewModel::refresh, modifier = Modifier.testTag("btn_execution_detail_refresh")) {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.exd_cd_refresh))
            }
        }

        when {
            state.isLoading -> Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator()
                Spacer(modifier = Modifier.height(12.dp))
                Text(stringResource(R.string.exd_loading), style = MaterialTheme.typography.bodyMedium)
            }

            state.notFound -> HonestMessageCard(
                icon = { Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                title = stringResource(R.string.exd_not_found_title),
                body = stringResource(R.string.exd_not_found_body)
            )

            else -> state.snapshot?.let { snap ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 24.dp)
                ) {
                    IdentityCard(snap, state, viewModel)
                    ControlCard(state, viewModel)
                    if (state.isLive) LiveCard(snap)
                    SourceCard(snap, onOpenSession)
                    StepsCard(snap)
                    ToolsCard(snap)
                    ApprovalsCard(snap)
                    UsageCostCard(snap)
                    ArtifactsCard(snap, viewModel)
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }

    // ---- Artifact preview dialog ------------------------------------------
    state.preview?.let { preview ->
        AlertDialog(
            onDismissRequest = viewModel::dismissPreview,
            title = { Text(preview.title, modifier = Modifier.testTag("artifact_preview_title")) },
            text = {
                Column {
                    if (preview.text != null) {
                        Text(
                            text = preview.text,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .testTag("artifact_preview_text")
                                .heightIn(min = 160.dp, max = 320.dp)
                                .verticalScroll(rememberScrollState())
                        )
                    } else {
                        Text(
                            text = preview.unavailableReason
                                ?: stringResource(R.string.exd_preview_unavailable),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::dismissPreview) { Text(stringResource(R.string.exd_close)) }
            }
        )
    }
}

/**
 * The defensive no-argument state (an empty/malformed route argument never
 * renders a fabricated execution).
 */
@Composable
fun ExecutionDetailNotFound(modifier: Modifier = Modifier) {
    HonestMessageCard(
        icon = { Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = stringResource(R.string.exd_invalid_id_title),
        body = stringResource(R.string.exd_invalid_id_body)
    )
}

// ---------------------------------------------------------------------------
// Sections
// ---------------------------------------------------------------------------

@Composable
private fun IdentityCard(
    snap: ExecutionInspectionService.ExecutionDetailSnapshot,
    state: ExecutionDetailViewModel.UiState,
    viewModel: ExecutionDetailViewModel
) {
    SectionCard(testTag = "execution_identity_card") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.Bolt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = snap.task.goal.ifBlank { snap.task.rawPrompt },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        KeyValueRow(stringResource(R.string.exd_id_execution), snap.executionId ?: stringResource(R.string.exd_id_unknown_legacy))
        KeyValueRow(stringResource(R.string.exd_id_task), snap.task.id)
        KeyValueRow(stringResource(R.string.exd_state), taskStateLabel(snap.task.lifecycleState))
        KeyValueRow(
            stringResource(R.string.exd_attempt),
            snap.context?.attempt?.toString() ?: stringResource(R.string.exd_attempt_unknown)
        )
        KeyValueRow(stringResource(R.string.exd_started), formatTime(snap.context?.startedAtEpochMs ?: snap.task.createdAtEpochMs))
        if (snap.task.isDegraded) {
            KeyValueRow(stringResource(R.string.exd_degraded), snap.task.degradedReason ?: stringResource(R.string.exd_degraded_reason_missing))
        }
        snap.task.errorMessage?.let { KeyValueRow(stringResource(R.string.exd_error), it) }
        KeyValueRow(
            stringResource(R.string.exd_agent),
            listOfNotNull(snap.agentName, snap.agentRole).joinToString(" · ")
                .ifBlank { stringResource(R.string.value_unknown) }
        )
        KeyValueRow(
            stringResource(R.string.exd_model),
            snap.context?.modelId ?: snap.task.assignedModelId ?: stringResource(R.string.exd_not_registered)
        )
        state.message?.let { message ->
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("execution_detail_message")
                    )
                    TextButton(onClick = viewModel::dismissMessage) { Text(stringResource(R.string.exd_hide)) }
                }
            }
        }
    }
}

@Composable
private fun ControlCard(
    state: ExecutionDetailViewModel.UiState,
    viewModel: ExecutionDetailViewModel
) {
    SectionCard(testTag = "execution_controls_card") {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Button(
                onClick = viewModel::resume,
                enabled = state.canResume,
                modifier = Modifier
                    .weight(1f)
                    .testTag("btn_execution_resume")
            ) {
                if (state.isResuming) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text(stringResource(R.string.exd_resume))
                }
            }
            OutlinedButton(
                onClick = viewModel::cancel,
                enabled = state.canCancel,
                modifier = Modifier
                    .weight(1f)
                    .testTag("btn_execution_cancel")
            ) {
                Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.action_cancel))
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        val hint = when {
            state.isLive -> stringResource(R.string.exd_hint_live)
            state.canResume -> stringResource(R.string.exd_hint_resume)
            state.snapshot != null && !state.canResume ->
                stringResource(R.string.exd_hint_no_resume, taskStateLabel(state.snapshot.task.lifecycleState))
            else -> ""
        }
        if (hint.isNotBlank()) {
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LiveCard(snap: ExecutionInspectionService.ExecutionDetailSnapshot) {
    SectionCard(testTag = "execution_live_card") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.exd_live_now),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        KeyValueRow(stringResource(R.string.exd_live_started), formatTime(snap.liveHandle?.startedAtEpochMs))
        KeyValueRow(stringResource(R.string.exd_workspace), snap.liveHandle?.workspaceId ?: snap.task.workspaceId ?: stringResource(R.string.exd_workspace_unattributed))
    }
}

@Composable
private fun SourceCard(
    snap: ExecutionInspectionService.ExecutionDetailSnapshot,
    onOpenSession: (String) -> Unit
) {
    SectionCard(testTag = "execution_source_card") {
        SectionLabel(stringResource(R.string.exd_source))
        KeyValueRow(stringResource(R.string.exd_workspace), snap.context?.workspaceId ?: snap.task.workspaceId ?: stringResource(R.string.exd_workspace_unknown))
        KeyValueRow(stringResource(R.string.exd_project), snap.projectName ?: stringResource(R.string.exd_project_unattributed))
        snap.sessionTitle?.let { title ->
            KeyValueRow(stringResource(R.string.exd_conversation), title)
            OutlinedButton(
                onClick = { snap.context?.sessionId?.let(onOpenSession) },
                enabled = snap.context?.sessionId != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .testTag("btn_open_source_session")
            ) {
                Text(stringResource(R.string.exd_open_source_session))
            }
        } ?: KeyValueRow(stringResource(R.string.exd_conversation), stringResource(R.string.exd_no_session))
    }
}

@Composable
private fun StepsCard(snap: ExecutionInspectionService.ExecutionDetailSnapshot) {
    SectionCard(testTag = "execution_steps_card") {
        SectionLabel(stringResource(R.string.exd_steps_section))
        if (snap.steps.isEmpty() && snap.trace.isEmpty()) {
            HonestEmpty(stringResource(R.string.exd_steps_empty))
        } else {
            snap.steps.forEach { step ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp)
                        .testTag("execution_step_${step.stepIndex}")
                ) {
                    Text(
                        text = when (step.state) {
                            "COMPLETED" -> "✔"
                            "FAILED" -> "✖"
                            else -> "…"
                        },
                        color = when (step.state) {
                            "COMPLETED" -> MaterialTheme.colorScheme.primary
                            "FAILED" -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        style = MaterialTheme.typography.labelMedium
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.exd_step_label, step.stepIndex + 1, step.actionType),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        step.outputSummary?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            if (snap.trace.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                SectionLabel(stringResource(R.string.exd_trace_section))
                snap.trace.forEach { node ->
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text(
                            text = "${node.actionType} · ${outcomeLabel(node.outcome)}" +
                                (node.durationMs?.let { " · ${it}ms" } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolsCard(snap: ExecutionInspectionService.ExecutionDetailSnapshot) {
    SectionCard(testTag = "execution_tools_card") {
        SectionLabel(stringResource(R.string.exd_tools_section))
        if (snap.toolAudits.isEmpty()) {
            HonestEmpty(stringResource(R.string.exd_tools_empty))
        } else {
            snap.toolAudits.forEach { audit ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp)
                        .testTag("execution_tool_${audit.toolName}")
                ) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = if (audit.outcome == "FAILURE") MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "${audit.toolName} · ${outcomeLabel(audit.outcome)} · ${audit.durationMs}ms",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ApprovalsCard(snap: ExecutionInspectionService.ExecutionDetailSnapshot) {
    SectionCard(testTag = "execution_approvals_card") {
        SectionLabel(stringResource(R.string.exd_approvals_section))
        if (snap.approvals.isEmpty()) {
            HonestEmpty(stringResource(R.string.exd_approvals_empty))
        } else {
            snap.approvals.forEach { approval ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .testTag("execution_approval_${approval.approvalId}")
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // The status GLYPH stays in code (a symbol is not
                        // translatable text); only the label resolves through
                        // resources — the parity contract stays honest.
                        Text(
                            text = if (approval.resolution == "PENDING") {
                                stringResource(R.string.exd_approval_pending)
                            } else {
                                "✔ " + resolutionLabel(approval.resolution)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (approval.resolution == "PENDING") MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = stringResource(R.string.exd_approval_meta, approval.toolName, approval.riskLevel),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = approval.prompt,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun UsageCostCard(snap: ExecutionInspectionService.ExecutionDetailSnapshot) {
    SectionCard(testTag = "execution_usage_cost_card") {
        SectionLabel(stringResource(R.string.exd_usage_section))
        KeyValueRow(
            stringResource(R.string.exd_tokens_consumed),
            stringResource(R.string.exd_tokens_value, "${snap.task.totalTokensConsumed}", "${snap.task.tokenLimit}")
        )
        KeyValueRow(
            stringResource(R.string.exd_duration),
            if (snap.task.durationMs > 0) "${snap.task.durationMs / 1000.0}s" else stringResource(R.string.exd_duration_unknown)
        )
        if (snap.ledger.isEmpty()) {
            HonestEmpty(stringResource(R.string.exd_ledger_empty))
        } else {
            KeyValueRow(stringResource(R.string.exd_ledger_entries), "${snap.ledger.size}")

            // D-FIW-4/10 continuation: the per-currency ACTUAL/ESTIMATED
            // split — currencies NEVER merge into one number, an estimate
            // never wears the "actual" label, UNKNOWN stays counted.
            if (snap.costTotals.isNotEmpty()) {
                snap.costTotals.forEach { totals ->
                    if (totals.actualMicro > 0) {
                        KeyValueRow(
                            stringResource(R.string.exd_cost_actual_currency, totals.currency),
                            formatMicro(totals.actualMicro, totals.currency)
                        )
                    }
                    if (totals.estimatedMicro > 0) {
                        KeyValueRow(
                            stringResource(R.string.exd_cost_estimated_currency, totals.currency),
                            formatMicro(totals.estimatedMicro, totals.currency)
                        )
                    }
                }
                if (snap.costTotals.size > 1) {
                    Text(
                        text = stringResource(R.string.exd_multi_currency_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            } else {
                KeyValueRow(stringResource(R.string.exd_cost_actual), stringResource(R.string.exd_no_actual_cost))
            }
            if (snap.unknownCostEntries > 0) {
                KeyValueRow(
                    stringResource(R.string.exd_unknown_cost),
                    stringResource(R.string.exd_unknown_cost_value, snap.unknownCostEntries)
                )
            }
            snap.ledger.take(5).forEach { entry ->
                Text(
                    text = stringResource(
                        R.string.exd_ledger_row,
                        entry.providerId ?: stringResource(R.string.exd_provider_unknown),
                        entry.modelId ?: stringResource(R.string.exd_model_unknown),
                        "${entry.inputTokens + entry.cachedTokens}",
                        "${entry.outputTokens}",
                        when {
                            entry.costAmountMicro != null && entry.costStatus != "UNKNOWN" ->
                                "${formatMicro(entry.costAmountMicro, entry.currency)} (${entry.costStatus})"
                            else -> stringResource(R.string.exd_cost_unknown_status, entry.costStatus)
                        }
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 1.dp)
                )
            }
        }
    }
}

@Composable
private fun ArtifactsCard(
    snap: ExecutionInspectionService.ExecutionDetailSnapshot,
    viewModel: ExecutionDetailViewModel
) {
    SectionCard(testTag = "execution_artifacts_card") {
        SectionLabel(stringResource(R.string.exd_artifacts_section))
        if (snap.artifacts.isEmpty()) {
            HonestEmpty(stringResource(R.string.exd_artifacts_empty))
        } else {
            snap.artifacts.forEach { artifact ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .testTag("execution_artifact_${artifact.id}")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            Icons.Default.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = artifact.name,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(
                                    R.string.exd_artifact_meta,
                                    artifact.mimeType ?: stringResource(R.string.exd_mime_unregistered),
                                    artifact.sizeBytes,
                                    artifact.currentVersion
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = { viewModel.previewArtifact(artifact.id) },
                            modifier = Modifier.testTag("btn_preview_artifact_${artifact.id}")
                        ) { Text(stringResource(R.string.exd_preview)) }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Shared building blocks
// ---------------------------------------------------------------------------

@Composable
private fun SectionCard(testTag: String, content: @Composable () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .testTag(testTag)
    ) {
        Column(modifier = Modifier.padding(12.dp)) { content() }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Default.History,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(14.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(text = text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    }
    Spacer(modifier = Modifier.height(4.dp))
}

@Composable
private fun KeyValueRow(key: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
        Text(
            text = "$key:",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.38f, fill = false),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.weight(0.62f),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun HonestEmpty(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag("honest_empty")
    )
}

@Composable
private fun HonestMessageCard(
    icon: @Composable () -> Unit,
    title: String,
    body: String
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .testTag("execution_not_found_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            icon()
            Spacer(modifier = Modifier.height(8.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(4.dp))
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------------------------------------------------------------------------
// Label helpers (localized display of the PROTOCOL state codes — the codes
// themselves never change, only their rendered labels follow the effective
// locale; unknown codes render verbatim, the honest passthrough)
// ---------------------------------------------------------------------------

@Composable
private fun taskStateLabel(state: String): String = when (state) {
    "CREATED" -> stringResource(R.string.exd_state_created)
    "READY" -> stringResource(R.string.exd_state_ready)
    "PLANNING" -> stringResource(R.string.exd_state_planning)
    "RUNNING" -> stringResource(R.string.exd_state_running)
    "WAITING" -> stringResource(R.string.exd_state_waiting)
    "BLOCKED" -> stringResource(R.string.exd_state_blocked)
    "REPLANNING" -> stringResource(R.string.exd_state_replanning)
    "COMPLETED" -> stringResource(R.string.exd_state_completed)
    "DEGRADED" -> stringResource(R.string.exd_state_degraded)
    "FAILED" -> stringResource(R.string.exd_state_failed)
    "CANCELLED" -> stringResource(R.string.exd_state_cancelled)
    "TIMED_OUT" -> stringResource(R.string.exd_state_timed_out)
    else -> state
}

@Composable
private fun outcomeLabel(outcome: String): String = when (outcome) {
    "SUCCESS" -> stringResource(R.string.exd_outcome_success)
    "FAILURE", "FAILED" -> stringResource(R.string.exd_outcome_failure)
    "DEGRADED" -> stringResource(R.string.exd_outcome_degraded)
    else -> outcome
}

@Composable
private fun resolutionLabel(resolution: String): String = when (resolution) {
    "APPROVED" -> stringResource(R.string.exd_resolution_approved)
    "DENIED" -> stringResource(R.string.exd_resolution_denied)
    "EXPIRED" -> stringResource(R.string.exd_resolution_expired)
    "PENDING" -> stringResource(R.string.exd_resolution_pending)
    else -> resolution
}

/**
 * TL-05 (Phase 3 §3.5): the display currency seam — the CENTRAL
 * display-locale formatter with the EXPLICIT ISO code (D-FIW-4: no
 * conversion, no mixing), never a local format. Null/unknown never
 * fabricates a zero (the central layer's own contract).
 */
@Composable
private fun formatMicro(micro: Long, currency: String): String =
    displayMicroCurrency(micro, currency)

/**
 * TL-05 (Phase 3 §3.5): the display date-time seam — the CENTRAL
 * display-locale formatter (per-locale date + device 12/24 time). A
 * non-positive epoch reads as UNKNOWN through the central layer's honest
 * placeholder, exactly like the previous local fallback did.
 */
@Composable
private fun formatTime(epochMs: Long?): String =
    displayDateTime(epochMs?.takeIf { it > 0L })
