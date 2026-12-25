package com.example.presentation.ui.screens.explorer

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.core.resource.ResourceLifecycleState
import com.example.domain.core.resource.ResourceType
import com.example.domain.core.session.ChatMode
import com.example.presentation.ui.format.displayInt
import com.example.presentation.ui.navigation.WorkspaceRoutes
import com.example.presentation.viewmodel.FilesViewModel
import com.example.presentation.viewmodel.MainViewModel

/**
 * ============================================================================
 * WorkspaceExplorerScreen — UNIFIED OBJECT EXPLORER
 * ============================================================================
 *
 * ONE place discovers every workspace object and its live count. Every row
 * deep-links into the owning surface; counts are BACKEND TRUTH (Room-backed
 * flows), nothing is fabricated.
 *
 * ADR-6 slice 1 (Design Closure 2026 UI-redesign track) — REDESIGNED:
 *  - rows are grouped into three labeled sections (ذكاء التنفيذ / الموارد
 *    والأدوات / المعرفة والمحتوى / الخطط والجلسات) instead of one flat list;
 *  - each row carries a count chip on the trailing edge + a chevron
 *    affordance (RTL);
 *  - the FILES count now comes from the extracted FilesViewModel (the
 *    workspaceFiles field left the shared UiState).
 */
@Composable
fun WorkspaceExplorerScreen(
    viewModel: MainViewModel,
    filesViewModel: FilesViewModel,
    // ADR-6 slice 2: the durable-session registry list (the sessions row
    // count/subtitle) — read from the sessions feature VM, its owner.
    sessionsViewModel: com.example.presentation.viewmodel.SessionsViewModel,
    // ADR-6 slice 3: the knowledge feature state (the RAG row count + the
    // semantic-readiness subtitle) — read from the knowledge feature VM,
    // its owner.
    knowledgeViewModel: com.example.presentation.viewmodel.KnowledgeViewModel,
    // ADR-6 slice 5: the providers feature state (the models row subtitle +
    // the resources row count) — read from the providers feature VM, its
    // owner (same pattern as the files/sessions/knowledge rows).
    providersViewModel: com.example.presentation.viewmodel.ProvidersViewModel,
    // ADR-6 slice 6: the workflows feature state (the plans row count +
    // the resumable subtitle) — read from the workflows feature VM, its
    // owner (same pattern as the files/sessions/knowledge/providers rows).
    workflowsViewModel: com.example.presentation.viewmodel.WorkflowsViewModel,
    // ADR-6 slice 7: the agents feature state (the agents row count + the
    // active-agent subtitle) — read from the agents feature VM, its owner.
    agentsViewModel: com.example.presentation.viewmodel.AgentsViewModel,
    // ADR-6 slice 7: the extensions feature state (the tools row counts) —
    // read from the extensions feature VM, its owner.
    extensionsViewModel: com.example.presentation.viewmodel.ExtensionsViewModel,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()
    val providersState by providersViewModel.state.collectAsState()
    val filesState by filesViewModel.state.collectAsState()
    val sessionsState by sessionsViewModel.state.collectAsState()
    val knowledgeState by knowledgeViewModel.state.collectAsState()
    val workflowsState by workflowsViewModel.state.collectAsState()
    // ADR-6 slice 7: the agents + extensions features' own flows (the
    // catalog + ecosystem lists left the shared UiState).
    val agentsState by agentsViewModel.state.collectAsState()
    val extensionsState by extensionsViewModel.state.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 6.dp)
            .testTag("screen_workspace_explorer")
    ) {
        Text(
            text = stringResource(R.string.exp_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
        Text(
            text = stringResource(R.string.exp_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))

        val llmResources = providersState.materializedResources.filter {
            it.resourceType == ResourceType.LLM &&
                (it.lifecycleState == ResourceLifecycleState.ENABLED ||
                    it.lifecycleState == ResourceLifecycleState.ACTIVE)
        }

        // ===================== Section 1: ذكاء التنفيذ =====================
        ExplorerSectionLabel(stringResource(R.string.exp_section_intelligence))
        ExplorerRow(
            icon = Icons.Default.Psychology,
            title = stringResource(R.string.exp_agents),
            count = agentsState.availableAgents.size,
            countLabel = stringResource(R.string.exp_agent_count),
            subtitle = stringResource(R.string.exp_agents_subtitle, agentsState.activeAgent?.identity?.name ?: "—"),
            route = WorkspaceRoutes.STUDIO,
            onNavigate = onNavigate,
            testTag = "explorer_agents"
        )
        ExplorerRow(
            icon = Icons.Default.Dns,
            title = stringResource(R.string.exp_models),
            count = llmResources.size,
            countLabel = stringResource(R.string.exp_model_count),
            subtitle = if (llmResources.isEmpty()) stringResource(R.string.exp_models_empty)
            else llmResources.joinToString(", ") { it.metadata["displayName"] ?: it.metadata["offeringId"] ?: it.resourceId.value },
            route = WorkspaceRoutes.PROVIDERS,
            onNavigate = onNavigate,
            testTag = "explorer_models"
        )

        // ===================== Section 2: الموارد والأدوات =====================
        ExplorerSectionLabel(stringResource(R.string.exp_section_resources))
        ExplorerRow(
            icon = Icons.Default.Storage,
            title = stringResource(R.string.exp_runtime),
            count = providersState.materializedResources.size,
            countLabel = stringResource(R.string.exp_resource_count),
            subtitle = stringResource(R.string.exp_runtime_subtitle),
            route = WorkspaceRoutes.PROVIDERS,
            onNavigate = onNavigate,
            testTag = "explorer_resources"
        )
        ExplorerRow(
            icon = Icons.Default.Extension,
            title = stringResource(R.string.exp_tools),
            count = extensionsState.mcpServers.size + extensionsState.skills.size + extensionsState.plugins.size,
            countLabel = stringResource(R.string.exp_item_count),
            subtitle = stringResource(R.string.exp_tools_subtitle, extensionsState.mcpServers.size, extensionsState.skills.size, extensionsState.plugins.size),
            route = WorkspaceRoutes.EXTENSIONS,
            onNavigate = onNavigate,
            testTag = "explorer_extensions"
        )

        // ===================== Section 3: المعرفة والمحتوى =====================
        ExplorerSectionLabel(stringResource(R.string.exp_section_knowledge))
        ExplorerRow(
            icon = Icons.Default.MenuBook,
            title = stringResource(R.string.exp_knowledge),
            count = knowledgeState.knowledgeDocuments.size,
            countLabel = stringResource(R.string.exp_doc_count),
            subtitle = if (knowledgeState.semanticModelReady) stringResource(R.string.exp_knowledge_ready) else stringResource(R.string.exp_knowledge_lexical),
            route = WorkspaceRoutes.KNOWLEDGE,
            onNavigate = onNavigate,
            testTag = "explorer_knowledge"
        )
        ExplorerRow(
            icon = Icons.Default.Folder,
            title = stringResource(R.string.exp_files),
            count = filesState.files.size,
            countLabel = stringResource(R.string.exp_file_count),
            subtitle = stringResource(R.string.exp_files_subtitle),
            route = WorkspaceRoutes.FILES,
            onNavigate = onNavigate,
            testTag = "explorer_files"
        )

        // ===================== Section 4: الخطط والجلسات =====================
        ExplorerSectionLabel(stringResource(R.string.exp_section_plans))
        ExplorerRow(
            icon = Icons.Default.AccountTree,
            title = stringResource(R.string.exp_workflows),
            count = workflowsState.workflowLibrary.size,
            countLabel = stringResource(R.string.exp_plan_count),
            subtitle = stringResource(R.string.exp_workflows_subtitle, workflowsState.resumableWorkflows.size),
            route = WorkspaceRoutes.TASKS,
            onNavigate = onNavigate,
            testTag = "explorer_workflows"
        )
        ExplorerRow(
            icon = Icons.Default.Schedule,
            title = stringResource(R.string.exp_sessions),
            count = sessionsState.sessions.size,
            countLabel = stringResource(R.string.exp_session_count),
            subtitle = when {
                sessionsState.sessions.isEmpty() -> stringResource(R.string.exp_sessions_empty)
                else -> {
                    val quick = sessionsState.sessions.count { it.mode == ChatMode.QUICK_CHAT }
                    stringResource(R.string.exp_sessions_summary, quick, sessionsState.sessions.sumOf { it.turnCount })
                }
            },
            route = WorkspaceRoutes.STUDIO,
            onNavigate = onNavigate,
            testTag = "explorer_sessions"
        )
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun ExplorerSectionLabel(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
    )
}

@Composable
private fun ExplorerRow(
    icon: ImageVector,
    title: String,
    count: Int,
    countLabel: String,
    subtitle: String,
    route: String,
    onNavigate: (String) -> Unit,
    testTag: String
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clickable { onNavigate(route) }
            .testTag(testTag),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(6.dp)
                        .size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = displayInt(count.toLong()),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(2.dp))
                Text(
                    text = countLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    Icons.Default.ChevronLeft,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
