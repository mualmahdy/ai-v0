package com.example.presentation.ui.screens.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Healing
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.presentation.ui.navigation.WorkspaceRoutes
import com.example.presentation.viewmodel.MainViewModel
import com.example.presentation.viewmodel.ProvidersViewModel

/**
 * ============================================================================
 * DashboardScreen — "المزيد": the FIVE-HUB capability deck
 * (Phase 6 §4 — Five Hubs Information Architecture)
 * ============================================================================
 *
 * D-15 kept "More" in three groups and deferred the five-hub model to a
 * Phase-6 review; the Phase-6 contract ratifies the five functional hubs
 * (owner order, §4.2). More stays THE fifth top-level destination — the
 * hubs are a classification/discovery surface, never a sixth destination
 * and never a new navigation graph:
 *
 *  1. المعرفة والملفات (Knowledge & Files): Explorer / Knowledge / Files
 *  2. الذكاء والموارد (Intelligence & Resources): Providers / Decision /
 *     Radar / Extensions — the two radars stay functionally separate
 *  3. الحوكمة والاستخدام (Governance & Usage): Governance / Budget / Tasks
 *  4. المراقبة والنظام (Monitoring & System): Health / the Activity
 *     SHORTCUT (the existing top-level destination, reused — not a second
 *     Activity screen)
 *  5. إعدادات التطبيق (App Settings): Settings
 *
 * Budget gains its real entry over the EXISTING `budget` route (the feature
 * existed with no discovery path). The Activity shortcut navigates through
 * the same coordinator entry — `isTopLevel("activity")` routes it to the
 * tab switch, so the back stack is untouched.
 *
 * Discovery (contract §4.4/§4.5): a page header with a one-line functional
 * description, a LOCAL search that filters only the entries' names and
 * descriptions (no backend, no smart search), hub headers carrying the REAL
 * entry count of that hub (never a fake badge), and compact full-width
 * touch rows instead of competing giant cards.
 */
@Composable
fun DashboardScreen(
    viewModel: MainViewModel,
    // ADR-6 slice 5: the provider stats (registered providers, enabled /
    // registered resources) read the providers feature VM — their owner.
    providersViewModel: ProvidersViewModel,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val providersState by providersViewModel.state.collectAsState()

    val activeResourceCount = providersState.materializedResources.count {
        it.lifecycleState.name == "ENABLED"
    }

    // The LOCAL capability search (§4.4): filters entry names/descriptions
    // only; survives scroll and recomposition as user state.
    var searchQuery by rememberSaveable { mutableStateOf("") }
    // With the keyboard up the page head and stats yield their height to results.
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val focusManager = LocalFocusManager.current

    Column(modifier = modifier.testTag("dashboard_screen")) {
        // ---- Page head: the More title + its functional description ----
        // (§4.4: the shell already carries the workspace context — this
        // header never repeats it.)
        if (!imeVisible) Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 4.dp)
        ) {
            Text(
                text = stringResource(R.string.more_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("more_page_title")
            )
            Text(
                text = stringResource(R.string.more_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("more_page_subtitle")
            )
        }

        // ---- Local search over the visible entries only (§4.4) ----
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            singleLine = true,
            placeholder = { Text(stringResource(R.string.more_search_hint)) },
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
            trailingIcon = if (searchQuery.isEmpty()) null else {
                {
                    IconButton(
                        onClick = { searchQuery = "" },
                        modifier = Modifier.testTag("more_search_clear")
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = stringResource(R.string.more_search_clear_cd)
                        )
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .testTag("more_search_field")
        )

        // ---- Live system status (evidence-derived) ----
        if (!imeVisible) Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DashboardStat(
                icon = Icons.Default.Dns,
                value = stringResource(R.string.more_stats_providers, providersState.generalizedProviders.size),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
                tag = "more_stat_providers"
            )
            DashboardStat(
                icon = Icons.Default.Verified,
                value = stringResource(R.string.more_stats_enabled, activeResourceCount),
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.weight(1f),
                tag = "more_stat_enabled"
            )
            DashboardStat(
                icon = Icons.Default.AutoAwesome,
                value = stringResource(R.string.more_stats_registered, providersState.materializedResources.size),
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.weight(1f),
                tag = "more_stat_registered"
            )
        }

        // The LOCALIZED hubs: the local search (§4.4) matches what the user
        // READS — the locale-resolved title/description — plus the route id
        // for technical names. Resolution happens in THIS composable body
        // (the grid DSL below is not a composable context).
        val capabilityHubs = capabilityHubs().map { hub ->
            LocalizedHub(
                hub = hub,
                title = stringResource(hub.titleRes),
                hint = stringResource(hub.hintRes),
                entries = hub.entries.map { entry ->
                    LocalizedEntry(
                        entry = entry,
                        title = stringResource(entry.titleRes),
                        description = stringResource(entry.descriptionRes)
                    )
                }
            )
        }
        val anyMatches = capabilityHubs.any { hub -> hub.entries.any { it.matches(searchQuery) } }

        LazyVerticalGrid(
            // §4.4: compact = full-width touch rows; medium/expanded may use
            // two columns when each entry keeps a comfortable text width.
            // Adaptive(220dp) collapses to ONE column at 320dp (the pinned
            // CI panel reality) and widens to two from ~460dp of content.
            columns = GridCells.Adaptive(minSize = 220.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                horizontal = 16.dp, vertical = 6.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            // The scrollable itself is tagged: the journey/UI suites address
            // THE GRID for programmatic scroll (performScrollToNode walks the
            // lazy axis step by step — no fling physics, no composition gap).
            modifier = Modifier.fillMaxSize().imePadding().testTag("more_grid")
        ) {
            capabilityHubs.forEach { hub ->
                val visibleEntries = hub.entries.filter { it.matches(searchQuery) }
                if (visibleEntries.isEmpty()) return@forEach

                item(span = { GridItemSpan(maxLineSpan) }, key = "hub_${hub.hub.tag}") {
                    GroupHeader(
                        icon = hub.hub.icon,
                        title = hub.title,
                        hint = hub.hint,
                        // §4.4: the hub header reads its REAL entry count —
                        // never a fabricated badge.
                        count = visibleEntries.size,
                        tag = hub.hub.tag
                    )
                }
                items(visibleEntries, key = { it.entry.route }) { entry ->
                    SectionRow(
                        entry = entry,
                        onClick = { onNavigate(entry.entry.route) }
                    )
                }
            }

            if (!anyMatches && searchQuery.isNotBlank()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "search_empty") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("more_search_empty"),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    ) {
                        Text(
                            text = stringResource(R.string.more_search_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * The five-hub capability taxonomy (§4.2 — the ratified distribution).
 * Routes/icons/tags of the eleven existing entries are UNCHANGED; Budget
 * gains its entry over the existing route, and the Activity shortcut reuses
 * the existing top-level destination id.
 */
private data class CapabilityHub(
    val tag: String,
    val icon: ImageVector,
    val titleRes: Int,
    val hintRes: Int,
    val entries: List<DashboardEntry>
)

private data class DashboardEntry(
    val route: String,
    val icon: ImageVector,
    val titleRes: Int,
    val descriptionRes: Int,
    val tag: String
)

private fun capabilityHubs(): List<CapabilityHub> = listOf(
    CapabilityHub(
        tag = "more_group_knowledge_files",
        icon = Icons.Default.MenuBook,
        titleRes = R.string.more_group_knowledge_files,
        hintRes = R.string.more_group_knowledge_files_hint,
        entries = listOf(
            DashboardEntry(WorkspaceRoutes.EXPLORER, Icons.Default.Explore, R.string.more_explorer_title, R.string.more_explorer_desc, "more_tab_explorer"),
            DashboardEntry(WorkspaceRoutes.KNOWLEDGE, Icons.Default.MenuBook, R.string.more_knowledge_title, R.string.more_knowledge_desc, "more_tab_knowledge"),
            DashboardEntry(WorkspaceRoutes.FILES, Icons.AutoMirrored.Filled.InsertDriveFile, R.string.more_files_title, R.string.more_files_desc, "more_tab_files")
        )
    ),
    CapabilityHub(
        tag = "more_group_intelligence_resources",
        icon = Icons.Default.Dns,
        titleRes = R.string.more_group_intelligence_resources,
        hintRes = R.string.more_group_intelligence_resources_hint,
        entries = listOf(
            DashboardEntry(WorkspaceRoutes.PROVIDERS, Icons.Default.Dns, R.string.more_providers_title, R.string.more_providers_desc, "more_tab_providers"),
            DashboardEntry(WorkspaceRoutes.DECISION, Icons.Default.AutoAwesome, R.string.more_decision_title, R.string.more_decision_desc, "more_tab_decision"),
            DashboardEntry(WorkspaceRoutes.RADAR, Icons.Default.Radar, R.string.more_radar_title, R.string.more_radar_desc, "more_tab_radar"),
            DashboardEntry(WorkspaceRoutes.EXTENSIONS, Icons.Default.Extension, R.string.more_extensions_title, R.string.more_extensions_desc, "more_tab_extensions")
        )
    ),
    CapabilityHub(
        tag = "more_group_governance_usage",
        icon = Icons.Default.Verified,
        titleRes = R.string.more_group_governance_usage,
        hintRes = R.string.more_group_governance_usage_hint,
        entries = listOf(
            DashboardEntry(WorkspaceRoutes.GOVERNANCE, Icons.Default.Verified, R.string.more_governance_title, R.string.more_governance_desc, "more_tab_governance"),
            DashboardEntry(WorkspaceRoutes.BUDGET, Icons.Default.Savings, R.string.more_budget_title, R.string.more_budget_desc, "more_tab_budget"),
            DashboardEntry(WorkspaceRoutes.TASKS, Icons.Default.AccountTree, R.string.more_tasks_title, R.string.more_tasks_desc, "more_tab_tasks")
        )
    ),
    CapabilityHub(
        tag = "more_group_monitoring_system",
        icon = Icons.Default.Healing,
        titleRes = R.string.more_group_monitoring_system,
        hintRes = R.string.more_group_monitoring_system_hint,
        entries = listOf(
            DashboardEntry(WorkspaceRoutes.HEALTH, Icons.Default.Healing, R.string.more_health_title, R.string.more_health_desc, "more_tab_health"),
            // §4.3: the Activity SHORTCUT — the existing top-level
            // destination id, marked as a shortcut. onNavigate routes it
            // through the coordinator's top-level path (tab switch with
            // saved state) — never a second Activity screen.
            DashboardEntry(WorkspaceRoutes.ACTIVITY, Icons.Default.NotificationsActive, R.string.more_activity_shortcut_title, R.string.more_activity_shortcut_desc, "more_tab_activity_shortcut")
        )
    ),
    CapabilityHub(
        tag = "more_group_app_settings",
        icon = Icons.Default.Settings,
        titleRes = R.string.more_group_app_settings,
        hintRes = R.string.more_group_app_settings_hint,
        entries = listOf(
            DashboardEntry(WorkspaceRoutes.SETTINGS, Icons.Default.Settings, R.string.more_settings_title, R.string.more_settings_desc, "more_tab_settings")
        )
    )
)

/** A hub with its locale-resolved header strings (§4.4 local search). */
private data class LocalizedHub(
    val hub: CapabilityHub,
    val title: String,
    val hint: String,
    val entries: List<LocalizedEntry>
)

/** An entry with its locale-resolved title/description (§4.4 local search). */
private data class LocalizedEntry(
    val entry: DashboardEntry,
    val title: String,
    val description: String
)

/** Does this entry match the local capability search (title/description)? */
private fun LocalizedEntry.matches(query: String): Boolean {
    if (query.isBlank()) return true
    val needle = query.trim()
    return title.contains(needle, ignoreCase = true) ||
        description.contains(needle, ignoreCase = true) ||
        entry.route.contains(needle, ignoreCase = true)
}

@Composable
private fun GroupHeader(
    icon: ImageVector,
    title: String,
    hint: String,
    count: Int,
    tag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 2.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        // The hub's REAL entry count (§4.4) — a plain number chip, never a
        // fabricated badge. Announced to accessibility as a full sentence.
        val countDescription = stringResource(R.string.more_group_count_cd, count)
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
            modifier = Modifier.semantics { contentDescription = countDescription }
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun DashboardStat(
    icon: ImageVector,
    value: String,
    tint: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
    tag: String
) {
    // A status line, not a hero card: the capability list is the content.
    Surface(
        modifier = modifier.testTag(tag),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = tint,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * §4.4: the compact touch row — icon + title + one-line description + a
 * directional affordance. Full row is the touch target (≥48dp); the icon
 * circle gives the visual rhythm the old giant cards carried without
 * consuming a card height per entry.
 */
@Composable
private fun SectionRow(
    entry: LocalizedEntry,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(entry.entry.tag),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    entry.entry.icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = entry.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
