package com.example.presentation.ui.screens.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.application.execution.ExecutionInspectionService
import com.example.presentation.viewmodel.ExecutionDetailViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
            }
            Text(
                text = "مركز التنفيذ",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = viewModel::refresh, modifier = Modifier.testTag("btn_execution_detail_refresh")) {
                Icon(Icons.Default.Refresh, contentDescription = "تحديث")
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
                Text("جارٍ تحميل سجل التنفيذ…", style = MaterialTheme.typography.bodyMedium)
            }

            state.notFound -> HonestMessageCard(
                icon = { Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                title = "لم يُعثر على المهمة",
                body = "لا يوجد سجل مهمة بهذا المعرّف — ربما حُذفت أو لم تُنشأ قط."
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
                                .height(320.dp)
                                .verticalScroll(rememberScrollState())
                        )
                    } else {
                        Text(
                            text = preview.unavailableReason ?: "غير متاح.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::dismissPreview) { Text("إغلاق") }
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
        title = "معرّف تنفيذ غير صالح",
        body = "وصلت إلى مركز التنفيذ بلا معرّف مهمة صالح — ارجع واختر مهمة من لوحة المهام."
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
                text = snap.task.goal.ifBlank { snap.task.rawPrompt }.take(120),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        KeyValueRow("معرّف التنفيذ", snap.executionId ?: "غير معروف (سياق قديم)")
        KeyValueRow("معرّف المهمة", snap.task.id)
        KeyValueRow("الحالة", taskStateLabel(snap.task.lifecycleState))
        KeyValueRow(
            "محاولة",
            snap.context?.attempt?.toString() ?: "غير معروفة"
        )
        KeyValueRow("بدأ", formatTime(snap.context?.startedAtEpochMs ?: snap.task.createdAtEpochMs))
        if (snap.task.isDegraded) {
            KeyValueRow("متدهورة", snap.task.degradedReason ?: "سبب غير مسجل")
        }
        snap.task.errorMessage?.let { KeyValueRow("خطأ", it) }
        KeyValueRow(
            "الوكيل",
            listOfNotNull(snap.agentName, snap.agentRole).joinToString(" · ")
                .ifBlank { "غير معروف" }
        )
        KeyValueRow(
            "النموذج",
            snap.context?.modelId ?: snap.task.assignedModelId ?: "غير مسجل"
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
                    TextButton(onClick = viewModel::dismissMessage) { Text("إخفاء") }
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
                    Text("استئناف")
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
                Text("إلغاء")
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        val hint = when {
            state.isLive -> "التنفيذ حي الآن — الإلغاء متاح والاستئناف معطّل حتى توقفه."
            state.canResume -> "الاستئناف يعيد التشغيل من آخر نقطة تحقق محفوظة (محاولة جديدة، بدون إعادة تنفيذ الخطوات المكتملة)."
            state.snapshot != null && !state.canResume ->
                "لا يوجد استئناف لهذه الحالة (${taskStateLabel(state.snapshot.task.lifecycleState)}) — لا إجراء بلا عملية خلفية حقيقية."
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
                text = "التنفيذ حي الآن",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        KeyValueRow("بدأ التشغيل الحي", formatTime(snap.liveHandle?.startedAtEpochMs))
        KeyValueRow("مساحة العمل", snap.liveHandle?.workspaceId ?: snap.task.workspaceId ?: "غير منسوبة")
    }
}

@Composable
private fun SourceCard(
    snap: ExecutionInspectionService.ExecutionDetailSnapshot,
    onOpenSession: (String) -> Unit
) {
    SectionCard(testTag = "execution_source_card") {
        SectionLabel("المصدر")
        KeyValueRow("مساحة العمل", snap.context?.workspaceId ?: snap.task.workspaceId ?: "غير معروفة")
        KeyValueRow("المشروع", snap.projectName ?: "غير منسوب لمشروع")
        snap.sessionTitle?.let { title ->
            KeyValueRow("المحادثة", title)
            OutlinedButton(
                onClick = { snap.context?.sessionId?.let(onOpenSession) },
                enabled = snap.context?.sessionId != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .testTag("btn_open_source_session")
            ) {
                Text("فتح المحادثة المصدر")
            }
        } ?: KeyValueRow("المحادثة", "تنفيذ غير مرتبط بمحادثة")
    }
}

@Composable
private fun StepsCard(snap: ExecutionInspectionService.ExecutionDetailSnapshot) {
    SectionCard(testTag = "execution_steps_card") {
        SectionLabel("مراحل التنفيذ الفعلية")
        if (snap.steps.isEmpty() && snap.trace.isEmpty()) {
            HonestEmpty("لا خطوات مُسجَّلة لهذا التنفيذ.")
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
                            text = "خطوة ${step.stepIndex + 1} · ${step.actionType}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        step.outputSummary?.let {
                            Text(
                                text = it.take(160),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                        }
                    }
                }
            }
            if (snap.trace.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                SectionLabel("سجل التتبّع")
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
        SectionLabel("الأدوات المستخدمة")
        if (snap.toolAudits.isEmpty()) {
            HonestEmpty("لا استدعاءات أدوات مُسجَّلة.")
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
        SectionLabel("الموافقات")
        if (snap.approvals.isEmpty()) {
            HonestEmpty("لا طلبات موافقة على هذا التنفيذ.")
        } else {
            snap.approvals.forEach { approval ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .testTag("execution_approval_${approval.approvalId}")
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (approval.resolution == "PENDING") "⏳ بانتظار موافقة" else "✔ ${resolutionLabel(approval.resolution)}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (approval.resolution == "PENDING") MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "${approval.toolName} · خطورة ${approval.riskLevel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = approval.prompt.take(140),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2
                    )
                }
            }
        }
    }
}

@Composable
private fun UsageCostCard(snap: ExecutionInspectionService.ExecutionDetailSnapshot) {
    SectionCard(testTag = "execution_usage_cost_card") {
        SectionLabel("الاستخدام والتكلفة")
        KeyValueRow("الرموز المستهلكة", "${snap.task.totalTokensConsumed} / حد ${snap.task.tokenLimit}")
        KeyValueRow("مدة التنفيذ", if (snap.task.durationMs > 0) "${snap.task.durationMs / 1000.0}s" else "غير مسجلة")
        if (snap.ledger.isEmpty()) {
            HonestEmpty("لا قيود استخدام/تكلفة مُسجَّلة لهذا التنفيذ.")
        } else {
            KeyValueRow("قيود الدفتر", "${snap.ledger.size}")

            // D-FIW-4/10 continuation: the per-currency ACTUAL/ESTIMATED
            // split — currencies NEVER merge into one number, an estimate
            // never wears the "actual" label, UNKNOWN stays counted.
            if (snap.costTotals.isNotEmpty()) {
                snap.costTotals.forEach { totals ->
                    if (totals.actualMicro > 0) {
                        KeyValueRow(
                            "التكلفة الفعلية (${totals.currency})",
                            formatMicro(totals.actualMicro, totals.currency)
                        )
                    }
                    if (totals.estimatedMicro > 0) {
                        KeyValueRow(
                            "التكلفة التقديرية (${totals.currency})",
                            formatMicro(totals.estimatedMicro, totals.currency)
                        )
                    }
                }
                if (snap.costTotals.size > 1) {
                    Text(
                        text = "عملات متعددة — كل عملة معروضة بمجموعها المستقل، دون دمج.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            } else {
                KeyValueRow("التكلفة الفعلية", "لا قيد بتكلفة فعلية معروفة")
            }
            if (snap.unknownCostEntries > 0) {
                KeyValueRow(
                    "تكلفة غير معروفة",
                    "${snap.unknownCostEntries} قيداً — غير محسوبة لأنها غير مسجلة فعلياً"
                )
            }
            snap.ledger.take(5).forEach { entry ->
                Text(
                    text = "${entry.providerId ?: "مزوّد غير معروف"} · ${entry.modelId ?: "نموذج غير معروف"} · " +
                        "${entry.inputTokens + entry.cachedTokens} في / ${entry.outputTokens} خارج · " +
                        when {
                            entry.costAmountMicro != null && entry.costStatus != "UNKNOWN" ->
                                "${formatMicro(entry.costAmountMicro, entry.currency)} (${entry.costStatus})"
                            else -> "تكلفة غير معروفة (${entry.costStatus})"
                        },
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
        SectionLabel("الملفات والمخرجات الناتجة")
        if (snap.artifacts.isEmpty()) {
            HonestEmpty("لا مخرجات ناتجة مسجلة لهذا التنفيذ.")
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
                                maxLines = 1
                            )
                            Text(
                                text = "${artifact.mimeType ?: "نوع غير مسجل"} · ${artifact.sizeBytes} بايت · إصدار ${artifact.currentVersion}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = { viewModel.previewArtifact(artifact.id) },
                            modifier = Modifier.testTag("btn_preview_artifact_${artifact.id}")
                        ) { Text("معاينة") }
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
            modifier = Modifier.width(110.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.weight(1f)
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
// Label helpers (Arabic, honest per state)
// ---------------------------------------------------------------------------

private fun taskStateLabel(state: String): String = when (state) {
    "CREATED" -> "أُنشئت"
    "READY" -> "جاهزة"
    "PLANNING" -> "تخطيط"
    "RUNNING" -> "قيد التنفيذ"
    "WAITING" -> "بانتظار مدخل"
    "BLOCKED" -> "محجوبة"
    "REPLANNING" -> "إعادة تخطيط"
    "COMPLETED" -> "مكتملة"
    "DEGRADED" -> "متدهورة"
    "FAILED" -> "فاشلة"
    "CANCELLED" -> "ملغاة"
    "TIMED_OUT" -> "منتهية المهلة"
    else -> state
}

private fun outcomeLabel(outcome: String): String = when (outcome) {
    "SUCCESS" -> "نجحت"
    "FAILURE", "FAILED" -> "فشلت"
    "DEGRADED" -> "متدهورة"
    else -> outcome
}

private fun resolutionLabel(resolution: String): String = when (resolution) {
    "APPROVED" -> "مُوافق عليها"
    "DENIED" -> "مرفوضة"
    "EXPIRED" -> "منتهية الصلاحية"
    "PENDING" -> "بانتظار قرار"
    else -> resolution
}

private fun formatMicro(micro: Long, currency: String): String {
    val whole = micro / 1_000_000
    val frac = (micro % 1_000_000) / 10_000
    return "$whole.${frac.toString().padStart(2, '0')} $currency"
}

private fun formatTime(epochMs: Long?): String {
    if (epochMs == null || epochMs <= 0L) return "غير معروف"
    return runCatching {
        SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(Date(epochMs))
    }.getOrDefault("غير معروف")
}
