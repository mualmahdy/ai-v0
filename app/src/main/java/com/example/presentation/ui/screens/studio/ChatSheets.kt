package com.example.presentation.ui.screens.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RateReview
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.application.agent.CanonicalAgentCatalog
import com.example.domain.core.agent.AgentDefinition
import com.example.domain.core.agent.AgentRole
import com.example.domain.core.capability.CapabilityType
import com.example.domain.core.network.NetworkPolicy
import com.example.domain.core.resource.ResourceRecord
import com.example.domain.core.session.ChatMode
import com.example.domain.core.task.AutonomyPolicy
import com.example.presentation.ui.components.TokenBudgetGauge

/**
 * ============================================================================
 * ChatSheets — the SECONDARY conversation surfaces (Chat Workspace Task 1
 * §6/§7/§8)
 * ============================================================================
 *
 * Everything that used to sit in cards ABOVE the transcript now lives behind
 * the header's two compact chips:
 *  - [ChatSettingsSheet]: the decision-engine inputs (network policy,
 *    autonomy policy — kept as SEPARATE scopes) + the live token budget +
 *    the honest session actions (new session / reset view);
 *  - [ChatContextSheet]: the conversation context (mode, exact model,
 *    agent catalog with builder/delete).
 */

/**
 * §6: the advanced-controls sheet. The scopes stay separate: the NETWORK
 * policy is a session execution input; the AUTONOMY policy is the workspace
 * governance contract — one sheet, two clearly-labelled controls, never
 * merged into a single "policy" impression.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatSettingsSheet(
    networkPolicy: NetworkPolicy,
    autonomyPolicy: AutonomyPolicy,
    consumedTokens: Int,
    remainingBudget: Int,
    totalSession: Int,
    onNetworkPolicy: (NetworkPolicy) -> Unit,
    onAutonomyPolicy: (AutonomyPolicy) -> Unit,
    onNewSession: () -> Unit,
    onResetView: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
                .testTag("chat_settings_sheet")
        ) {
            Text(
                text = androidx.compose.ui.res.stringResource(com.example.R.string.studio_advanced_controls),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = androidx.compose.ui.res.stringResource(com.example.R.string.studio_advanced_controls_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))

            PolicyDropdown(
                icon = Icons.Default.Dns,
                label = stringResource(R.string.chat_sheets_network_policy),
                options = NetworkPolicy.entries.map { it.displayName to it },
                selected = networkPolicy,
                onSelect = onNetworkPolicy,
                modifier = Modifier.fillMaxWidth(),
                tag = "policy_network"
            )
            Spacer(modifier = Modifier.height(8.dp))
            PolicyDropdown(
                icon = Icons.Default.Security,
                label = stringResource(R.string.chat_sheets_autonomy_policy),
                options = AutonomyPolicy.entries.map { it.displayName to it },
                selected = autonomyPolicy,
                onSelect = onAutonomyPolicy,
                modifier = Modifier.fillMaxWidth(),
                tag = "policy_autonomy"
            )
            Spacer(modifier = Modifier.height(12.dp))

            TokenBudgetGauge(
                consumedTokens = consumedTokens,
                remainingBudget = remainingBudget,
                totalSession = totalSession
            )
            Spacer(modifier = Modifier.height(12.dp))

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = stringResource(R.string.chat_sheets_session_actions),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))

            // NEW SESSION: creates a real durable session immediately.
            OutlinedButton(
                onClick = onNewSession,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("btn_sheet_new_session")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.chat_sheets_new_session))
            }
            Spacer(modifier = Modifier.height(6.dp))

            // RESET VIEW (§8): the honest label — clears THIS view only; the
            // durable history stays intact in the session browser.
            OutlinedButton(
                onClick = onResetView,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("btn_sheet_reset_view")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.chat_sheets_reset_view))
            }
            Text(
                text = stringResource(R.string.chat_sheets_reset_view_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * §7: the conversation-context sheet — the mode (Quick Chat / Agent), the
 * EXACT model binding (Quick Chat), or the canonical agent catalog
 * (Agent mode, with the durable builder + delete). One surface, one
 * selection concept; nothing duplicated on the main screen.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChatContextSheet(
    chatMode: ChatMode,
    onModeChange: (ChatMode) -> Unit,
    llmResources: List<ResourceRecord>,
    selectedModelResourceId: String?,
    selectedModelDisplayName: String?,
    onSelectModel: (String?, String?) -> Unit,
    /**
     * D-FIW-10 (continuation round 2) — the per-resource HONEST economics
     * cards (keyed by resourceId) from [ModelEconomicsProjectionService]
     * via the providers feature VM. Empty map = the projection authority
     * is absent in this build — the rows say so honestly, never fabricate.
     */
    economicsCards: Map<String, com.example.application.budget.ModelEconomicsProjectionService.ModelEconomicsCard> = emptyMap(),
    agents: List<AgentDefinition>,
    activeAgentId: String?,
    onSelectAgent: (AgentDefinition) -> Unit,
    onDeleteAgentRequest: (String) -> Unit,
    onBuildAgent: () -> Unit,
    /**
     * D-FIW-9 (continuation round 2): opens the agent editor (the SAME
     * builder dialog, prefilled with the existing definition) for one
     * NON-CANONICAL agent — canonical platform agents are refused by the
     * VM (and honestly hidden here: they are centrally unified).
     */
    onEditAgent: (AgentDefinition) -> Unit = {},
    /**
     * PHASE 6 (§7.2 — Studio→Budget): the model rows' «تفاصيل التكلفة»
     * action. Opens the Budget Providers section focused on the SAME typed
     * identity — it never changes the session's model pin.
     */
    onOpenCostDetails: (ResourceRecord) -> Unit = {},
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
                .testTag("chat_context_sheet")
        ) {
            Text(
                text = stringResource(R.string.chat_sheets_context_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(10.dp))

            // ---- Mode (a semantic session boundary — §8) ----
            // F-12 (responsive): the mode chips flow — two chips never fight
            // for one line at sheet width.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = chatMode == ChatMode.QUICK_CHAT,
                    onClick = { onModeChange(ChatMode.QUICK_CHAT) },
                    label = { Text(stringResource(R.string.chat_sheets_mode_quick_chat), style = MaterialTheme.typography.labelSmall) },
                    leadingIcon = {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(14.dp))
                    }
                )
                FilterChip(
                    selected = chatMode == ChatMode.AGENT,
                    onClick = { onModeChange(ChatMode.AGENT) },
                    label = { Text(stringResource(R.string.chat_sheets_mode_agent), style = MaterialTheme.typography.labelSmall) },
                    leadingIcon = {
                        Icon(Icons.Default.Psychology, contentDescription = null, modifier = Modifier.size(14.dp))
                    }
                )
            }
            Text(
                text = stringResource(R.string.chat_sheets_mode_switch_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(12.dp))

            when (chatMode) {
                ChatMode.QUICK_CHAT -> {
                    Text(
                        text = stringResource(R.string.chat_sheets_bound_model_title),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(R.string.chat_sheets_bound_model_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    ModelPickerList(
                        resources = llmResources,
                        selectedResourceId = selectedModelResourceId,
                        selectedDisplayName = selectedModelDisplayName,
                        onSelect = onSelectModel,
                        economicsCards = economicsCards,
                        onOpenCostDetails = onOpenCostDetails
                    )
                }

                ChatMode.AGENT -> {
                    AgentCatalogSection(
                        agents = agents,
                        activeAgentId = activeAgentId,
                        onSelect = onSelectAgent,
                        onDeleteRequest = onDeleteAgentRequest,
                        onBuildAgent = onBuildAgent,
                        onEditRequest = onEditAgent
                    )
                }
            }
        }
    }
}

/**
 * The exact-model list (§7): Auto (the decision layer) + every
 * ENABLED/ACTIVE LLM resource, with the current binding visibly marked.
 * D-FIW-10 (continuation round 2): each row renders its REAL economics
 * card — the resolved price (precedence MODEL > SERVICE > PROVIDER), the
 * active entitlements, the discovered context window and the CONFIGURED
 * rate limits — instead of round 1's hardcoded «غير مسجل» line.
 */
@Composable
private fun ModelPickerList(
    resources: List<ResourceRecord>,
    selectedResourceId: String?,
    selectedDisplayName: String?,
    onSelect: (String?, String?) -> Unit,
    economicsCards: Map<String, com.example.application.budget.ModelEconomicsProjectionService.ModelEconomicsCard> = emptyMap(),
    onOpenCostDetails: (ResourceRecord) -> Unit = {}
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    ) {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            ModelPickerRowItem(
                title = stringResource(R.string.chat_sheets_model_auto),
                subtitle = stringResource(R.string.chat_sheets_model_auto_sub),
                selected = selectedResourceId == null,
                onClick = { onSelect(null, null) },
                tag = "model_option_auto"
            )
            resources.forEach { record ->
                val label = record.metadata["displayName"]
                    ?: record.metadata["offeringId"]
                    ?: record.resourceId.value
                val card = economicsCards[record.resourceId.value]
                ModelPickerRowItem(
                    title = label,
                    subtitle = modelEconomicsSubline(record, card),
                    selected = record.resourceId.value == selectedResourceId,
                    onClick = { onSelect(record.resourceId.value, label) },
                    tag = "model_option_${record.resourceId.value}",
                    // PHASE 6 (§7.2): the typed cost-details bridge — a row
                    // action, never a selection change.
                    onOpenCostDetails = { onOpenCostDetails(record) }
                )
            }
        }
    }
    if (selectedDisplayName != null && resources.none { it.resourceId.value == selectedResourceId }) {
        // The pinned model is no longer materialized — say so honestly
        // instead of silently showing "Auto".
        Text(
            text = stringResource(R.string.chat_sheets_pinned_model_unavailable, selectedDisplayName),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

/**
 * The honest economics subline of one model row (the card's REAL lines when
 * the projection is wired; the explicit absent-authority note when it is
 * not — never a fabricated price).
 */
@Composable
private fun modelEconomicsSubline(
    record: ResourceRecord,
    card: com.example.application.budget.ModelEconomicsProjectionService.ModelEconomicsCard?
): String = buildString {
    // PHASE 6 (P6-R08 — D-16): the card is TYPED; every line is composed HERE
    // from localized resources — the service ships values and codes only.
    append(if (record.isLocal) stringResource(R.string.chat_sheets_econ_local) else stringResource(R.string.chat_sheets_econ_cloud))
    append(" • ")
    append(record.providerId)
    record.metadata["offeringId"]?.let { offering ->
        append(stringResource(R.string.chat_sheets_econ_offering))
        append(offering)
    }
    append('\n')
    if (card == null) {
        append(stringResource(R.string.chat_sheets_econ_card_unavailable))
        return@buildString
    }
    // The price dimension (typed values + currency + provenance).
    val price = card.price
    when {
        price.resolution == null ->
            append(stringResource(R.string.chat_sheets_econ_price_authority_absent))
        card.pricingResolved -> {
            val input = price.inputPriceMicroPerMillion
            val output = price.outputPriceMicroPerMillion
            val cached = price.cachedInputPriceMicroPerMillion
            val currency = price.currency ?: "USD"
            append(
                stringResource(
                    R.string.chat_sheets_econ_price_known,
                    price.matchedScope?.name ?: "-",
                    com.example.presentation.ui.format.displayMicroCurrency(input, currency),
                    com.example.presentation.ui.format.displayMicroCurrency(output, currency),
                    currency
                )
            )
            if (cached != null) {
                append(" • ")
                append(stringResource(R.string.chat_sheets_econ_price_cached_known, cached.toString()))
            }
        }
        else ->
            append(stringResource(R.string.chat_sheets_econ_price_unknown))
    }
    if (card.contextWindowTokens != null) {
        append(stringResource(R.string.chat_sheets_econ_context_window))
        append(card.contextWindowTokens)
    }
    if (card.rpmLimit != null || card.tpmLimit != null) {
        append('\n')
        append(stringResource(R.string.chat_sheets_econ_rate_limits, card.rpmLimit ?: "-", card.tpmLimit ?: "-"))
    }
    card.entitlements.take(2).forEach { entitlement ->
        append('\n')
        append(
            stringResource(
                R.string.chat_sheets_econ_entitlement_line,
                entitlement.entitlementType,
                entitlement.remainingLabel
            )
        )
    }
}

@Composable
private fun ModelPickerRowItem(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String,
    onOpenCostDetails: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Default.Dns,
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (selected) {
            Icon(
                Icons.Default.PlayArrow,
                contentDescription = stringResource(R.string.chat_sheets_current_model_cd),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
        }
        if (onOpenCostDetails != null) {
            // PHASE 6 (§7.2 — Studio→Budget): the row's typed cost-details
            // bridge — 48dp target, announced, never selects the model.
            IconButton(
                onClick = onOpenCostDetails,
                modifier = Modifier.testTag("${tag}_cost_details")
            ) {
                Icon(
                    Icons.Default.Savings,
                    contentDescription = stringResource(R.string.chat_sheets_cost_details_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/** The agent catalog section (AGENT mode): chips + builder + delete. */
@Composable
private fun AgentCatalogSection(
    agents: List<AgentDefinition>,
    activeAgentId: String?,
    onSelect: (AgentDefinition) -> Unit,
    onDeleteRequest: (String) -> Unit,
    onBuildAgent: () -> Unit,
    onEditRequest: (AgentDefinition) -> Unit = {}
) {
    val canonicalIds = remember {
        CanonicalAgentCatalog.defaults.map { it.identity.id.value }.toSet()
    }
    val active = agents.firstOrNull { it.identity.id.value == activeAgentId }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.chat_sheets_agent_catalog_count, agents.size),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onBuildAgent, modifier = Modifier.testTag("btn_open_agent_builder")) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(stringResource(R.string.chat_sheets_build_agent))
        }
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(agents, key = { it.identity.id.value }) { agent ->
            AgentChip(
                agent = agent,
                isSelected = agent.identity.id.value == activeAgentId,
                isDeletable = agent.identity.id.value !in canonicalIds,
                onSelect = { onSelect(agent) },
                onDelete = { onDeleteRequest(agent.identity.id.value) },
                // D-FIW-9: user agents are EDITABLE in place (the canonical
                // platform agents are centrally unified — edit refused).
                isEditable = agent.identity.id.value !in canonicalIds,
                onEdit = { onEditRequest(agent) }
            )
        }
    }

    // The ONE active-agent summary (no duplication above the transcript).
    active?.let { agent ->
        Spacer(modifier = Modifier.height(10.dp))
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        roleIcon(agent.identity.role),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    // F-07 (responsive): the agent name is the flexible one —
                    // the trailing token-ceiling label is reserved first.
                    Text(
                        text = "${agent.identity.name} — ${agent.identity.role.displayName}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = stringResource(R.string.chat_sheets_token_ceiling, agent.budget.maxTokens),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (agent.identity.description.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = agent.identity.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3
                    )
                }
            }
        }
    }
}

internal fun roleIcon(role: AgentRole): ImageVector = when (role) {
    AgentRole.PLANNER -> Icons.Default.AccountTree
    AgentRole.CODER -> Icons.Default.Code
    AgentRole.REVIEWER -> Icons.Default.RateReview
    AgentRole.SECURITY_GUARD -> Icons.Default.Security
    AgentRole.RESEARCHER -> Icons.Default.TravelExplore
    AgentRole.EXECUTOR -> Icons.Default.PlayArrow
    AgentRole.GENERAL_ASSISTANT -> Icons.Default.Psychology
}

@Composable
private fun AgentChip(
    agent: AgentDefinition,
    isSelected: Boolean,
    isDeletable: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
    isEditable: Boolean = false,
    onEdit: () -> Unit = {}
) {
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .then(
                if (isSelected) Modifier.border(
                    width = 1.5.dp,
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(14.dp)
                ) else Modifier
            )
            .clickable(onClick = onSelect)
            .testTag("agent_chip_${agent.identity.id.value}"),
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = if (isDeletable) 4.dp else 10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .background(
                        color = if (isSelected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    roleIcon(agent.identity.role),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.size(15.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            // F-11 (responsive): the chip's text column is capped so a long
            // agent name/role ellipsizes inside the chip instead of forcing
            // the chip wider than the available row.
            Column(modifier = Modifier.widthIn(max = 200.dp)) {
                Text(
                    text = agent.identity.name,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isSelected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = agent.identity.role.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isEditable) {
                // F-11 (touch target): default IconButton size — the 26dp
                // override killed the 48dp minimum touch target.
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.testTag("btn_edit_agent_${agent.identity.id.value}")
                ) {
                    Icon(
                        Icons.Default.Edit,
                        contentDescription = stringResource(R.string.chat_sheets_edit_agent_cd),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            if (isDeletable) {
                // F-11 (touch target): default IconButton size — the 26dp
                // override killed the 48dp minimum touch target.
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("btn_delete_agent_${agent.identity.id.value}")
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = stringResource(R.string.chat_sheets_delete_agent_cd),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

/** A labelled policy dropdown (one scope per control — never merged). */
@Composable
private fun <T : Enum<T>> PolicyDropdown(
    icon: ImageVector,
    label: String,
    options: List<Pair<String, T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    tag: String
) {
    var open by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { open = true }
            .testTag(tag),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = options.firstOrNull { it.second == selected }?.first ?: "",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    // F-10 (responsive): the selected value ellipsizes inside
                    // the dropdown row instead of pushing the arrow out.
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                Icons.Default.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(16.dp)
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (name, value) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            name,
                            fontWeight = if (value == selected) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    onClick = {
                        onSelect(value)
                        open = false
                    }
                )
            }
        }
    }
}

/**
 * The durable agent builder dialog (carried over from the old Studio surface
 * — §23 audit 2026: the user authors the execution contract).
 */
@Composable
fun AgentBuilderDialog(
    onConfirm: (String, AgentRole, String, String, Set<CapabilityType>) -> Unit,
    onDismiss: () -> Unit,
    /**
     * D-FIW-9 (continuation round 2): when non-null the dialog is the
     * EDITOR — every field prefilled from the EXISTING definition and the
     * confirm button routes to [onUpdateAgent] (AgentsViewModel.updateAgent:
     * the version-raising full-fidelity save). Canonical platform agents
     * are refused by the VM — they never reach the editor here.
     */
    editTarget: AgentDefinition? = null,
    onUpdateAgent: (String, String, AgentRole, String, String, Set<CapabilityType>) -> Unit = { _, _, _, _, _, _ -> }
) {
    val target = editTarget
    var name by rememberSaveable(target?.identity?.id?.value) {
        mutableStateOf(target?.identity?.name ?: "")
    }
    var role by rememberSaveable(target?.identity?.id?.value) {
        mutableStateOf(target?.identity?.role ?: AgentRole.GENERAL_ASSISTANT)
    }
    var description by rememberSaveable(target?.identity?.id?.value) {
        mutableStateOf(target?.identity?.description ?: "")
    }
    var systemPrompt by rememberSaveable(target?.identity?.id?.value) {
        mutableStateOf(target?.identity?.systemPrompt ?: "")
    }
    // §23 (audit 2026 — Agent Builder = Execution Contract Builder): the
    // user authors the capability contract. LLM generation + streaming are
    // pre-selected sensible defaults; the rest are explicit opt-ins. In
    // EDIT mode the contract starts from the agent's CURRENT capabilities.
    var selectedCapabilities by rememberSaveable(target?.identity?.id?.value) {
        mutableStateOf<Set<String>>(
            target?.allowedCapabilities?.mapTo(mutableSetOf()) { it.name }
                ?: setOf(CapabilityType.LLM_GENERATION.name, CapabilityType.STREAMING.name)
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (target != null) {
                    stringResource(R.string.chat_sheets_edit_agent_title, target.identity.name)
                } else {
                    stringResource(R.string.chat_sheets_build_agent_title)
                },
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.chat_sheets_agent_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("agent_builder_name")
                )
                Text(
                    text = stringResource(R.string.chat_sheets_agent_role_label),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRoleChips(selected = role, onSelect = { role = it })
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.chat_sheets_agent_description_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = systemPrompt,
                    onValueChange = { systemPrompt = it },
                    label = { Text(stringResource(R.string.chat_sheets_agent_prompt_label)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 96.dp)
                        .testTag("agent_builder_prompt"),
                    placeholder = { Text(role.defaultSystemPrompt) }
                )
                Text(
                    text = stringResource(R.string.chat_sheets_capability_contract_title),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.chat_sheets_capability_contract_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowCapabilityChips(
                    selected = selectedCapabilities,
                    onToggle = { capName ->
                        selectedCapabilities = if (capName in selectedCapabilities) {
                            selectedCapabilities - capName
                        } else {
                            selectedCapabilities + capName
                        }
                    }
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val capabilities = selectedCapabilities
                        .mapNotNull { capName -> runCatching { CapabilityType.valueOf(capName) }.getOrNull() }
                        .toSet()
                    if (target != null) {
                        // D-FIW-9: the EDIT path — AgentsViewModel.updateAgent
                        // (the version-raising full-fidelity save). A failure
                        // keeps the dialog open with the fields intact — the
                        // user never loses their edit.
                        onUpdateAgent(
                            target.identity.id.value,
                            name.trim(),
                            role,
                            description.trim(),
                            systemPrompt.trim(),
                            capabilities
                        )
                    } else {
                        onConfirm(name.trim(), role, description.trim(), systemPrompt.trim(), capabilities)
                    }
                },
                enabled = name.isNotBlank() && selectedCapabilities.isNotEmpty()
            ) {
                Text(
                    if (target != null) stringResource(R.string.chat_sheets_save_changes) else stringResource(R.string.chat_sheets_create_activate),
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.chat_sheets_cancel)) } }
    )
}

/** §23 (audit 2026 — Agent Builder capabilities): multi-select chips. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowCapabilityChips(
    selected: Set<String>,
    onToggle: (String) -> Unit
) {
    val buildable = listOf(
        CapabilityType.LLM_GENERATION,
        CapabilityType.STREAMING,
        CapabilityType.SEARCH,
        CapabilityType.TOOL_EXECUTION,
        CapabilityType.FILE_STORAGE,
        CapabilityType.FILE_READ,
        CapabilityType.FILE_WRITE,
        CapabilityType.MEMORY_RETRIEVAL,
        CapabilityType.MCP_INVOCATION,
        CapabilityType.AGENT_DELEGATION,
        CapabilityType.CODE_ANALYSIS,
        CapabilityType.CODE_ENGINEERING,
        CapabilityType.SECURITY_AUDIT
    )
    // F-08 (responsive): ONE flowing row-set — chips wrap by real width
    // instead of a fixed chunked(3) grid that clips in narrow sheets.
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        buildable.forEach { cap ->
            FilterChip(
                selected = cap.name in selected,
                onClick = { onToggle(cap.name) },
                label = {
                    Text(
                        cap.displayName.substringBefore(" ("),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRoleChips(selected: AgentRole, onSelect: (AgentRole) -> Unit) {
    // F-08 (responsive): ONE flowing row-set — chips wrap by real width
    // instead of a fixed chunked(2) grid that clips in narrow sheets.
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AgentRole.entries.forEach { r ->
            FilterChip(
                selected = r == selected,
                onClick = { onSelect(r) },
                label = {
                    Text(
                        r.displayName.substringBefore(" ("),
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                leadingIcon = {
                    Icon(
                        roleIcon(r),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                }
            )
        }
    }
}
