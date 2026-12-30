package com.example.presentation.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Api
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.application.provider.ProviderPreset
import com.example.application.provider.PROVIDER_PRESETS
import com.example.domain.core.provider.HealthStatus
import com.example.domain.core.resource.ResourceLifecycleState
import com.example.presentation.state.UiText
import com.example.presentation.ui.format.uiString
import com.example.presentation.viewmodel.ProvidersViewModel

/**
 * ============================================================================
 * ProviderServiceManagerScreen — smart-workspace control room
 * ============================================================================
 *
 * Complete rebuild (user feedback: "add/edit providers existed but I could
 * never add a provider I can actually use"):
 *
 *   1. Status dashboard — providers / active resources / health at a glance.
 *   2. "Connect Provider" wizard — one guided flow that ends with a USABLE
 *      enabled resource (provider→service→config+key→offering→materialize→
 *      validate→enable) instead of a dead provider row.
 *   3. Action labels in clear Arabic + honest state badges (lifecycle &
 *      health color-coded), no pipeline jargon.
 */
/**
 * ADR-6 slice 5 (Design Closure 2026 UI-redesign track): the screen
 * composes on the PROVIDERS feature ViewModel — its owner. The state and
 * every mutation (test/discovery/lifecycle/wizard/credential) live in
 * ProvidersViewModel's own ProvidersUiState; nothing provider-related
 * flows through the shared MainViewModel anymore.
 */
@Composable
fun ProviderServiceManagerScreen(
    viewModel: ProvidersViewModel,
    /**
     * PHASE 6 (§7.2 — P6-LINK): the Budget→Providers direction — the typed
     * resource identity (a resource id OR a provider id) whose card the
     * bridge pointed at. The screen scrolls to it and highlights it; a
     * focus that matches nothing stays a real miss (honest empty state,
     * never auto-created content).
     */
    focusResourceId: String? = null,
    /** PHASE 6 (§7.2): the Providers→Budget direction (the resource card's economics action). */
    onNavigate: (String) -> Unit = {}
) {
    val state by viewModel.state.collectAsState()
    val enabledResources = state.materializedResources.count {
        it.lifecycleState == ResourceLifecycleState.ENABLED
    }
    val healthyCount = state.materializedResources.count {
        it.healthStatus == HealthStatus.HEALTHY
    }
    val downCount = state.materializedResources.count {
        it.healthStatus == HealthStatus.UNAVAILABLE
    }
    // FUNCTIONAL CLOSURE (§5): the operational truth of "an LLM is usable":
    // lifecycle ENABLED **or** ACTIVE (checking only ENABLED missed resources
    // the runtime promoted to ACTIVE) AND health not UNAVAILABLE.
    val hasActiveLlm = state.materializedResources.any {
        it.resourceType == com.example.domain.core.resource.ResourceType.LLM &&
            (it.lifecycleState == ResourceLifecycleState.ENABLED ||
                it.lifecycleState == ResourceLifecycleState.ACTIVE) &&
            it.healthStatus != HealthStatus.UNAVAILABLE
    }

    // PHASE 6 (§7.2): the BRIDGE FOCUS — the typed identity the Budget
    // Providers section pointed at. Matching resources render as a PINNED
    // FOCUSED block at the list's top (highlighted; no fragile index math);
    // a focus that matches nothing shows the honest miss note (never
    // auto-created content).
    val focusedResources = focusResourceId?.let { focus ->
        state.materializedResources.filter { it.resourceId.value == focus }
    } ?: emptyList()
    val providerFocusedResources = if (focusedResources.isEmpty() && focusResourceId != null) {
        state.materializedResources.filter { it.providerId == focusResourceId }
    } else emptyList()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("providers_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ---------- PHASE 6: the bridge focus (pinned, honest) ----------
        if (focusedResources.isNotEmpty() || providerFocusedResources.isNotEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("providers_focus_banner")
                ) {
                    Text(
                        text = stringResource(
                            com.example.R.string.prov_focus_banner,
                            focusResourceId ?: ""
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            (focusedResources.ifEmpty { providerFocusedResources }).forEach { record ->
                item(key = "focused_${'$'}{record.resourceId.value}") {
                    androidx.compose.foundation.layout.Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp)
                            .border(
                                2.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                                androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
                            )
                    ) {
                        ResourceRecordCard(resource = record, viewModel = viewModel, onNavigate = onNavigate)
                    }
                }
            }
        } else if (focusResourceId != null) {
            item {
                Text(
                    text = stringResource(com.example.R.string.prov_focus_missing, focusResourceId),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .testTag("providers_focus_missing")
                )
            }
        }

        // ---------- Header ----------
        item {
            Column(modifier = Modifier.padding(top = 8.dp)) {
                Text(
                    text = stringResource(R.string.prov_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.prov_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ---------- Status dashboard ----------
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatCard(
                    label = stringResource(R.string.prov_stat_providers),
                    value = state.generalizedProviders.size.toString(),
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    label = stringResource(R.string.prov_stat_enabled),
                    value = enabledResources.toString(),
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    label = stringResource(R.string.prov_stat_health),
                    value = "$healthyCount/$downCount",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // ---------- No-LLM guidance banner ----------
        if (!hasActiveLlm) {
            item {
                GuidanceBanner(onConnect = viewModel::openConnectWizard)
            }
        }

        // ---------- Connect button ----------
        item {
            Button(
                onClick = viewModel::openConnectWizard,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("btn_connect_provider"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors()
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.prov_connect_new),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // ---------- Providers ----------
        item {
            Text(
                text = stringResource(R.string.prov_providers_list, state.generalizedProviders.size),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
        if (state.generalizedProviders.isEmpty()) {
            item { EmptyProvidersCard() }
        }
        items(state.generalizedProviders, key = { it.id }) { provider ->
            ProviderCard(
                provider = provider,
                services = state.generalizedServices.filter { it.providerId == provider.id },
                configurations = state.generalizedConfigurations,
                offerings = state.discoveredOfferings,
                resources = state.materializedResources,
                isTesting = state.isTestingProvider,
                testingId = state.testingProviderId,
                isDiscovering = state.isDiscoveringModels,
                viewModel = viewModel
            )
        }

        // ---------- Resources section ----------
        item {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.prov_resources_list, state.materializedResources.size),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
        items(state.materializedResources, key = { it.resourceId.value }) { resource ->
            ResourceRecordCard(resource = resource, viewModel = viewModel, onNavigate = onNavigate)
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }

    // Credential dialog (API key entry for an existing service)
    if (state.credentialDialogServiceId != null) {
        CredentialInputDialog(
            serviceName = state.credentialDialogServiceName,
            authAlias = state.credentialDialogAuthAlias,
            inputValue = state.credentialInput,
            isSaving = state.isSavingCredential,
            onValueChange = viewModel::updateCredentialInput,
            onConfirm = viewModel::submitCredential,
            onDismiss = viewModel::closeCredentialDialog
        )
    }

    // Connect wizard
    if (state.isConnectWizardOpen) {
        ConnectProviderWizardDialog(state = state, viewModel = viewModel)
    }

}

/* ==========================================================================
 * Dashboard pieces
 * ========================================================================== */

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun GuidanceBanner(onConnect: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f),
        border = androidx.compose.foundation.BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f)
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Memory,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.prov_no_llm_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.prov_no_llm_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(onClick = onConnect) {
                Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.prov_no_llm_connect_now))
            }
        }
    }
}

@Composable
private fun EmptyProvidersCard() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                Icons.Default.Cloud,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(40.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.prov_empty_title),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = stringResource(R.string.prov_empty_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/* ==========================================================================
 * Provider / service / offering cards
 * ========================================================================== */

@Composable
private fun ProviderCard(
    provider: com.example.domain.core.provider.Provider,
    services: List<com.example.domain.core.provider.ProviderService>,
    configurations: List<com.example.domain.core.provider.ServiceConfiguration>,
    offerings: List<com.example.domain.core.provider.offering.ServiceOffering>,
    resources: List<com.example.domain.core.resource.ResourceRecord>,
    isTesting: Boolean,
    testingId: String?,
    isDiscovering: Boolean,
    viewModel: ProvidersViewModel
) {
    var expanded by remember { mutableStateOf(true) }
    var providerMenuExpanded by remember { mutableStateOf(false) }
    val providerResources = resources.filter { it.providerId == provider.id }
    val enabledCount = providerResources.count { it.lifecycleState == ResourceLifecycleState.ENABLED }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProviderAvatar(provider = provider)
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = provider.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (providerResources.isEmpty()) {
                            if (provider.isLocal) stringResource(R.string.prov_local_provider)
                            else stringResource(R.string.prov_no_resources_yet)
                        } else {
                            stringResource(R.string.prov_enabled_count, enabledCount, providerResources.size)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val toggleContext = androidx.compose.ui.platform.LocalContext.current
                Switch(
                    checked = provider.isEnabled,
                    onCheckedChange = { viewModel.toggleProvider(provider.id, it) },
                    modifier = Modifier
                        .testTag("switch_provider_" + provider.id)
                        .semantics {
                            // TL-08 (closure): the toggle announces WHAT it
                            // toggles (TalkBack reads this, not the tag).
                            contentDescription = toggleContext.getString(
                                R.string.prov_toggle_provider_cd,
                                provider.name
                            )
                        }
                )
                // The two header icon buttons collapse into ONE overflow
                // menu (narrow widths: the title column keeps its guaranteed
                // share). The expand toggle and the delete action keep their
                // existing semantics — the delete tag rides the menu item.
                Box {
                    IconButton(onClick = { providerMenuExpanded = true }) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = stringResource(R.string.prov_more_actions)
                        )
                    }
                    DropdownMenu(
                        expanded = providerMenuExpanded,
                        onDismissRequest = { providerMenuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(if (expanded) stringResource(R.string.prov_hide) else stringResource(R.string.prov_expand))
                            },
                            leadingIcon = {
                                Icon(
                                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                expanded = !expanded
                                providerMenuExpanded = false
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(R.string.prov_delete),
                                    color = MaterialTheme.colorScheme.error
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                viewModel.deleteProvider(provider.id)
                                providerMenuExpanded = false
                            },
                            modifier = Modifier.testTag("btn_delete_provider_" + provider.id)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column {
                    if (provider.description.isNotBlank()) {
                        Text(
                            text = provider.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))

                    if (services.isEmpty()) {
                        Text(
                            text = stringResource(R.string.prov_no_services),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    services.forEach { service ->
                        ServiceRow(
                            provider = provider,
                            service = service,
                            config = configurations.firstOrNull { it.serviceId == service.id },
                            offerings = offerings.filter { it.serviceId == service.id },
                            resources = resources.filter { it.providerId == provider.id && it.serviceId == service.id },
                            isTesting = isTesting,
                            testingId = testingId,
                            isDiscovering = isDiscovering,
                            viewModel = viewModel
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderAvatar(provider: com.example.domain.core.provider.Provider) {
    val initial = provider.name.trim().take(1).ifBlank { stringResource(R.string.prov_avatar_fallback) }
    Surface(
        shape = androidx.compose.foundation.shape.CircleShape,
        color = if (provider.isLocal) {
            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.15f)
        } else {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
        }
    ) {
        Box(
            modifier = Modifier.size(38.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initial,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (provider.isLocal) MaterialTheme.colorScheme.tertiary
                else MaterialTheme.colorScheme.primary
            )
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ServiceRow(
    provider: com.example.domain.core.provider.Provider,
    service: com.example.domain.core.provider.ProviderService,
    config: com.example.domain.core.provider.ServiceConfiguration?,
    offerings: List<com.example.domain.core.provider.offering.ServiceOffering>,
    resources: List<com.example.domain.core.resource.ResourceRecord>,
    isTesting: Boolean,
    testingId: String?,
    isDiscovering: Boolean,
    viewModel: ProvidersViewModel
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${service.name}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                TypeChip(label = service.serviceType.displayName)
            }
            config?.let {
                Text(
                    text = it.endpointUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (config != null) {
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionChip(
                        text = stringResource(R.string.prov_test_connection),
                        icon = Icons.Default.CheckCircle,
                        loading = isTesting,
                        enabled = !isTesting && !isDiscovering,
                        onClick = { viewModel.testServiceConnection(config.id) }
                    )
                    ActionChip(
                        text = stringResource(R.string.prov_discover_models),
                        icon = Icons.Default.Search,
                        loading = isDiscovering,
                        enabled = !isTesting && !isDiscovering,
                        onClick = { viewModel.discoverOfferings(service.id) }
                    )
                    ActionChip(
                        text = stringResource(R.string.prov_api_key),
                        icon = Icons.Default.Key,
                        loading = false,
                        enabled = true,
                        onClick = {
                            viewModel.openCredentialDialog(
                                serviceId = service.id,
                                serviceName = service.name,
                                authAlias = config.authAlias ?: service.id
                            )
                        },
                        tag = "btn_enter_api_key_" + service.id
                    )
                }
            }

            offerings.forEach { offering ->
                OfferingRow(
                    provider = provider,
                    offering = offering,
                    resources = resources,
                    viewModel = viewModel
                )
            }
        }
    }
}

@Composable
private fun TypeChip(label: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun ActionChip(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    loading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    tag: String? = null
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        modifier = Modifier
            .let { m -> tag?.let { m.testTag(it) } ?: m }
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
        } else {
            Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
        }
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun OfferingRow(
    provider: com.example.domain.core.provider.Provider,
    offering: com.example.domain.core.provider.offering.ServiceOffering,
    resources: List<com.example.domain.core.resource.ResourceRecord>,
    viewModel: ProvidersViewModel
) {
    val matching = resources.firstOrNull { it.metadata["offeringId"] == offering.id }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
    ) {
        Text(
            text = offering.name,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        if (matching == null) {
            Button(
                onClick = {
                    viewModel.materializeResource(
                        providerId = provider.id,
                        serviceId = offering.serviceId,
                        offeringId = offering.id
                    )
                },
                shape = RoundedCornerShape(10.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier
                    .height(32.dp)
                    .testTag("btn_materialize_" + offering.id)
            ) {
                Text(stringResource(R.string.prov_materialize), style = MaterialTheme.typography.labelMedium)
            }
        } else {
            HealthBadge(health = matching.healthStatus)
            Spacer(modifier = Modifier.width(6.dp))
            LifecycleBadge(state = matching.lifecycleState)
        }
    }
}

@Composable
private fun HealthBadge(health: HealthStatus) {
    val (label, color) = when (health) {
        HealthStatus.HEALTHY -> stringResource(R.string.prov_health_healthy) to MaterialTheme.colorScheme.tertiary
        HealthStatus.DEGRADED -> stringResource(R.string.prov_health_degraded) to Color(0xFFF59E0B)
        HealthStatus.UNAVAILABLE -> stringResource(R.string.prov_health_unavailable) to MaterialTheme.colorScheme.error
        else -> stringResource(R.string.prov_health_unknown) to MaterialTheme.colorScheme.outline
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.15f)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(color, androidx.compose.foundation.shape.CircleShape)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = color
            )
        }
    }
}

@Composable
private fun LifecycleBadge(state: ResourceLifecycleState) {
    val (label, color) = when (state) {
        ResourceLifecycleState.ENABLED, ResourceLifecycleState.ACTIVE ->
            stringResource(R.string.prov_lifecycle_enabled) to MaterialTheme.colorScheme.primary
        ResourceLifecycleState.DISABLED -> stringResource(R.string.prov_lifecycle_disabled) to MaterialTheme.colorScheme.outline
        ResourceLifecycleState.REGISTERED -> stringResource(R.string.prov_lifecycle_registered) to Color(0xFFF59E0B)
        else -> state.name.lowercase() to MaterialTheme.colorScheme.outline
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.12f)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun ResourceRecordCard(
    resource: com.example.domain.core.resource.ResourceRecord,
    viewModel: ProvidersViewModel,
    /** PHASE 6 (§7.2): the resource's «الاقتصاد والأسعار» bridge to Budget. */
    onNavigate: (String) -> Unit = {}
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = resource.metadata["offeringId"]?.toString() ?: resource.resourceId.value,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(
                            R.string.prov_resource_meta,
                            resource.resourceType.toString(),
                            resource.configurationVersion
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HealthBadge(health = resource.healthStatus)
                Spacer(modifier = Modifier.width(6.dp))
                LifecycleBadge(state = resource.lifecycleState)
            }
            // The lifecycle actions move to their own line so the record's
            // identity and badges never fight them for width.
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (resource.lifecycleState == ResourceLifecycleState.ENABLED) {
                    ActionChip(
                        text = stringResource(R.string.prov_disable),
                        icon = Icons.Default.Api,
                        loading = false,
                        enabled = true,
                        onClick = { viewModel.disableResource(resource.resourceId.value) }
                    )
                } else if (resource.runtimeSupported) {
                    ActionChip(
                        text = stringResource(R.string.prov_enable),
                        icon = Icons.Default.CheckCircle,
                        loading = false,
                        enabled = true,
                        onClick = { viewModel.enableResource(resource.resourceId.value) }
                    )
                }
                ActionChip(
                    text = stringResource(R.string.prov_revalidate),
                    icon = Icons.Default.Refresh,
                    loading = false,
                    enabled = true,
                    onClick = { viewModel.validateResource(resource.resourceId.value) }
                )
                // PHASE 6 (§7.2 — P6-LINK): Providers → Budget — the typed
                // identity handoff (stable ids only, never display names).
                ActionChip(
                    text = stringResource(R.string.prov_economics_action),
                    icon = Icons.Default.Savings,
                    loading = false,
                    enabled = true,
                    onClick = {
                        onNavigate(
                            com.example.presentation.ui.navigation.WorkspaceRoutes.budget(
                                tab = com.example.presentation.ui.navigation.WorkspaceRoutes.BudgetTab.PROVIDERS,
                                providerId = resource.providerId,
                                serviceId = resource.serviceId.takeIf { it.isNotBlank() },
                                resourceId = resource.resourceId.value,
                                modelId = resource.metadata["offeringId"]
                                    ?.takeIf { it.isNotBlank() }
                            )
                        )
                    },
                    tag = "prov_economics_${resource.resourceId.value}"
                )
            }
        }
    }
}

/* ==========================================================================
 * Credential dialog (existing services)
 * ========================================================================== */

@Composable
private fun CredentialInputDialog(
    serviceName: String,
    authAlias: String?,
    inputValue: String,
    isSaving: Boolean,
    onValueChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        shape = RoundedCornerShape(20.dp),
        title = { Text(stringResource(R.string.prov_credential_title, serviceName)) },
        text = {
            Column {
                Text(
                    text = if (authAlias != null) {
                        stringResource(R.string.prov_credential_body_alias, authAlias)
                    } else {
                        stringResource(R.string.prov_credential_body)
                    },
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = inputValue,
                    onValueChange = onValueChange,
                    label = { Text(stringResource(R.string.prov_api_key)) },
                    visualTransformation = if (visible) androidx.compose.ui.text.input.VisualTransformation.None
                    else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(
                                if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (visible) stringResource(R.string.prov_hide)
                                else stringResource(R.string.prov_show)
                            )
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("credential_input_field")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !isSaving && inputValue.isNotBlank(),
                modifier = Modifier.testTag("credential_confirm_button")
            ) {
                if (isSaving) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.prov_credential_save))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

/* ==========================================================================
 * Connect Provider wizard — the guided full-chain dialog
 * ==========================================================================

   Three visual phases:
     A. Preset selection  — grid of known providers (Gemini/OpenAI/Groq/…)
     B. Configuration     — name / endpoint / model / API key (+ hints)
     C. Progress/Result   — 6 honest steps with live status, then success or
                            a precise failure diagnostic with next actions.
*/
@Composable
private fun ConnectProviderWizardDialog(
    state: ProvidersViewModel.ProvidersUiState,
    viewModel: ProvidersViewModel
) {
    var selectedPreset by remember { mutableStateOf<ProviderPreset?>(null) }
    var providerName by remember { mutableStateOf("") }
    var endpointUrl by remember { mutableStateOf("") }
    var modelName by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var keyVisible by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { viewModel.closeConnectWizard() },
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Link,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when {
                        state.wizardRunning -> stringResource(R.string.prov_wizard_connecting)
                        selectedPreset == null -> stringResource(R.string.prov_wizard_pick)
                        else -> stringResource(R.string.prov_wizard_setup, selectedPreset?.displayName ?: "")
                    },
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                when {
                    // ---------- Phase C: running ----------
                    state.wizardRunning -> WizardProgressPanel(
                        currentStep = state.wizardStep,
                        stepLabel = state.wizardStepLabel
                    )

                    // ---------- Phase C: result ----------
                    state.wizardResult != null -> WizardResultPanel(
                        isSuccess = state.wizardResultIsSuccess,
                        message = state.wizardResult ?: UiText.Raw(""),
                        onDone = viewModel::closeConnectWizard,
                        onRetry = {
                            selectedPreset = null
                            viewModel.closeConnectWizard()
                            viewModel.openConnectWizard()
                        }
                    )

                    // ---------- Phase A: preset grid ----------
                    selectedPreset == null -> PresetSelectionPanel { preset ->
                        selectedPreset = preset
                        providerName = preset.displayName
                        endpointUrl = preset.defaultEndpoint
                        modelName = preset.defaultModel
                        apiKey = ""
                    }

                    // ---------- Phase B: configuration form ----------
                    else -> WizardConfigForm(
                        preset = selectedPreset!!,
                        providerName = providerName,
                        onProviderName = { providerName = it },
                        endpointUrl = endpointUrl,
                        onEndpointUrl = { endpointUrl = it },
                        modelName = modelName,
                        onModelName = { modelName = it },
                        apiKey = apiKey,
                        onApiKey = { apiKey = it },
                        keyVisible = keyVisible,
                        onToggleKey = { keyVisible = it },
                        // STAGE 7: the pre-creation discovery surface.
                        isProbing = state.isProbingModels,
                        probedModels = state.probedModels,
                        probeMessage = state.probeMessage,
                        autoDiscover = state.autoDiscover,
                        onToggleAutoDiscover = viewModel::setAutoDiscover,
                        onProbe = { viewModel.probeModels(selectedPreset!!, endpointUrl, apiKey) },
                        onBack = { selectedPreset = null },
                        onConfirm = {
                            viewModel.connectProviderFullChain(
                                preset = selectedPreset!!,
                                providerName = providerName.trim().ifBlank { selectedPreset!!.displayName },
                                endpointUrl = endpointUrl.trim(),
                                modelName = modelName.trim(),
                                apiKey = apiKey.trim().ifBlank { null }
                            )
                        }
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {}
    )
}

@Composable
private fun PresetSelectionPanel(onSelect: (ProviderPreset) -> Unit) {
    Column {
        Text(
            text = stringResource(R.string.prov_wizard_pick_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(12.dp))
        PROVIDER_PRESETS.forEach { preset ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clickable { onSelect(preset) }
                    .testTag("preset_" + preset.id),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(12.dp)
                ) {
                    Surface(
                        shape = androidx.compose.foundation.shape.CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    ) {
                        Box(
                            modifier = Modifier.size(36.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Memory,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = preset.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (preset.isLocal) {
                                Spacer(modifier = Modifier.width(6.dp))
                                TypeChip(label = stringResource(R.string.prov_chip_local))
                            }
                        }
                        Text(
                            text = preset.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/**
 * STAGE 7 — the capability chips a probed/discovered model renders: the
 * honestly-derived capabilities (never fabricated) + the context window
 * when the endpoint published one. This is the "show the user every
 * available capability" surface.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ModelCapabilityChips(offering: com.example.domain.core.provider.offering.ServiceOffering) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        offering.supportedCapabilities.forEach { capability ->
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f)
            ) {
                Text(
                    text = capability.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        offering.contextWindowTokens?.let { tokens ->
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f)
            ) {
                Text(
                    text = stringResource(R.string.prov_context_window, tokens / 1000),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun WizardConfigForm(
    preset: ProviderPreset,
    providerName: String,
    onProviderName: (String) -> Unit,
    endpointUrl: String,
    onEndpointUrl: (String) -> Unit,
    modelName: String,
    onModelName: (String) -> Unit,
    apiKey: String,
    onApiKey: (String) -> Unit,
    keyVisible: Boolean,
    onToggleKey: (Boolean) -> Unit,
    /** STAGE 7: the pre-creation discovery surface. */
    isProbing: Boolean,
    probedModels: List<com.example.domain.core.provider.offering.ServiceOffering>,
    probeMessage: UiText?,
    autoDiscover: Boolean,
    onToggleAutoDiscover: (Boolean) -> Unit,
    onProbe: () -> Unit,
    onBack: () -> Unit,
    onConfirm: () -> Unit
) {
    Column {
        WizardLabeledField(label = stringResource(R.string.prov_wizard_field_name), value = providerName, onChange = onProviderName)
        Spacer(modifier = Modifier.height(8.dp))
        WizardLabeledField(
            label = stringResource(R.string.prov_wizard_field_endpoint),
            value = endpointUrl,
            onChange = onEndpointUrl,
            placeholder = preset.defaultEndpoint
        )

        // ---------- STAGE 7: the pre-creation discovery ("show me everything
        // available") — probes the endpoint+key BEFORE anything is created
        // and renders every available model with its honest capabilities.
        if (preset.serviceType != com.example.domain.core.provider.ServiceType.SEARCH) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onProbe,
                enabled = !isProbing && endpointUrl.isNotBlank(),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("wizard_probe_models_button")
            ) {
                if (isProbing) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(14.dp))
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.prov_wizard_probe_button), style = MaterialTheme.typography.labelMedium)
            }
            probeMessage?.let { message ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = uiString(message),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("wizard_probe_message")
                )
            }
            if (probedModels.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.prov_wizard_probed_title, probedModels.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    probedModels.take(12).forEach { model ->
                        val chosen = modelName == model.name
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (chosen) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onModelName(model.name) }
                                .testTag("wizard_probed_model_${model.id}")
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                Text(
                                    text = model.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (chosen) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (chosen) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface
                                )
                                ModelCapabilityChips(offering = model)
                            }
                        }
                    }
                    if (probedModels.size > 12) {
                        Text(
                            text = stringResource(R.string.prov_wizard_probed_more, probedModels.size - 12),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        // ---------- STAGE 7: the model name is now OPTIONAL ----------
        WizardLabeledField(
            label = stringResource(R.string.prov_wizard_field_optional, preset.offeringIdLabel),
            value = modelName,
            onChange = onModelName,
            placeholder = if (preset.defaultModel.isNotBlank()) preset.defaultModel
            else stringResource(R.string.prov_wizard_model_placeholder)
        )
        if (preset.suggestedModels.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.prov_wizard_suggested),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                preset.suggestedModels.forEach { model ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                        modifier = Modifier.clickable { onModelName(model) }
                    ) {
                        Text(
                            text = model,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
        // The auto-discovery switch ( rides the connect call when the name
        // is blank — the chain then discovers and registers real models).
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("wizard_auto_discover_row")
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.prov_wizard_autodiscover_title),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.prov_wizard_autodiscover_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val autoDiscoverContext = androidx.compose.ui.platform.LocalContext.current
            Switch(
                checked = autoDiscover,
                onCheckedChange = onToggleAutoDiscover,
                modifier = Modifier
                    .testTag("wizard_auto_discover_switch")
                    .semantics {
                        contentDescription = autoDiscoverContext.getString(
                            R.string.prov_wizard_autodiscover_cd
                        )
                    }
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = apiKey,
            onValueChange = onApiKey,
            label = {
                Text(
                    if (preset.requiresApiKey) stringResource(R.string.prov_wizard_key_required)
                    else stringResource(R.string.prov_wizard_key_optional)
                )
            },
            visualTransformation = if (keyVisible) androidx.compose.ui.text.input.VisualTransformation.None
            else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { onToggleKey(!keyVisible) }) {
                    Icon(
                        if (keyVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = if (keyVisible) stringResource(R.string.prov_hide)
                        else stringResource(R.string.prov_show)
                    )
                }
            },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("wizard_api_key_field")
        )
        preset.keyHint?.let {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onBack,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) { Text(stringResource(R.string.prov_wizard_back)) }
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1.4f)
                    .testTag("wizard_connect_button"),
                // STAGE 7: the model name is NO LONGER required — a blank
                // name + auto-discovery is a REAL path (or a blank name
                // without it is rejected honestly by the use case).
                enabled = providerName.isNotBlank() &&
                    endpointUrl.isNotBlank() &&
                    (modelName.isNotBlank() || autoDiscover) &&
                    (!preset.requiresApiKey || apiKey.isNotBlank())
            ) {
                Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.prov_wizard_connect))
            }
        }
    }
}

@Composable
private fun WizardLabeledField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String = ""
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
}

private val WIZARD_STEPS = listOf(
    R.string.prov_wizard_step_1,
    R.string.prov_wizard_step_2,
    R.string.prov_wizard_step_3,
    R.string.prov_wizard_step_4,
    R.string.prov_wizard_step_5,
    R.string.prov_wizard_step_6
)

@Composable
private fun WizardProgressPanel(currentStep: Int, stepLabel: UiText?) {
    Column {
        LinearProgressIndicator(
            progress = { (currentStep.coerceIn(1, 6) / 6f) },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stepLabel?.let { uiString(it) } ?: "",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        Spacer(modifier = Modifier.height(10.dp))
        WIZARD_STEPS.forEachIndexed { index, stepRes ->
            val stepNumber = index + 1
            val done = stepNumber < currentStep
            val active = stepNumber == currentStep
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 3.dp)
            ) {
                when {
                    done -> Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(16.dp)
                    )
                    active -> CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    else -> Box(
                        modifier = Modifier
                            .size(16.dp)
                            .background(
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                                androidx.compose.foundation.shape.CircleShape
                            )
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(stepRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (done || active) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
private fun WizardResultPanel(
    isSuccess: Boolean,
    message: UiText,
    onDone: () -> Unit,
    onRetry: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            if (isSuccess) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
            contentDescription = null,
            tint = if (isSuccess) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(48.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = uiString(message),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onRetry,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) { Text(stringResource(R.string.prov_wizard_result_retry)) }
            Button(
                onClick = onDone,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) { Text(stringResource(R.string.prov_wizard_result_done)) }
        }
    }
}
