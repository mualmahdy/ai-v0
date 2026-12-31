package com.example.presentation.ui.screens.extensions

import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.example.domain.core.extension.SkillState
import com.example.presentation.ui.components.EmptyState
import com.example.presentation.ui.components.SectionHeader
import com.example.presentation.ui.components.StatusBadge
import com.example.presentation.viewmodel.ExtensionsViewModel

/**
 * ============================================================================
 * ExtensionsScreen — MCP + Skills + Plugins + Integrations, all OPERABLE
 * ============================================================================
 *
 * Previously read-mostly toggle lists. Now every backend capability has a
 * real control: PING an MCP server (health check + tool discovery), RUN an
 * executable skill with its parameters, CONNECT an integration with a token,
 * register new MCP servers — plus the honest enable/disable toggles.
 *
 * ADR-6 slice 7: the screen composes on the EXTENSIONS feature ViewModel
 * (its owner — the four ecosystem lists + the seven operations left the
 * shared UiState with the extraction), with a local dismissible diagnostic
 * banner for the direct skill-execution results (the slice-3/4 pattern).
 */
@Composable
fun ExtensionsScreen(
    viewModel: ExtensionsViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    var tokenTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var terminalTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var addMcpOpen by rememberSaveable { mutableStateOf(false) }
    var runSkillTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var connectIntegrationTarget by rememberSaveable { mutableStateOf<String?>(null) }

    Column(modifier = modifier) {
        // ADR-6 slice 7: the feature's own transient diagnostic banner
        // (skill-execution results) — the slice-3/4 local-banner pattern.
        state.diagnosticBanner?.let { banner ->
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = banner,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = viewModel::dismissDiagnosticBanner) {
                        Text(stringResource(R.string.exd_hide))
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .testTag("screen_extensions"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
        // ===================== MCP =====================
        item {
            SectionHeader(
                icon = Icons.Default.Public,
                title = stringResource(R.string.ext_mcp_title, state.mcpServers.size),
                subtitle = stringResource(R.string.ext_mcp_subtitle),
                trailing = {
                    IconButton(
                        onClick = { addMcpOpen = true },
                        modifier = Modifier.testTag("fab_add_mcp_server")
                    ) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = stringResource(R.string.ext_mcp_add_cd),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            )
        }

        if (state.mcpServers.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Default.Public,
                    title = stringResource(R.string.ext_mcp_empty_title),
                    hint = stringResource(R.string.ext_mcp_empty_hint)
                )
            }
        } else {
            items(state.mcpServers, key = { it.id }) { server ->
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = server.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = server.endpointUri,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            StatusBadge(
                                text = when (server.health.name) {
                                    "HEALTHY" -> stringResource(R.string.ext_health_healthy)
                                    "DEGRADED" -> stringResource(R.string.ext_health_degraded)
                                    "UNAVAILABLE" -> stringResource(R.string.ext_health_unavailable)
                                    else -> stringResource(R.string.ext_health_unknown)
                                },
                                tint = when (server.health.name) {
                                    "HEALTHY" -> MaterialTheme.colorScheme.tertiary
                                    "DEGRADED" -> MaterialTheme.colorScheme.secondary
                                    "UNAVAILABLE" -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.outline
                                }
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { viewModel.pingMcpServer(server.id) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("btn_ping_mcp_${server.id}")
                            ) {
                                Icon(Icons.Default.Radar, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.ext_mcp_ping), style = MaterialTheme.typography.labelSmall)
                            }
                            Switch(
                                checked = server.isEnabled,
                                onCheckedChange = { viewModel.toggleMcpServer(server.id) },
                                modifier = Modifier.testTag("switch_mcp_${server.id}")
                            )
                        }
                        if (!server.endpointUri.startsWith("inprocess://")) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(
                                    onClick = { tokenTarget = server.id },
                                    modifier = Modifier.testTag("btn_token_mcp_${server.id}")
                                ) { Text(stringResource(R.string.ext_mcp_token)) }
                                if (server.isEnabled && server.exposedTools.any { it.name == "run_command" }) {
                                    TextButton(
                                        onClick = { viewModel.clearTerminal(); terminalTarget = server.id },
                                        modifier = Modifier.testTag("btn_terminal_mcp_${server.id}")
                                    ) { Text(stringResource(R.string.ext_mcp_terminal)) }
                                }
                            }
                        }
                        if (server.exposedTools.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.ext_mcp_tools, server.exposedTools.joinToString { it.name }),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        // ===================== SKILLS =====================
        item {
            SectionHeader(
                icon = Icons.Default.Psychology,
                title = stringResource(R.string.ext_skills_title, state.skills.size),
                subtitle = stringResource(R.string.ext_skills_subtitle)
            )
        }

        if (state.skills.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Default.Psychology,
                    title = stringResource(R.string.ext_skills_empty_title),
                    hint = stringResource(R.string.ext_skills_empty_hint)
                )
            }
        } else {
            items(state.skills, key = { it.id }) { skill ->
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
                            if (skill.isVerified) {
                                Icon(
                                    Icons.Default.Verified,
                                    contentDescription = stringResource(R.string.ext_skill_verified_cd),
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = skill.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "v${skill.version} • ${skill.category}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = skill.state == SkillState.ENABLED,
                                onCheckedChange = { viewModel.toggleSkill(skill.id) },
                                modifier = Modifier.testTag("switch_skill_${skill.id}")
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = skill.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { runSkillTarget = skill.id },
                            enabled = skill.state == SkillState.ENABLED,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn_run_skill_${skill.id}")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.ext_skill_run), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        // ===================== PLUGINS =====================
        if (state.plugins.isNotEmpty()) {
            item {
                SectionHeader(
                    icon = Icons.Default.Extension,
                    title = stringResource(R.string.ext_plugins_title, state.plugins.size)
                )
            }
            items(state.plugins, key = { it.id }) { plugin ->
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
                                text = plugin.name,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(R.string.ext_plugin_meta, plugin.trustLevel, plugin.declaredTools.joinToString().ifBlank { "—" }),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = plugin.state != com.example.domain.core.extension.PluginState.DISABLED,
                            onCheckedChange = { viewModel.togglePlugin(plugin.id) },
                            modifier = Modifier.testTag("switch_plugin_${plugin.id}")
                        )
                    }
                }
            }
        }

        // ===================== INTEGRATIONS =====================
        item {
            SectionHeader(
                icon = Icons.Default.Link,
                title = stringResource(R.string.ext_integrations_title, state.integrations.size),
                subtitle = stringResource(R.string.ext_integrations_subtitle)
            )
        }

        if (state.integrations.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Default.Link,
                    title = stringResource(R.string.ext_integrations_empty_title),
                    hint = stringResource(R.string.ext_integrations_empty_hint)
                )
            }
        } else {
            items(state.integrations, key = { it.id }) { integration ->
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = integration.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                integration.accountIdentifier?.let {
                                    Text(
                                        text = it,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            StatusBadge(
                                text = if (integration.isConnected) stringResource(R.string.ext_integration_connected) else stringResource(R.string.ext_integration_disconnected),
                                tint = if (integration.isConnected) MaterialTheme.colorScheme.tertiary
                                else MaterialTheme.colorScheme.outline
                            )
                        }
                        if (integration.supportedOperations.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.ext_integration_ops, integration.supportedOperations.joinToString()),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!integration.isConnected) {
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { connectIntegrationTarget = integration.id },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("btn_connect_integration_${integration.id}")
                            ) {
                                Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.ext_integration_connect), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }

    // ---- Add MCP dialog ----
    if (addMcpOpen) {
        AddMcpDialog(
            onConfirm = { name, uri ->
                viewModel.registerMcpServer(name, uri)
                addMcpOpen = false
            },
            onDismiss = { addMcpOpen = false }
        )
    }

    tokenTarget?.let { serverId ->
        McpTokenDialog(
            onConfirm = { token ->
                viewModel.setMcpToken(serverId, token)
                tokenTarget = null
            },
            onDismiss = { tokenTarget = null }
        )
    }

    terminalTarget?.let { serverId ->
        McpTerminalDialog(
            log = state.terminalLog,
            busy = state.terminalBusy,
            onRun = { viewModel.runTerminalCommand(serverId, it) },
            onDismiss = { terminalTarget = null }
        )
    }

    // ---- Run skill dialog ----
    // GAP-19 (ADR-6 step 6): the form GENERATES from the manifest's declared
    // parameters (no skill-id string branching).
    runSkillTarget?.let { skillId ->
        val manifest = state.skills.firstOrNull { it.id == skillId }
        RunSkillDialog(
            skillId = skillId,
            skillName = manifest?.name ?: skillId,
            parameters = manifest?.parameters ?: emptyList(),
            onConfirm = { params ->
                viewModel.executeSkillDirectly(skillId, params)
                runSkillTarget = null
            },
            onDismiss = { runSkillTarget = null }
        )
    }

    // ---- Connect integration dialog ----
    connectIntegrationTarget?.let { integrationId ->
        ConnectIntegrationDialog(
            integrationName = state.integrations.firstOrNull { it.id == integrationId }?.name ?: integrationId,
            onConfirm = { token ->
                viewModel.connectIntegration(integrationId, token)
                connectIntegrationTarget = null
            },
            onDismiss = { connectIntegrationTarget = null }
        )
    }
}

// ---------------------------------------------------------------------------
// Dialogs
// ---------------------------------------------------------------------------

@Composable
private fun AddMcpDialog(
    onConfirm: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by rememberSaveable { mutableStateOf("") }
    var uri by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ext_add_mcp_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.ext_add_mcp_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("input_mcp_name")
                )
                OutlinedTextField(
                    value = uri,
                    onValueChange = { uri = it },
                    label = { Text(stringResource(R.string.ext_add_mcp_uri_label)) },
                    placeholder = { Text("https://example.com/mcp/sse") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("input_mcp_uri")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim(), uri.trim()) },
                enabled = name.isNotBlank() && uri.isNotBlank()
            ) {
                Text(stringResource(R.string.ext_add_mcp_confirm), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

@Composable
private fun McpTokenDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    // Deliberately not rememberSaveable: a secret must not enter saved instance state.
    var token by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ext_mcp_token), fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                label = { Text(stringResource(R.string.ext_mcp_token_hint)) },
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("input_mcp_token")
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(token) }) { Text(stringResource(R.string.ext_mcp_token_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

@Composable
internal fun McpTerminalDialog(
    log: String,
    busy: Boolean,
    onRun: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var command by rememberSaveable { mutableStateOf("") }
    val scroll = androidx.compose.foundation.rememberScrollState()
    androidx.compose.runtime.LaunchedEffect(log, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ext_mcp_terminal), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Shell text is always left-to-right, even in the Arabic UI.
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr
                ) {
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(
                            text = log,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth().height(260.dp)
                                .verticalScroll(scroll).testTag("terminal_log")
                        )
                    }
                    OutlinedTextField(
                        value = command,
                        onValueChange = { command = it },
                        label = { Text("$") },
                        textStyle = androidx.compose.ui.text.TextStyle(
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("terminal_input")
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onRun(command); command = "" },
                enabled = !busy && command.isNotBlank()
            ) { Text(stringResource(R.string.ext_mcp_run)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

@Composable
private fun RunSkillDialog(
    skillId: String,
    skillName: String,
    parameters: List<com.example.domain.core.extension.SkillParameterDefinition>,
    onConfirm: (Map<String, Any?>) -> Unit,
    onDismiss: () -> Unit
) {
    // GAP-19 (ADR-6 step 6): the form GENERATES from the manifest's DECLARED
    // parameters (previously hardcoded skillId.contains("scaffold") branches
    // — a new skill could never expose its parameters without UI code).
    val values = remember(parameters) {
        mutableMapOf<String, String>().also { map ->
            parameters.forEach { p -> map[p.name] = p.defaultValue ?: "" }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ext_run_skill_title, skillName), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (parameters.isEmpty()) {
                    Text(
                        text = stringResource(R.string.ext_run_skill_no_params),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                parameters.forEach { param ->
                    val current = values[param.name] ?: ""
                    OutlinedTextField(
                        value = current,
                        onValueChange = { values[param.name] = it },
                        label = { Text(param.label) },
                        singleLine = !param.isMultiline,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (param.isMultiline) Modifier.heightIn(min = 120.dp) else Modifier
                            )
                            .testTag("input_skill_${param.name}")
                    )
                    param.description?.let { hint ->
                        Text(
                            text = hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(values.toMap())
                },
                enabled = parameters.all { p -> !p.isRequired || (values[p.name] ?: "").isNotBlank() }
            ) {
                Text(stringResource(R.string.ext_run_skill_confirm), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

@Composable
private fun ConnectIntegrationDialog(
    integrationName: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var token by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ext_connect_title, integrationName), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text(stringResource(R.string.ext_connect_token_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("input_integration_token")
                )
                Text(
                    text = stringResource(R.string.ext_connect_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(token.trim()) },
                enabled = token.isNotBlank()
            ) {
                Text(stringResource(R.string.ext_connect_confirm), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}
