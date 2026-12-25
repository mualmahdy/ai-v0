package com.example.presentation.ui.screens.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Paid
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.WarningAmber
import com.example.R
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.presentation.ui.components.EmptyState
import com.example.presentation.ui.components.SectionHeader
import com.example.presentation.ui.components.StatusBadge
import com.example.presentation.ui.navigation.WorkspaceRoutes
import com.example.presentation.viewmodel.ActivityViewModel

/**
 * ============================================================================
 * UnifiedActivityFeedScreen — actionable, filterable workspace timeline
 * ============================================================================
 *
 * The feed FILTERS (execution trace / audit events) and audit decisions
 * get semantic badges, with formatted timestamps and testTags.
 * ADR-7 fate (Design Closure 2026): the permanently-EMPTY "proactive
 * suggestions" source was REMOVED — its engine (WorkspaceContextEngine)
 * was deleted with every input path dead, so the filter and its cards
 * showed a fabricated zero forever. The feed is now honest: real trace
 * rows and real audit rows only.
 *
 * ADR-6 slice 7: the screen composes on the ACTIVITY feature ViewModel
 * (its owner — the per-execution trace binding + the workspace-scoped
 * audit window left the MainViewModel with the extraction).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UnifiedActivityFeedScreen(
    viewModel: ActivityViewModel,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val executionTrace by viewModel.activeExecutionTrace.collectAsState()
    val auditEvents by viewModel.recentAuditEvents.collectAsState()
    // D-FIW-8 (continuation round 2): the owning task id of the active
    // execution — the feed's entry point into the unified execution center.
    val activeExecutionTaskId by viewModel.activeExecutionTaskId.collectAsState()
    var filterIndex by rememberSaveable { mutableIntStateOf(0) }

    // TL-05 (Phase 3): the trace-row timestamp goes through the ONE central
    // display-formatting layer (AppDisplayFormatters.formatTimeWithSeconds —
    // displayDate/displayDateTime's own core) so it follows the EFFECTIVE
    // DISPLAY LOCALE (locale digits + the device 12/24 convention) instead
    // of a hard-coded SimpleDateFormat("HH:mm:ss", Locale.ENGLISH).
    // Display formatting ONLY: no persistent identifier consumes this text
    // (the trace rows render from epoch millis — nothing is re-serialized).
    val context = androidx.compose.ui.platform.LocalContext.current
    val displayLocale = com.example.presentation.ui.format.appDisplayLocale()
    val use24Hour = android.text.format.DateFormat.is24HourFormat(context)

    Column(modifier = modifier.testTag("screen_unified_activity")) {
        // ---- Filters ----
        // (D-16) the filter chips resolve ONCE here at composition time and
        // the flow below reads the already-resolved values. (A-1) the
        // LazyRow became a FlowRow — the chips now WRAP onto a second line
        // on narrow widths instead of scrolling off-screen.
        val filters = listOf(
            stringResource(R.string.act_tab_all, executionTrace.size + auditEvents.size),
            stringResource(R.string.act_tab_executions, executionTrace.size),
            stringResource(R.string.act_tab_audit, auditEvents.size)
        )
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            filters.forEachIndexed { index, filter ->
                FilterChip(
                    selected = filterIndex == index,
                    onClick = { filterIndex = index },
                    label = { Text(filter, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("activity_filter_$index")
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (executionTrace.isEmpty() && auditEvents.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Default.NotificationsActive,
                        title = stringResource(R.string.act_empty_title),
                        hint = stringResource(R.string.act_empty_hint),
                        modifier = Modifier.padding(top = 24.dp)
                    )
                }
            }

            // ===================== Execution trace =====================
            if (filterIndex == 0 || filterIndex == 1) {
                if (executionTrace.isNotEmpty()) {
                    item {
                        SectionHeader(
                            icon = Icons.Default.Timeline,
                            title = stringResource(R.string.act_trace_title),
                            subtitle = stringResource(R.string.act_trace_subtitle),
                            // D-FIW-8: the trace section opens the unified
                            // execution center for the execution it shows —
                            // only when the owning task id is REALLY known.
                            trailing = activeExecutionTaskId?.let { taskId ->
                                {
                                    androidx.compose.material3.TextButton(
                                        onClick = {
                                            onNavigate(
                                                com.example.presentation.ui.navigation.WorkspaceRoutes
                                                    .executionDetail(taskId)
                                            )
                                        },
                                        modifier = Modifier.testTag("btn_activity_open_execution_center")
                                    ) {
                                        androidx.compose.material3.Icon(
                                            androidx.compose.material.icons.Icons.Default.Timeline,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        androidx.compose.material3.Text(
                                            stringResource(R.string.act_open_execution_center),
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                            }
                        )
                    }
                    // HOTFIX (Activity crash after the first conversation):
                    // the durable trace rows are NOT unique on
                    // (executionId, stepIndex) — the telemetry bridge records
                    // STARTED and DECISION rows with stepIndex = -1 for the
                    // SAME execution, and a replanned step shares its index
                    // with the step it replaced. Keying the LazyColumn on
                    // that pair threw
                    // "IllegalArgumentException: Key "exec_-1" was already
                    // used" the moment ANY conversation had produced trace
                    // rows — the feed only rendered on a fresh install
                    // (empty list, no keys at all). The entity's row id is
                    // not projected into the domain model yet (strategic
                    // fix), so the key prefixes the POSITION index —
                    // guaranteed unique, identical rendering.
                    itemsIndexed(executionTrace, key = { index, node ->
                        "${index}_${node.executionId}_${node.stepIndex}"
                    }) { _, node ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val (icon, tint) = when (node.outcome) {
                                    "SUCCESS", "COMPLETED" -> Icons.Default.CheckCircle to MaterialTheme.colorScheme.tertiary
                                    "DEGRADED" -> Icons.Default.WarningAmber to MaterialTheme.colorScheme.secondary
                                    "FAILED", "ERROR" -> Icons.Default.ErrorOutline to MaterialTheme.colorScheme.error
                                    else -> Icons.Default.Schedule to MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = stringResource(
                                                R.string.act_trace_step,
                                                node.stepIndex + 1,
                                                node.actionType
                                            ),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.weight(1f, fill = false),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.weight(1f))
                                        node.durationMs?.let {
                                            Text(
                                                text = "${it}ms",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.outline
                                            )
                                        }
                                    }
                                    Text(
                                        text = node.summary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    node.observationSummary?.let {
                                        Text(
                                            text = it,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.outline,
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

            // ===================== Audit events =====================
            if (filterIndex == 0 || filterIndex == 2) {
                if (auditEvents.isNotEmpty()) {
                    item {
                        SectionHeader(
                            icon = Icons.Default.Gavel,
                            title = stringResource(R.string.act_audit_title, auditEvents.size),
                            subtitle = stringResource(R.string.act_audit_subtitle)
                        )
                    }
                    items(auditEvents, key = { it.id }) { event ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.Gavel,
                                    contentDescription = null,
                                    tint = if (event.decision.equals("ALLOW", ignoreCase = true))
                                        MaterialTheme.colorScheme.tertiary
                                    else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = event.action,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.weight(1f, fill = false),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.weight(1f))
                                        StatusBadge(
                                            text = event.decision,
                                            tint = if (event.decision.equals("ALLOW", ignoreCase = true))
                                                MaterialTheme.colorScheme.tertiary
                                            else MaterialTheme.colorScheme.error
                                        )
                                    }
                                    Text(
                                        text = "${event.resourceType}/${event.resourceId}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (event.reason.isNotBlank()) {
                                        Text(
                                            text = event.reason,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.outline,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = (com.example.presentation.ui.format
                                            .AppDisplayFormatters.formatTimeWithSeconds(
                                                event.occurredAtEpochMs, displayLocale, use24Hour
                                            ) ?: "—") +
                                            " • ${event.actor}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}
