package com.example.presentation.ui.screens.knowledge

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.core.rag.KnowledgePersistenceState
import com.example.presentation.ui.components.BusyIndicator
import com.example.presentation.ui.components.ConfirmDialog
import com.example.presentation.ui.components.EmptyState
import com.example.presentation.ui.components.InfoRow
import com.example.presentation.ui.components.MetricBar
import com.example.presentation.ui.components.SectionHeader
import com.example.R
import com.example.presentation.ui.components.StatusBadge
import com.example.presentation.viewmodel.KnowledgeViewModel

/**
 * ============================================================================
 * KnowledgeScreen — knowledge base + long-term memory + semantic engine
 * ============================================================================
 *
 * Full RAG surface, previously primitive: retrieval with per-chunk scores
 * and modes, document management (list + delete with honest persistence
 * states + ingest dialog), the LONG-TERM MEMORY browser (search / add /
 * browse), and the local ONNX semantic engine provisioning surface.
 *
 * ADR-6 SLICE 3 (Design Closure 2026 UI-redesign track): the screen now
 * composes on the KNOWLEDGE feature's own ViewModel — the 11 knowledge/
 * memory/semantic fields it used to read from the shared UiState live in
 * [KnowledgeViewModel.KnowledgeUiState], and this feature's transient
 * banner renders locally from its own source of truth (same pattern as the
 * Files/Studio screens since slices 1–2).
 */
@Composable
fun KnowledgeScreen(
    knowledgeViewModel: KnowledgeViewModel,
    modifier: Modifier = Modifier
) {
    val state by knowledgeViewModel.state.collectAsState()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var ingestDialogOpen by rememberSaveable { mutableStateOf(false) }
    var deleteDocTarget by rememberSaveable { mutableStateOf<String?>(null) }

    Column(modifier = modifier.testTag("screen_knowledge_rag")) {
        TabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = {
                    Text(
                        stringResource(R.string.know_tab_base, state.knowledgeDocuments.size),
                        fontWeight = FontWeight.Bold
                    )
                }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = {
                    Text(
                        stringResource(R.string.know_tab_memory, state.allMemories.size),
                        fontWeight = FontWeight.Bold
                    )
                }
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text(stringResource(R.string.know_tab_engine), fontWeight = FontWeight.Bold) }
            )
        }

        // The feature's OWN transient diagnostic banner (ADR-6 slice 3) —
        // provisioning outcomes, honest persistence failures, deletion
        // confirmations; dismissed from the feature's own state.
        state.diagnosticBanner?.let { banner ->
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clickable { knowledgeViewModel.dismissDiagnosticBanner() }
                    .testTag("knowledge_diagnostic_banner")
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

        when (selectedTab) {
            0 -> KnowledgeBaseTab(
                state = state,
                viewModel = knowledgeViewModel,
                onIngest = { ingestDialogOpen = true },
                onDeleteDoc = { deleteDocTarget = it }
            )
            1 -> MemoryTab(state = state, viewModel = knowledgeViewModel)
            2 -> SemanticEngineTab(state = state, viewModel = knowledgeViewModel)
        }
    }

    if (ingestDialogOpen) {
        IngestDocumentDialog(
            title = state.newDocTitle,
            content = state.newDocContent,
            onTitleChange = knowledgeViewModel::updateDocTitle,
            onContentChange = knowledgeViewModel::updateDocContent,
            onConfirm = {
                knowledgeViewModel.ingestNewDocument()
                ingestDialogOpen = false
            },
            onDismiss = { ingestDialogOpen = false }
        )
    }

    deleteDocTarget?.let { docId ->
        val docTitle = state.knowledgeDocuments.firstOrNull { it.id == docId }?.title ?: ""
        ConfirmDialog(
            title = stringResource(R.string.know_delete_doc_title),
            message = stringResource(R.string.know_delete_doc_message, docTitle),
            confirmLabel = stringResource(R.string.know_delete_confirm),
            onConfirm = {
                knowledgeViewModel.deleteKnowledgeDocument(docId)
                deleteDocTarget = null
            },
            onDismiss = { deleteDocTarget = null }
        )
    }
}

// ---------------------------------------------------------------------------
// Tab 0 — Knowledge base (RAG)
// ---------------------------------------------------------------------------

@Composable
private fun KnowledgeBaseTab(
    state: KnowledgeViewModel.KnowledgeUiState,
    viewModel: KnowledgeViewModel,
    onIngest: () -> Unit,
    onDeleteDoc: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // ---- Retrieval query ----
        item {
            SectionHeader(
                icon = Icons.Default.Search,
                title = stringResource(R.string.know_rag_title),
                subtitle = if (state.semanticModelReady) {
                    stringResource(R.string.know_rag_subtitle_semantic)
                } else {
                    stringResource(R.string.know_rag_subtitle_lexical)
                }
            )
        }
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
                Column(modifier = Modifier.padding(12.dp)) {
                    OutlinedTextField(
                        value = state.memoryQuery,
                        onValueChange = viewModel::updateMemoryQuery,
                        placeholder = { Text(stringResource(R.string.know_rag_query_hint)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_rag_query"),
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { viewModel.queryKnowledgeRag(state.memoryQuery) },
                        enabled = state.memoryQuery.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn_search_rag")
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.know_rag_retrieve))
                    }
                }
            }
        }

        // ---- Retrieved context result ----
        state.assembledRagContext?.let { ctx ->
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    )
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(R.string.know_context_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            StatusBadge(
                                text = stringResource(
                                    R.string.know_context_chunks,
                                    ctx.retrievedChunks.size
                                ),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            StatusBadge(
                                text = stringResource(
                                    R.string.know_context_tokens,
                                    ctx.totalTokensEstimated
                                ),
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                        }
                        if (ctx.isTruncated) {
                            Spacer(modifier = Modifier.height(4.dp))
                            StatusBadge(
                                text = stringResource(R.string.know_context_truncated),
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        ctx.retrievedChunks.forEach { chunk ->
                            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                MetricBar(
                                    fraction = chunk.relevanceScore,
                                    label = chunk.chunk.documentTitle,
                                    valueText = stringResource(
                                        R.string.know_relevance,
                                        (chunk.relevanceScore * 100).toInt()
                                    )
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    StatusBadge(
                                        text = when (chunk.retrievalMode.name) {
                                            "SEMANTIC" -> stringResource(R.string.know_mode_semantic_full)
                                            "LEXICAL_FALLBACK" -> stringResource(R.string.know_mode_lexical_full)
                                            "HYBRID" -> stringResource(R.string.know_mode_hybrid_full)
                                            else -> chunk.retrievalMode.name
                                        },
                                        tint = MaterialTheme.colorScheme.outline
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = chunk.snippet,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // ---- Documents management ----
        item {
            SectionHeader(
                icon = Icons.Default.Description,
                title = stringResource(R.string.know_docs_title, state.knowledgeDocuments.size),
                subtitle = stringResource(R.string.know_docs_subtitle),
                trailing = {
                    TextButton(onClick = onIngest, modifier = Modifier.testTag("btn_open_ingest_dialog")) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.know_add_doc))
                    }
                }
            )
        }

        if (state.knowledgeDocuments.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Default.MenuBook,
                    title = stringResource(R.string.know_docs_empty_title),
                    hint = stringResource(R.string.know_docs_empty_hint)
                )
            }
        } else {
            items(state.knowledgeDocuments, key = { it.id }) { doc ->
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
                        Icon(
                            Icons.Default.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = doc.title,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.know_doc_meta, doc.totalChunks, doc.mimeType),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusBadge(
                            text = when (doc.persistenceState) {
                                KnowledgePersistenceState.PERSISTED ->
                                    stringResource(R.string.know_persist_saved)
                                KnowledgePersistenceState.PENDING ->
                                    stringResource(R.string.know_persist_pending)
                                KnowledgePersistenceState.FAILED ->
                                    stringResource(R.string.know_persist_failed)
                            },
                            tint = when (doc.persistenceState) {
                                KnowledgePersistenceState.PERSISTED -> MaterialTheme.colorScheme.tertiary
                                KnowledgePersistenceState.PENDING -> MaterialTheme.colorScheme.secondary
                                KnowledgePersistenceState.FAILED -> MaterialTheme.colorScheme.error
                            }
                        )
                        IconButton(
                            onClick = { onDeleteDoc(doc.id) },
                            modifier = Modifier.testTag("btn_delete_doc_${doc.id}")
                        ) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = stringResource(R.string.know_delete_doc_title),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}

// ---------------------------------------------------------------------------
// Tab 1 — Long-term memory
// ---------------------------------------------------------------------------

@Composable
private fun MemoryTab(
    state: KnowledgeViewModel.KnowledgeUiState,
    viewModel: KnowledgeViewModel
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            SectionHeader(
                icon = Icons.Default.Memory,
                title = stringResource(R.string.know_memory_title),
                subtitle = stringResource(R.string.know_memory_subtitle)
            )
        }

        // ---- Search ----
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
                Column(modifier = Modifier.padding(12.dp)) {
                    OutlinedTextField(
                        value = state.memoryQuery,
                        onValueChange = viewModel::updateMemoryQuery,
                        placeholder = { Text(stringResource(R.string.know_memory_search_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("input_memory_search")
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = viewModel::searchMemory,
                            enabled = state.memoryQuery.isNotBlank(),
                            modifier = Modifier.weight(1f).testTag("btn_search_memory")
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.know_memory_search))
                        }
                        OutlinedButton(
                            onClick = viewModel::refreshMemories,
                            modifier = Modifier.weight(1f).testTag("btn_refresh_memories")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.know_memory_refresh))
                        }
                    }
                    if (state.isSearchingMemory) {
                        BusyIndicator(stringResource(R.string.know_memory_searching))
                    }
                }
            }
        }

        // ---- Search results ----
        if (state.retrievedMemories.isNotEmpty()) {
            item {
                SectionHeader(
                    icon = Icons.Default.Search,
                    title = stringResource(R.string.know_memory_results, state.retrievedMemories.size)
                )
            }
            items(state.retrievedMemories, key = { it.entry.id }) { record ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                    )
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusBadge(
                                text = stringResource(
                                    R.string.know_relevance,
                                    (record.similarityScore * 100).toInt()
                                ),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            StatusBadge(
                                text = when (record.retrievalMode.name) {
                                    "SEMANTIC" -> stringResource(R.string.know_mode_semantic)
                                    "LEXICAL_FALLBACK" -> stringResource(R.string.know_mode_lexical)
                                    "HYBRID" -> stringResource(R.string.know_mode_hybrid)
                                    else -> record.retrievalMode.name
                                },
                                tint = MaterialTheme.colorScheme.outline
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = record.entry.content,
                            style = MaterialTheme.typography.bodySmall
                        )
                        record.degradedReason?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }
        }

        // ---- Add memory ----
        item {
            SectionHeader(
                icon = Icons.Default.Add,
                title = stringResource(R.string.know_add_memory_title)
            )
        }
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
                Column(modifier = Modifier.padding(12.dp)) {
                    OutlinedTextField(
                        value = state.newMemoryContent,
                        onValueChange = viewModel::updateNewMemoryContent,
                        placeholder = {
                            Text(stringResource(R.string.know_memory_input_hint))
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 72.dp)
                            .testTag("input_new_memory")
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = viewModel::addNewMemory,
                        enabled = state.newMemoryContent.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().testTag("btn_add_memory")
                    ) {
                        Text(stringResource(R.string.know_store_factual))
                    }
                }
            }
        }

        // ---- All memories browser ----
        item {
            SectionHeader(
                icon = Icons.Default.Memory,
                title = stringResource(R.string.know_all_memories, state.allMemories.size)
            )
        }
        if (state.allMemories.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Default.Memory,
                    title = stringResource(R.string.know_memory_empty_title),
                    hint = stringResource(R.string.know_memory_empty_hint)
                )
            }
        } else {
            items(state.allMemories, key = { it.id }) { memory ->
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
                                text = when (memory.type.name) {
                                    "PREFERENCE" -> stringResource(R.string.know_mem_type_preference)
                                    "FACTUAL_INSIGHT" -> stringResource(R.string.know_mem_type_factual)
                                    "CASE_EXAMPLE" -> stringResource(R.string.know_mem_type_case)
                                    "CONVERSATION_SUMMARY" -> stringResource(R.string.know_mem_type_summary)
                                    else -> memory.type.name
                                },
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = stringResource(
                                    R.string.know_confidence,
                                    (memory.confidence * 100).toInt()
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = memory.content,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}

// ---------------------------------------------------------------------------
// Tab 2 — Semantic engine
// ---------------------------------------------------------------------------

@Composable
private fun SemanticEngineTab(
    state: KnowledgeViewModel.KnowledgeUiState,
    viewModel: KnowledgeViewModel
) {
    // Refresh the honest provisioning flag whenever the tab is shown.
    LaunchedEffect(Unit) { viewModel.refreshSemanticModelStatus() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            SectionHeader(
                icon = Icons.Default.Psychology,
                title = stringResource(R.string.know_engine_title),
                subtitle = stringResource(R.string.know_engine_subtitle)
            )
        }
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.know_engine_status_label),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        if (state.semanticModelReady) {
                            StatusBadge(
                                stringResource(R.string.know_engine_ready),
                                MaterialTheme.colorScheme.tertiary
                            )
                        } else {
                            StatusBadge(
                                stringResource(R.string.know_engine_not_ready),
                                MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        // GAP-07 (ADR-4): honest claim — after the router seam,
                        // provisioning upgrades BOTH the knowledge (document)
                        // embedding path AND memory retrieval to real semantic
                        // vectors. Documents ingested BEFORE provisioning keep
                        // their lexical vectors (compatibility boundary) and
                        // score lexically; re-ingest to upgrade them.
                        text = stringResource(R.string.know_engine_explainer),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = viewModel::provisionLocalSemanticModel,
                        enabled = !state.isProvisioningSemanticModel && !state.semanticModelReady,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn_provision_semantic_model")
                    ) {
                        if (state.isProvisioningSemanticModel) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.know_engine_provisioning))
                        } else {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.know_engine_provision))
                        }
                    }
                }
            }
        }
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    InfoRow(
                        label = stringResource(R.string.know_engine_compat_label),
                        value = stringResource(R.string.know_engine_compat_value)
                    )
                    InfoRow(
                        label = stringResource(R.string.know_engine_run_label),
                        value = stringResource(R.string.know_engine_run_value)
                    )
                    InfoRow(
                        label = stringResource(R.string.know_engine_impact_label),
                        value = stringResource(R.string.know_engine_impact_value)
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Dialogs
// ---------------------------------------------------------------------------

@Composable
private fun IngestDocumentDialog(
    title: String,
    content: String,
    onTitleChange: (String) -> Unit,
    onContentChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.know_ingest_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = onTitleChange,
                    label = { Text(stringResource(R.string.know_ingest_title_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("input_doc_title")
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = onContentChange,
                    label = { Text(stringResource(R.string.know_ingest_content_label)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp)
                        .testTag("input_doc_content")
                )
                Text(
                    text = stringResource(R.string.know_ingest_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = title.isNotBlank() && content.isNotBlank()
            ) {
                Text(stringResource(R.string.know_ingest_confirm), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
