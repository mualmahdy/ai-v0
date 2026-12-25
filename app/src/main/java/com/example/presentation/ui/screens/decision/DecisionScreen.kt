package com.example.presentation.ui.screens.decision

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.core.decision.DecisionActionType
import com.example.presentation.ui.components.DonutChart
import com.example.presentation.ui.components.EmptyState
import com.example.presentation.ui.components.InfoRow
import com.example.presentation.ui.components.MetricBar
import com.example.presentation.ui.components.SectionHeader
import com.example.presentation.ui.components.StatusBadge
import com.example.presentation.ui.format.displayDecimal
import com.example.presentation.viewmodel.DecisionViewModel

/**
 * ============================================================================
 * DecisionScreen — the CBR-MDP engine cockpit
 * ============================================================================
 *
 * ADR-6 slice 6: composes on the DECISION feature ViewModel (its owner —
 * the decision state left the shared UiState). Real decision-engine
 * surface: the chosen action with confidence donut and rationale, ranked
 * alternatives as metric bars, live simulation spinner (previously
 * missing), case-base statistics, and an honest explainer of how decisions
 * are made (retrieval + Q-learning + governance gates BEFORE the engine).
 */
@Composable
fun DecisionScreen(
    viewModel: DecisionViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()

    LazyColumn(
        modifier = modifier.testTag("screen_decision_intelligence"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            SectionHeader(
                icon = Icons.Default.Psychology,
                title = stringResource(R.string.dec_title),
                subtitle = stringResource(R.string.dec_subtitle)
            )
        }

        // ---- Parameters ----
        item {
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
                    Text(
                        text = stringResource(R.string.dec_state_title),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.dec_complexity, displayDecimal(state.decisionTaskComplexity.toDouble(), 2)),
                        style = MaterialTheme.typography.labelSmall
                    )
                    Slider(
                        value = state.decisionTaskComplexity,
                        onValueChange = viewModel::updateDecisionComplexity,
                        valueRange = 0f..1f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("slider_complexity")
                    )
                    Text(
                        text = stringResource(R.string.dec_uncertainty, displayDecimal(state.decisionUncertainty.toDouble(), 2)),
                        style = MaterialTheme.typography.labelSmall
                    )
                    Slider(
                        value = state.decisionUncertainty,
                        onValueChange = viewModel::updateDecisionUncertainty,
                        valueRange = 0f..1f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("slider_uncertainty")
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Button(
                        onClick = viewModel::simulateDecision,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn_recompute_decision")
                    ) {
                        if (state.isSimulatingDecision) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.dec_running))
                        } else {
                            Icon(Icons.Default.Calculate, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.dec_run))
                        }
                    }
                }
            }
        }

        // ---- Latest decision ----
        state.latestDecision?.let { decision ->
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        val decisionDonut: @Composable () -> Unit = {
                            DonutChart(
                                fraction = decision.confidence,
                                centerValue = "${(decision.confidence * 100).toInt()}%",
                                centerLabel = stringResource(R.string.dec_confidence_label),
                                diameter = 84.dp
                            )
                        }
                        val decisionSummary: @Composable () -> Unit = {
                            Text(
                                text = stringResource(R.string.dec_chosen_action),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = decisionActionLabel(decision.chosenAction.type),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        // Narrow layouts: the confidence donut stacks above the
                        // chosen-action summary.
                        BoxWithConstraints {
                            if (maxWidth < 380.dp) {
                                Column {
                                    decisionDonut()
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Column {
                                        decisionSummary()
                                    }
                                }
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    decisionDonut()
                                    Spacer(modifier = Modifier.width(14.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        decisionSummary()
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = decision.rationale,
                            style = MaterialTheme.typography.bodySmall
                        )
                        InfoRow(
                            label = stringResource(R.string.dec_matched_cases),
                            value = "${decision.matchedHistoricalCasesCount}"
                        )
                        decision.chosenAction.targetId?.let {
                            Spacer(modifier = Modifier.height(4.dp))
                            InfoRow(label = stringResource(R.string.dec_target), value = it, monospace = true)
                        }
                    }
                }
            }

            // ---- Alternatives ----
            if (decision.evaluatedAlternatives.isNotEmpty()) {
                item {
                    SectionHeader(
                        icon = Icons.Default.AutoAwesome,
                        title = stringResource(R.string.dec_alternatives, decision.evaluatedAlternatives.size)
                    )
                }
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            decision.evaluatedAlternatives.take(6).forEach { alt ->
                                MetricBar(
                                    fraction = alt.finalScore.coerceIn(0f, 1f),
                                    label = decisionActionLabel(alt.action.type),
                                    valueText = "Q=${displayDecimal(alt.mdpValue.toDouble(), 2)} • CBR=${displayDecimal(alt.cbrScore.toDouble(), 2)}",
                                    barTint = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                    }
                }
            }
        }

        // ---- Case base ----
        item {
            SectionHeader(
                icon = Icons.Default.Refresh,
                title = stringResource(R.string.dec_casebase_title, state.caseBaseList.size)
            )
        }
        if (state.caseBaseList.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Default.Psychology,
                    title = stringResource(R.string.dec_casebase_empty_title),
                    hint = stringResource(R.string.dec_casebase_empty_hint)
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
                        val avgReward = state.caseBaseList.map { it.outcomeReward }.average()
                        val positives = state.caseBaseList.count { it.outcomeReward > 0 }
                        InfoRow(label = stringResource(R.string.dec_avg_reward), value = displayDecimal(avgReward, 3))
                        InfoRow(label = stringResource(R.string.dec_positive_rewards), value = "$positives / ${state.caseBaseList.size}")
                    }
                }
            }
            items(state.caseBaseList.take(20), key = { it.id }) { case ->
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${case.taskType} → ${decisionActionLabel(case.chosenAction.type)}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(R.string.dec_case_id, case.id.take(8)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusBadge(
                            text = stringResource(R.string.dec_reward, displayDecimal(case.outcomeReward.toDouble(), 2)),
                            tint = if (case.outcomeReward > 0) MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        // ---- Explainer ----
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = stringResource(R.string.dec_explainer_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    InfoRow(
                        label = stringResource(R.string.dec_expl_gates_label),
                        value = stringResource(R.string.dec_expl_gates_value)
                    )
                    InfoRow(
                        label = "2. CBR",
                        value = stringResource(R.string.dec_expl_cbr_value)
                    )
                    InfoRow(
                        label = "3. MDP/Q",
                        value = stringResource(R.string.dec_expl_mdp_value)
                    )
                    InfoRow(
                        label = stringResource(R.string.dec_expl_learning_label),
                        value = stringResource(R.string.dec_expl_learning_value)
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}

/**
 * The decision-action label map — the KNOWN protocol codes resolve through
 * the wave-4 resources (AR/EN); an UNRECOGNIZED code passes through the
 * domain displayName honestly (D-16: unknown values are never masked).
 */
@Composable
private fun decisionActionLabel(type: DecisionActionType): String = when (type) {
    DecisionActionType.SELECT_MODEL -> stringResource(R.string.dec_act_select_model)
    DecisionActionType.SELECT_PROVIDER -> stringResource(R.string.dec_act_select_provider)
    DecisionActionType.SELECT_AGENT -> stringResource(R.string.dec_act_select_agent)
    DecisionActionType.SELECT_TOOL -> stringResource(R.string.dec_act_select_tool)
    DecisionActionType.EXECUTE_TOOL -> stringResource(R.string.dec_act_execute_tool)
    DecisionActionType.EXECUTE_MCP -> stringResource(R.string.dec_act_execute_mcp)
    DecisionActionType.EXECUTE_SKILL -> stringResource(R.string.dec_act_execute_skill)
    DecisionActionType.USE_INTEGRATION -> stringResource(R.string.dec_act_use_integration)
    DecisionActionType.SEARCH -> stringResource(R.string.dec_act_search)
    DecisionActionType.RETRIEVE_MEMORY -> stringResource(R.string.dec_act_retrieve_memory)
    DecisionActionType.RETRIEVE_KNOWLEDGE -> stringResource(R.string.dec_act_retrieve_knowledge)
    DecisionActionType.CREATE_PLAN -> stringResource(R.string.dec_act_create_plan)
    DecisionActionType.EXECUTE_STEP -> stringResource(R.string.dec_act_execute_step)
    DecisionActionType.RETRY -> stringResource(R.string.dec_act_retry)
    DecisionActionType.REPLAN -> stringResource(R.string.dec_act_replan)
    DecisionActionType.DELEGATE -> stringResource(R.string.dec_act_delegate)
    DecisionActionType.ASK_USER -> stringResource(R.string.dec_act_ask_user)
    DecisionActionType.WAIT -> stringResource(R.string.dec_act_wait)
    DecisionActionType.STOP -> stringResource(R.string.dec_act_stop)
    DecisionActionType.COMPLETE -> stringResource(R.string.dec_act_complete)
}
