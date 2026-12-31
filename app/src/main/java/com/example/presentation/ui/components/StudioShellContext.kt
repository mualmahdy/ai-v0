package com.example.presentation.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R

/**
 * ============================================================================
 * StudioShellContext — the shell facts the UNIFIED STUDIO HEADER needs
 * (Phase 6 §5.3 — one header, no second switcher implementation)
 * ============================================================================
 *
 * MainAppScreen owns the workspace switcher facts (WorkspaceRuntimeService
 * through MainViewModel), the drawer/panel recalls and the app-settings
 * route. The Studio destination renders its OWN unified header (the shell's
 * WorkspaceTopBar is not composed on the studio route — the two-full-bars
 * stacking was P6-R03), so the shell hands its facts DOWN as VALUE + LAMBDA
 * (§9.1: no shared mutable state, no cross-VM dependency). `null` = the
 * composition has no shell facts (unit tests / previews) and the header
 * honestly degrades to its identity-only form.
 */
data class StudioShellContext(
    /** The active workspace's display name (the switcher's anchor). */
    val workspaceName: String,
    /** The active workspace id (dropdown selection). */
    val activeWorkspaceId: String?,
    /** The REAL active project name for the breadcrumb (D-02 mirror). */
    val projectName: String?,
    /** All workspaces as (name, id) — the switcher list. */
    val allWorkspaces: List<Pair<String, String>>,
    /** Live evidence counts for the status chip. */
    val activeLlmCount: Int,
    val activeResourceCount: Int,
    /** The drawer recall renders exactly when the primary nav is a drawer. */
    val showNavDrawerRecall: Boolean,
    val showSecondaryPanelRecall: Boolean,
    val onSwitchWorkspace: (String) -> Unit,
    val onCreateWorkspace: () -> Unit,
    /** The app Settings ROUTE (a secondary destination push). */
    val onOpenSettings: () -> Unit,
    val onOpenNavDrawer: () -> Unit,
    val onOpenSecondaryPanel: () -> Unit,
    /** Opens the sandbox terminal; null hides the entry. */
    val onOpenTerminal: (() -> Unit)? = null
)

/**
 * ============================================================================
 * WorkspaceSwitcherMenu — THE one switcher implementation
 * ============================================================================
 *
 * PHASE 6 (§5.3 "لا يسمح بإنشاء نسخة ثانية من Workspace switcher"): the
 * dropdown that used to live inline in MainAppScreen's WorkspaceTopBar is
 * extracted VERBATIM (same items, same `workspace_switcher` /
 * `workspace_option_$id` tags, same selected-label semantics) so the shell's
 * top bar and the Studio's unified header host the SAME mechanism — one
 * implementation, two hosts.
 *
 * The host provides the ANCHOR composable (the shell's bar shows the avatar +
 * two-line column; the Studio header shows the compact breadcrumb) — the
 * menu, its items and its state are this component's.
 */
@Composable
fun WorkspaceSwitcherMenu(
    allWorkspaces: List<Pair<String, String>>,
    activeWorkspaceId: String?,
    onSwitchWorkspace: (String) -> Unit,
    onCreateWorkspace: () -> Unit,
    modifier: Modifier = Modifier,
    anchor: @Composable () -> Unit
) {
    var switcherOpen by remember { mutableStateOf(false) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clickable { switcherOpen = true }
            .testTag("workspace_switcher")
    ) {
        anchor()
        DropdownMenu(
            expanded = switcherOpen,
            onDismissRequest = { switcherOpen = false }
        ) {
            allWorkspaces.forEach { (name, id) ->
                val selected = id == activeWorkspaceId
                val selectedLabel = stringResource(R.string.ws_switcher_selected)
                DropdownMenuItem(
                    text = {
                        // PHASE 5 (P5-F4 §4.4.A): the active workspace is
                        // marked by TEXT and a check glyph (never colour
                        // alone) and exposes its selection to accessibility
                        // services. No execution indicator.
                        WorkspaceSwitcherOptionLabel(
                            name = name,
                            selected = selected,
                            selectedLabel = selectedLabel
                        )
                    },
                    onClick = {
                        onSwitchWorkspace(id)
                        switcherOpen = false
                    },
                    modifier = Modifier.testTag("workspace_option_$id")
                )
            }
            DropdownMenuItem(
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.shell_create_workspace),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                onClick = {
                    onCreateWorkspace()
                    switcherOpen = false
                }
            )
        }
    }
}

/** The shell top bar's anchor: avatar + two-line identity column. */
@Composable
fun WorkspaceSwitcherTopBarAnchor(workspaceName: String, projectSubtitle: String) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .background(
                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                androidx.compose.foundation.shape.CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Default.Psychology,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
    }
    Spacer(modifier = Modifier.width(8.dp))
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = workspaceName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
            )
            Icon(
                Icons.Default.ArrowDropDown,
                contentDescription = stringResource(R.string.shell_workspace_switcher_cd),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            text = projectSubtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
