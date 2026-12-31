package com.example.presentation.ui.screens.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import com.example.R
import com.example.domain.core.network.NetworkPolicy
import com.example.domain.core.session.ChatMode
import com.example.domain.core.task.AutonomyPolicy
import com.example.presentation.state.ChatAdaptiveLayout
import com.example.presentation.state.Phase6SpacePolicy
import com.example.presentation.state.Phase6SpacePolicy.HeaderAction
import com.example.presentation.state.Phase6SpacePolicy.HeaderLayout
import com.example.presentation.ui.components.WorkspaceSwitcherMenu

/**
 * ============================================================================
 * ChatHeader — the UNIFIED STUDIO HEADER (Phase 6 §5.3 — P6-R03)
 * ============================================================================
 *
 * The shell's WorkspaceTopBar is not composed on the Studio route, so this is
 * the studio's only context surface: identity (session + workspace switcher +
 * project), context/policy, execution state, and the session and shell actions.
 *
 * Space is allocated by the pure [Phase6SpacePolicy] from the MEASURED width:
 *  - FOCUS (IME open / short column): one row;
 *  - INLINE (wide): one row including the context chips;
 *  - STACKED (phones): identity row + chips row.
 * Actions that do not fit move to an overflow menu under the SAME test tags —
 * nothing is dropped. btn_open_settings and btn_new_session are always visible.
 *
 * [shell] == null (previews, unit compositions): identity only, no switcher.
 */
@Composable
fun ChatHeader(
    sessionTitle: String?,
    projectName: String?,
    chatMode: ChatMode,
    selectedModelDisplayName: String?,
    activeAgentName: String?,
    networkPolicy: NetworkPolicy,
    autonomyPolicy: AutonomyPolicy,
    onOpenContext: () -> Unit,
    onOpenSettings: () -> Unit,
    onNewSession: () -> Unit,
    /** Null when the sessions list is already a pane (never duplicated). */
    onOpenSessions: (() -> Unit)?,
    modifier: Modifier = Modifier,
    shell: com.example.presentation.ui.components.StudioShellContext? = null,
    headerMode: ChatAdaptiveLayout.StudioHeaderMode = ChatAdaptiveLayout.StudioHeaderMode.FULL,
    isExecuting: Boolean = false,
    executionPhaseLabel: String? = null,
    /** While true the overflow menu must not take focus (it would close the IME). */
    imeVisible: Boolean = false
) {
    val focus = headerMode == ChatAdaptiveLayout.StudioHeaderMode.FOCUS
    val executingLabel = executionPhaseLabel?.takeIf { isExecuting }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .testTag("chat_header")
    ) {
        val widthDp = maxWidth.value.toInt()
        val layout = Phase6SpacePolicy.headerLayout(widthDp, focus)
        val showDrawer = shell?.showNavDrawerRecall == true
        val reservedDp = 16 +
            (if (showDrawer) Phase6SpacePolicy.ACTION_SLOT_DP else 0) +
            (if (layout == HeaderLayout.INLINE) INLINE_CHIPS_RESERVED_DP else 0) +
            (if (layout == HeaderLayout.FOCUS && executingLabel != null) SPINNER_SLOT_DP else 0)

        val wanted = buildSet {
            add(HeaderAction.NEW_SESSION)
            if (onOpenSessions != null) add(HeaderAction.SESSIONS)
            if (shell != null) {
                if (shell.showSecondaryPanelRecall) add(HeaderAction.PANEL)
                if (layout != HeaderLayout.STACKED) add(HeaderAction.SETTINGS)
                if (layout == HeaderLayout.FOCUS) {
                    add(HeaderAction.CONTEXT)
                    add(HeaderAction.POLICY)
                }
            }
        }
        val plan = Phase6SpacePolicy.planActions(widthDp, reservedDp, wanted)
        val contextIcon =
            if (chatMode == ChatMode.AGENT) Icons.Default.Psychology else Icons.Default.AutoAwesome

        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (shell != null && showDrawer) {
                    com.example.presentation.ui.shell.NavDrawerRecallButton(onOpen = shell.onOpenNavDrawer)
                }
                HeaderIdentity(
                    sessionTitle = sessionTitle,
                    projectName = if (shell != null) shell.projectName else projectName,
                    shell = shell,
                    modifier = Modifier.weight(1f)
                )
                if (layout == HeaderLayout.FOCUS && executingLabel != null) {
                    ExecutionSpinner(executingLabel)
                }
                if (layout == HeaderLayout.INLINE) {
                    if (executingLabel != null) {
                        ExecutionStatus(executingLabel, Modifier.widthIn(max = 120.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    ContextChip(
                        icon = contextIcon,
                        text = contextChipLabel(chatMode, selectedModelDisplayName, activeAgentName),
                        onClick = onOpenContext,
                        modifier = Modifier.widthIn(max = 180.dp).testTag("chip_conversation_context")
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    ContextChip(
                        icon = Icons.Default.Tune,
                        text = policySummaryLabel(networkPolicy, autonomyPolicy),
                        onClick = onOpenSettings,
                        modifier = Modifier.widthIn(max = 180.dp).testTag("chip_advanced_summary")
                    )
                }

                var overflowOpen by remember { mutableStateOf(false) }
                val onAction: (HeaderAction) -> Unit = { action ->
                    when (action) {
                        HeaderAction.CONTEXT -> onOpenContext()
                        HeaderAction.POLICY -> onOpenSettings()
                        HeaderAction.SESSIONS -> onOpenSessions?.invoke()
                        HeaderAction.PANEL -> shell?.onOpenSecondaryPanel?.invoke()
                        HeaderAction.SETTINGS -> shell?.onOpenSettings?.invoke()
                        HeaderAction.NEW_SESSION -> onNewSession()
                    }
                }
                plan.inline.forEach { action ->
                    if (action == HeaderAction.PANEL && shell != null) {
                        com.example.presentation.ui.shell.SecondaryPanelRecallButton(
                            onOpen = shell.onOpenSecondaryPanel
                        )
                    } else {
                        IconButton(
                            onClick = { onAction(action) },
                            modifier = Modifier.testTag(action.tag)
                        ) {
                            Icon(
                                action.icon(contextIcon),
                                contentDescription = stringResource(action.labelRes),
                                tint = if (action == HeaderAction.NEW_SESSION) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (plan.overflow.isNotEmpty() || shell?.onOpenTerminal != null) {
                    Box {
                        IconButton(
                            onClick = { overflowOpen = true },
                            modifier = Modifier.testTag("btn_header_overflow")
                        ) {
                            Icon(
                                Icons.Default.MoreVert,
                                contentDescription = stringResource(R.string.chat_header_more_cd),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        DropdownMenu(
                            expanded = overflowOpen,
                            onDismissRequest = { overflowOpen = false },
                            properties = PopupProperties(focusable = !imeVisible)
                        ) {
                            plan.overflow.forEach { action ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(action.labelRes)) },
                                    leadingIcon = { Icon(action.icon(contextIcon), contentDescription = null) },
                                    onClick = {
                                        overflowOpen = false
                                        onAction(action)
                                    },
                                    modifier = Modifier.testTag(action.tag)
                                )
                            }
                            shell?.onOpenTerminal?.let { openTerminal ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.ext_mcp_terminal)) },
                                    onClick = {
                                        overflowOpen = false
                                        openTerminal()
                                    },
                                    modifier = Modifier.testTag("menu_open_terminal")
                                )
                            }
                        }
                    }
                }
            }

            if (layout == HeaderLayout.STACKED) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Only the two chips are weighted: a short label hands its
                    // spare width back instead of a fixed quarter share each.
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ContextChip(
                            icon = contextIcon,
                            text = contextChipLabel(chatMode, selectedModelDisplayName, activeAgentName),
                            onClick = onOpenContext,
                            modifier = Modifier.weight(1f, fill = false).testTag("chip_conversation_context")
                        )
                        ContextChip(
                            icon = Icons.Default.Tune,
                            text = policySummaryLabel(networkPolicy, autonomyPolicy),
                            onClick = onOpenSettings,
                            modifier = Modifier.weight(1f, fill = false).testTag("chip_advanced_summary")
                        )
                    }
                    // One status slot: the live phase replaces the LLM count,
                    // so starting a run never pushes the timeline down.
                    val statusModifier = Modifier.padding(start = 8.dp).widthIn(max = (widthDp * 0.3f).dp)
                    if (executingLabel != null) {
                        ExecutionStatus(executingLabel, statusModifier)
                    } else if (shell != null && widthDp >= 360) {
                        Text(
                            text = if (shell.activeLlmCount > 0) {
                                stringResource(R.string.chat_header_status_llm, shell.activeLlmCount)
                            } else {
                                stringResource(R.string.chat_header_status_none)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (shell.activeLlmCount > 0) MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = statusModifier
                        )
                    }
                    if (shell != null) {
                        IconButton(
                            onClick = shell.onOpenSettings,
                            modifier = Modifier.testTag("btn_open_settings")
                        ) {
                            Icon(
                                Icons.Default.Settings,
                                contentDescription = stringResource(R.string.shell_settings_cd),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Chips (2 x 180dp) reserved in the INLINE layout. */
private const val INLINE_CHIPS_RESERVED_DP = 368
private const val SPINNER_SLOT_DP = 24

private val HeaderAction.tag: String
    get() = when (this) {
        HeaderAction.CONTEXT -> "btn_focus_context"
        HeaderAction.POLICY -> "btn_focus_policy"
        HeaderAction.SESSIONS -> "btn_open_sessions"
        HeaderAction.PANEL -> "btn_open_secondary_panel"
        HeaderAction.SETTINGS -> "btn_open_settings"
        HeaderAction.NEW_SESSION -> "btn_new_session"
    }

private val HeaderAction.labelRes: Int
    get() = when (this) {
        HeaderAction.CONTEXT -> R.string.chat_header_context_cd
        HeaderAction.POLICY -> R.string.chat_header_policy_cd
        HeaderAction.SESSIONS -> R.string.chat_header_browse_sessions_cd
        HeaderAction.PANEL -> R.string.secondary_panel_open
        HeaderAction.SETTINGS -> R.string.shell_settings_cd
        HeaderAction.NEW_SESSION -> R.string.chat_header_new_session_cd
    }

private fun HeaderAction.icon(contextIcon: ImageVector): ImageVector = when (this) {
    HeaderAction.CONTEXT -> contextIcon
    HeaderAction.POLICY -> Icons.Default.Tune
    HeaderAction.SESSIONS -> Icons.Default.AccountTree
    HeaderAction.PANEL -> Icons.Default.Workspaces
    HeaderAction.SETTINGS -> Icons.Default.Settings
    HeaderAction.NEW_SESSION -> Icons.Default.Add
}

/**
 * Session title over "workspace ▾ › project". The whole two-line block is the
 * workspace switcher's anchor: full identity width and a 48dp touch target.
 */
@Composable
private fun HeaderIdentity(
    sessionTitle: String?,
    projectName: String?,
    shell: com.example.presentation.ui.components.StudioShellContext?,
    modifier: Modifier = Modifier
) {
    val content: @Composable () -> Unit = {
        Column {
            Text(
                text = sessionTitle ?: stringResource(R.string.chat_header_new_conversation),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("header_session_title")
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (shell != null) {
                    Text(
                        text = shell.workspaceName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Icon(
                        Icons.Default.ArrowDropDown,
                        contentDescription = stringResource(R.string.shell_workspace_switcher_cd),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
                projectName?.takeIf { it.isNotBlank() }?.let { project ->
                    if (shell != null) {
                        Text(
                            text = " › ",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = project,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).testTag("header_project_name")
                    )
                }
            }
        }
    }
    if (shell != null) {
        WorkspaceSwitcherMenu(
            allWorkspaces = shell.allWorkspaces,
            activeWorkspaceId = shell.activeWorkspaceId,
            onSwitchWorkspace = shell.onSwitchWorkspace,
            onCreateWorkspace = shell.onCreateWorkspace,
            modifier = modifier.heightIn(min = 48.dp),
            anchor = content
        )
    } else {
        Box(modifier = modifier) { content() }
    }
}

/** The live phase with its spinner (hidden when idle by the caller). */
@Composable
private fun ExecutionStatus(label: String, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.testTag("header_execution_indicator")
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(12.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** FOCUS: the spinner alone; the phase stays readable to accessibility. */
@Composable
private fun ExecutionSpinner(label: String) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(SPINNER_SLOT_DP.dp)
            .semantics(mergeDescendants = true) { contentDescription = label }
            .testTag("header_execution_indicator")
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(14.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

/**
 * §7: the compact mode/model/agent selection summary — "الوكيل: X" or
 * "محادثة سريعة • النموذج: Y" (exact model when pinned, honest AUTO label
 * when the decision layer picks). In AGENT mode the model stays an internal
 * binding of the agent's execution — showing the AGENT summary keeps state
 * and UI consistent instead of hiding the whole context.
 */
@Composable
internal fun contextChipLabel(
    chatMode: ChatMode,
    selectedModelDisplayName: String?,
    activeAgentName: String?
): String = when (chatMode) {
    ChatMode.QUICK_CHAT ->
        stringResource(
            R.string.chat_header_context_quick_chat,
            selectedModelDisplayName ?: stringResource(R.string.chat_header_model_auto)
        )
    ChatMode.AGENT ->
        stringResource(
            R.string.chat_header_context_agent,
            activeAgentName ?: stringResource(R.string.chat_header_agent_unspecified)
        )
}

/**
 * §6: the advanced-controls summary — the network and autonomy scopes stay
 * SEPARATE labels (the backend treats them as different inputs; the summary
 * must not merge them into one policy-looking value).
 */
internal fun policySummaryLabel(networkPolicy: NetworkPolicy, autonomyPolicy: AutonomyPolicy): String {
    val network = networkPolicy.displayName.substringBefore(" (")
    val autonomy = autonomyPolicy.displayName.substringBefore(" (")
    return "$network • $autonomy"
}

/** A compact one-line context chip that opens its owning sheet. */
@Composable
private fun ContextChip(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .size(20.dp)
                    .background(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        androidx.compose.foundation.shape.CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(12.dp)
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                // F-15 (responsive): the label yields — the trailing arrow
                // and its spacers are reserved first, then the label
                // ellipsizes into whatever width remains.
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(modifier = Modifier.width(2.dp))
            Icon(
                Icons.Default.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}
