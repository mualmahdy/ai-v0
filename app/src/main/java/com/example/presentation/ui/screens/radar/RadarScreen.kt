package com.example.presentation.ui.screens.radar

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.core.evolution.EvolutionStage
import com.example.domain.core.radar.RadarCategory
import com.example.presentation.ui.components.EmptyState
import com.example.presentation.ui.components.SectionHeader
import com.example.presentation.ui.components.StatusBadge
import com.example.presentation.viewmodel.RadarViewModel

/**
 * ============================================================================
 * RadarScreen — evolution pipeline + ecosystem feed, now with filters
 * ============================================================================
 *
 * ADR-6 slice 6: composes on the RADAR feature ViewModel (its owner — the
 * radar state left the shared UiState). Refresh with a live spinner
 * (previously missing), stage FILTERING of evolution candidates, category
 * FILTERING of the ecosystem feed, richer candidate cards (target type,
 * security audit + governance gates, proven confidence), the full promotion
 * lifecycle actions, and the feature's own dismissible diagnostic banner
 * (the slice-3/4 knowledge/governance pattern — promotion, audit and
 * approval outcomes render contextually next to the candidates they
 * concern).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun RadarScreen(
    viewModel: RadarViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    var stageFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var categoryFilter by rememberSaveable { mutableStateOf<String?>(null) }

    val filteredCandidates = state.evolutionCandidates.filter {
        stageFilter == null || it.stage.code == stageFilter
    }
    val filteredItems = state.radarItems.filter {
        categoryFilter == null || it.category.code == categoryFilter
    }

    LazyColumn(
        modifier = modifier.testTag("screen_radar_evolution"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            SectionHeader(
                icon = Icons.Default.Radar,
                title = stringResource(R.string.rad_title),
                subtitle = stringResource(R.string.rad_subtitle),
                trailing = {
                    IconButton(
                        onClick = viewModel::refreshRadar,
                        modifier = Modifier.testTag("btn_refresh_radar")
                    ) {
                        if (state.isRadarRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.exd_cd_refresh),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            )
        }

        // ADR-6 slice 6: the feature's own dismissible diagnostic banner
        // (the knowledge/governance pattern) — promotion, audit, approval
        // and retirement outcomes render from the feature's own state.
        state.diagnosticBanner?.let { banner ->
            item {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clickable { viewModel.dismissDiagnosticBanner() }
                        .testTag("radar_diagnostic_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = banner,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // ===================== Candidates =====================
        item {
            SectionHeader(
                icon = Icons.Default.TrendingUp,
                title = stringResource(R.string.rad_candidates_title, filteredCandidates.size, state.evolutionCandidates.size)
            )
        }

        if (state.evolutionCandidates.isNotEmpty()) {
            item {
                StageFilterRow(
                    selected = stageFilter,
                    onSelect = { stageFilter = if (stageFilter == it) null else it }
                )
            }
        }

        if (filteredCandidates.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Default.Radar,
                    title = if (state.evolutionCandidates.isEmpty()) stringResource(R.string.rad_empty_no_candidates)
                    else stringResource(R.string.rad_empty_filtered),
                    hint = stringResource(R.string.rad_empty_hint)
                )
            }
        } else {
            items(filteredCandidates, key = { it.id }) { candidate ->
                // The retire reason rides the callback — resolve it in the
                // composable item scope, NOT inside the onClick lambda.
                val retireReason = stringResource(R.string.rad_retire_reason)
                CandidateCard(
                    candidate = candidate,
                    onAdvance = { next -> viewModel.advanceCandidateStage(candidate.id, next) },
                    onAudit = { passed -> viewModel.recordCandidateSecurityAudit(candidate.id, passed) },
                    onGovernance = { approved -> viewModel.recordCandidateGovernanceApproval(candidate.id, approved) },
                    onMeasure = { viewModel.measureRegisteredCapability(candidate.id) },
                    onRetire = { viewModel.retireRegisteredCapability(candidate.id, retireReason) }
                )
            }
        }

        // ===================== Ecosystem feed =====================
        item {
            SectionHeader(
                icon = Icons.Default.Public,
                title = stringResource(R.string.rad_feed_title, filteredItems.size, state.radarItems.size),
                subtitle = stringResource(R.string.rad_feed_subtitle)
            )
        }

        if (state.radarItems.isNotEmpty()) {
            item {
                CategoryFilterRow(
                    selected = categoryFilter,
                    onSelect = { categoryFilter = if (categoryFilter == it) null else it }
                )
            }
        }

        if (filteredItems.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Default.Public,
                    title = stringResource(R.string.rad_feed_empty),
                    hint = stringResource(R.string.rad_feed_empty_hint)
                )
            }
        } else {
            items(filteredItems, key = { it.id }) { item ->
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
                            StatusBadge(
                                text = radarCategoryLabel(item.category),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = stringResource(R.string.rad_source, item.sourceName),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = item.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3
                        )
                        item.extractedCapability?.let { profile ->
                            Spacer(modifier = Modifier.height(6.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                StatusBadge(
                                    text = stringResource(R.string.rad_compat, (profile.compatibilityScore * 100).toInt()),
                                    tint = if (profile.compatibilityScore > 0.7f)
                                        MaterialTheme.colorScheme.tertiary
                                    else MaterialTheme.colorScheme.secondary
                                )
                                if (profile.isOfflineCompatible) {
                                    StatusBadge(
                                        text = stringResource(R.string.rad_offline_ok),
                                        tint = MaterialTheme.colorScheme.outline
                                    )
                                }
                                if (profile.requiresCloudAuth) {
                                    StatusBadge(
                                        text = stringResource(R.string.rad_requires_cloud_auth),
                                        tint = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}

// ---------------------------------------------------------------------------
// Candidate card with the full lifecycle actions
// ---------------------------------------------------------------------------

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CandidateCard(
    candidate: com.example.domain.core.evolution.EvolutionCandidate,
    onAdvance: (EvolutionStage) -> Unit,
    onAudit: (Boolean) -> Unit,
    onGovernance: (Boolean) -> Unit,
    onMeasure: () -> Unit,
    onRetire: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = candidate.title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.rad_candidate_type_conf, candidate.targetType, (candidate.confidence * 100).toInt()),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusBadge(
                    text = evolutionStageLabel(candidate.stage),
                    tint = stageTint(candidate.stage)
                )
            }

            if (candidate.description.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = candidate.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusBadge(
                    text = if (candidate.securityAuditPassed) stringResource(R.string.rad_audit_passed) else stringResource(R.string.rad_audit_not_passed),
                    tint = if (candidate.securityAuditPassed) MaterialTheme.colorScheme.tertiary
                    else MaterialTheme.colorScheme.outline
                )
                StatusBadge(
                    text = if (candidate.governanceApproved) stringResource(R.string.rad_governance_granted) else stringResource(R.string.rad_governance_pending),
                    tint = if (candidate.governanceApproved) MaterialTheme.colorScheme.tertiary
                    else MaterialTheme.colorScheme.secondary
                )
            }

            // ---- Lifecycle actions by stage ----
            // GAP-19 (Design Closure 2026, ADR-6 step 6): the advance action
            // DERIVES from the domain's EvolutionStageTransitions table (the
            // same table the pipeline's governance gate enforces) — the
            // per-stage forward target is no longer hardcoded here, so the
            // screen and the gate can never drift apart. The special stages
            // (audit pair / governance pair / registered operations / final
            // rejection) keep their explicit multi-action rows.
            Spacer(modifier = Modifier.height(10.dp))
            when (candidate.stage) {
                EvolutionStage.EVALUATED -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onAudit(true) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("btn_audit_${candidate.id}")
                        ) { Text(stringResource(R.string.rad_audit_pass_action), style = MaterialTheme.typography.labelSmall) }
                        OutlinedButton(
                            onClick = { onAudit(false) },
                            modifier = Modifier.weight(1f)
                        ) { Text(stringResource(R.string.rad_audit_fail_action), style = MaterialTheme.typography.labelSmall) }
                    }
                }
                EvolutionStage.APPROVAL_PENDING -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onGovernance(true) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("btn_governance_${candidate.id}")
                        ) { Text(stringResource(R.string.rad_governance_approve), style = MaterialTheme.typography.labelSmall) }
                        OutlinedButton(
                            onClick = { onGovernance(false) },
                            modifier = Modifier.weight(1f)
                        ) { Text(stringResource(R.string.gov_reject), style = MaterialTheme.typography.labelSmall) }
                    }
                }
                EvolutionStage.REGISTERED -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onMeasure,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("btn_measure_${candidate.id}")
                        ) { Text(stringResource(R.string.rad_measure), style = MaterialTheme.typography.labelSmall) }
                        OutlinedButton(
                            onClick = onRetire,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("btn_retire_${candidate.id}")
                        ) { Text(stringResource(R.string.rad_retire), style = MaterialTheme.typography.labelSmall) }
                    }
                }
                EvolutionStage.REJECTED -> {
                    Text(
                        text = stringResource(R.string.rad_rejected_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
                else -> {
                    // Generic forward advance, derived from the domain table.
                    val next = com.example.domain.core.evolution.EvolutionStageTransitions.nextOf(candidate.stage)
                    if (next != null) {
                        LifecycleAction(stringResource(R.string.rad_advance, evolutionStageLabel(next)), Icons.Default.TrendingUp) {
                            onAdvance(next)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LifecycleAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun StageFilterRow(selected: String?, onSelect: (String) -> Unit) {
    LazyRow(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(EvolutionStage.entries) { stage ->
            FilterChip(
                selected = selected == stage.code,
                onClick = { onSelect(stage.code) },
                label = {
                    Text(
                        evolutionStageLabel(stage).substringBefore(" ("),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            )
        }
    }
}

@Composable
private fun CategoryFilterRow(selected: String?, onSelect: (String) -> Unit) {
    LazyRow(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(RadarCategory.entries) { category ->
            FilterChip(
                selected = selected == category.code,
                onClick = { onSelect(category.code) },
                label = {
                    Text(
                        radarCategoryLabel(category),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            )
        }
    }
}

/**
 * The evolution-stage label map — KNOWN stages resolve through the wave-4
 * resources; an UNRECOGNIZED stage passes through the domain displayName
 * honestly (D-16).
 */
@Composable
private fun evolutionStageLabel(stage: EvolutionStage): String = when (stage) {
    EvolutionStage.DISCOVERED -> stringResource(R.string.rad_stage_discovered)
    EvolutionStage.UNDERSTOOD -> stringResource(R.string.rad_stage_understood)
    EvolutionStage.CLASSIFIED -> stringResource(R.string.rad_stage_classified)
    EvolutionStage.EVALUATED -> stringResource(R.string.rad_stage_evaluated)
    EvolutionStage.CANDIDATE -> stringResource(R.string.rad_stage_candidate)
    EvolutionStage.APPROVAL_PENDING -> stringResource(R.string.rad_stage_approval_pending)
    EvolutionStage.INTEGRATED -> stringResource(R.string.rad_stage_integrated)
    EvolutionStage.VERIFIED -> stringResource(R.string.rad_stage_verified)
    EvolutionStage.REGISTERED -> stringResource(R.string.rad_stage_registered)
    EvolutionStage.REJECTED -> stringResource(R.string.rad_stage_rejected)
}

/**
 * The radar-category label map — same D-16 honest-passthrough rule.
 */
@Composable
private fun radarCategoryLabel(category: RadarCategory): String = when (category) {
    RadarCategory.MODEL_RELEASE -> stringResource(R.string.rad_cat_model_release)
    RadarCategory.OPEN_SOURCE_REPO -> stringResource(R.string.rad_cat_open_source)
    RadarCategory.MCP_ECOSYSTEM -> stringResource(R.string.rad_cat_mcp)
    RadarCategory.AGENT_FRAMEWORK -> stringResource(R.string.rad_cat_agent_framework)
    RadarCategory.TOOL_LIBRARY -> stringResource(R.string.rad_cat_tool_library)
    RadarCategory.RESEARCH_PAPER -> stringResource(R.string.rad_cat_research)
    RadarCategory.PROVIDER_UPDATE -> stringResource(R.string.rad_cat_provider_update)
}

@Composable
private fun stageTint(stage: EvolutionStage) = when (stage) {
    EvolutionStage.REGISTERED, EvolutionStage.VERIFIED, EvolutionStage.INTEGRATED ->
        MaterialTheme.colorScheme.tertiary
    EvolutionStage.REJECTED -> MaterialTheme.colorScheme.error
    EvolutionStage.APPROVAL_PENDING, EvolutionStage.EVALUATED -> MaterialTheme.colorScheme.secondary
    else -> MaterialTheme.colorScheme.primary
}
