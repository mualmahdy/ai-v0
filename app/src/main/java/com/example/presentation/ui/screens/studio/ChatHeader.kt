package com.example.presentation.ui.screens.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.core.network.NetworkPolicy
import com.example.domain.core.session.ChatMode
import com.example.domain.core.task.AutonomyPolicy
import com.example.presentation.state.ChatAdaptiveLayout
import com.example.presentation.ui.components.WorkspaceSwitcherMenu

/**
 * ============================================================================
 * ChatHeader — the UNIFIED STUDIO HEADER (Phase 6 §5.3 — P6-R03)
 * ============================================================================
 *
 * The shell's WorkspaceTopBar is NOT composed on the Studio route (one header
 * instead of two stacked full bars). This header IS the studio's single
 * context surface, carrying:
 *
 *  - the workspace identity + the REAL switcher (the shell's one
 *    implementation handed down as [shell] — never a second switcher);
 *  - the breadcrumb: workspace → project → the live session (or the honest
 *    "new conversation" state);
 *  - ONE compact context chip (mode + model, or the agent) and ONE policy
 *    summary chip (network ≠ autonomy — the scopes stay separate);
 *  - the live EXECUTION indicator while the assistant works;
 *  - the session actions (new session; sessions browser only where the
 *    sessions surface is a sheet — panes show the list, no duplication);
 *  - the app-settings route and the live evidence status, both reachable
 *    in FULL mode.
 *
 * COMPACT FOCUS MODE (§5.3 / §8.3): when the IME is open or the chat
 * column's measured height is short, the header collapses to ONE line —
 * short breadcrumb + context/policy as ICON buttons + the execution
 * indicator + the app-settings ROUTE gear (its journey-stable
 * btn_open_settings tag — the device suites drive studio→settings WITH
 * THE IME OPEN at 320dp). No function is deleted: the chips' sheets stay
 * one tap away and every collapsed affordance returns when the mode lifts
 * (the mode resolver is the pure [ChatAdaptiveLayout.studioHeaderModeFor]).
 * The ONE deferred affordance in the collapsed line is the sessions-browse
 * icon (btn_open_sessions — it returns when the mode lifts; the sessions
 * list is a pane at medium+ widths, and new-session stays one tap away).
 *
 * Degraded composition ([shell] == null — previews, unit compositions):
 * the header renders its identity row honestly (session + project) without
 * the switcher rather than fabricating a workspace list.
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
    /**
     * §19 (Task 2): the sessions browse button exists ONLY at compact width
     * (medium+ show the sessions PANE — the same control is never duplicated).
     * Null = the button is not composed at all.
     */
    onOpenSessions: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /**
     * PHASE 6: the shell facts (workspace identity, switcher, status,
     * recalls, app-settings route) — null = the degraded identity-only form.
     */
    shell: com.example.presentation.ui.components.StudioShellContext? = null,
    /**
     * PHASE 6 (§8.3): FULL (two lines) or FOCUS (one line) — resolved by
     * the PURE policy [ChatAdaptiveLayout.studioHeaderModeFor] from the
     * REAL IME inset + measured column height.
     */
    headerMode: ChatAdaptiveLayout.StudioHeaderMode = ChatAdaptiveLayout.StudioHeaderMode.FULL,
    /**
     * UI POLISH §6: the live execution indicator — composed only while an
     * execution is running (the honest phase label; null = idle/hidden).
     */
    isExecuting: Boolean = false,
    executionPhaseLabel: String? = null
) {
    val focus = headerMode == ChatAdaptiveLayout.StudioHeaderMode.FOCUS

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("chat_header")
    ) {
        // ---- Row 1: identity + the session actions ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (shell != null) {
                // The drawer recall (§2.1) — composed exactly when the
                // primary navigation renders in the drawer family.
                if (shell.showNavDrawerRecall) {
                    com.example.presentation.ui.shell.NavDrawerRecallButton(onOpen = shell.onOpenNavDrawer)
                }
                // The ONE workspace switcher (§5.3): the shell's shared
                // menu with the STUDIO's compact anchor. Full identity is
                // one tap away (the dropdown) — the name itself may be
                // ellipsized at narrow widths but never silently hidden.
                WorkspaceSwitcherMenu(
                    allWorkspaces = shell.allWorkspaces,
                    activeWorkspaceId = shell.activeWorkspaceId,
                    onSwitchWorkspace = shell.onSwitchWorkspace,
                    onCreateWorkspace = shell.onCreateWorkspace,
                    anchor = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = shell.workspaceName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurface,
                                // FOCUS (§8.3) tightens the ellipsis budget so
                                // the one-line header keeps every ACTION icon
                                // on-screen at 320dp — the identity stays
                                // (ellipsized, never hidden), FULL restores
                                // the full-name budget.
                                modifier = Modifier.widthIn(
                                    max = if (focus) 56.dp else 132.dp
                                )
                            )
                            Icon(
                                Icons.Default.ArrowDropDown,
                                contentDescription = stringResource(R.string.shell_workspace_switcher_cd),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                )
                Spacer(modifier = Modifier.width(6.dp))
                // The breadcrumb tail: project › session (the workspace
                // already led the line; the session is the live identity).
                Column(modifier = Modifier.weight(1f)) {
                    shell.projectName?.takeIf { it.isNotBlank() }?.let { project ->
                        Text(
                            text = project,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("header_project_name")
                        )
                    }
                    Text(
                        text = sessionTitle ?: stringResource(R.string.chat_header_new_conversation),
                        style = if (focus) MaterialTheme.typography.labelMedium
                        else MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("header_session_title")
                    )
                }
            } else {
                // Degraded composition: the identity-only line (the
                // pre-Phase-6 semantics — no fabricated shell facts).
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = sessionTitle ?: stringResource(R.string.chat_header_new_conversation),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    projectName?.takeIf { it.isNotBlank() }?.let { project ->
                        Text(
                            text = project,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("header_project_name")
                        )
                    }
                }
            }
            // The live execution indicator lives at the identity row's END in
            // FOCUS mode (§5.3: breadcrumb + context + indicator on one line)
            // and at the context row's end in FULL mode.
            if (focus) {
                ExecutionIndicator(
                    isExecuting = isExecuting,
                    executionPhaseLabel = executionPhaseLabel,
                    compact = true
                )
                if (shell != null) {
                    // FOCUS (§5.3): the context + policy surfaces become
                    // icon buttons — same sheets, one line, nothing deleted.
                    ContextIconButton(
                        icon = if (chatMode == ChatMode.AGENT) Icons.Default.Psychology else Icons.Default.AutoAwesome,
                        contentDescription = stringResource(R.string.chat_header_context_cd),
                        onClick = onOpenContext,
                        tag = "btn_focus_context"
                    )
                    // The policy/controls SHEET (the Tune affordance — the
                    // FULL row's chip_advanced_summary collapsed to an icon).
                    ContextIconButton(
                        icon = Icons.Default.Tune,
                        contentDescription = stringResource(R.string.chat_header_policy_cd),
                        onClick = onOpenSettings,
                        tag = "btn_focus_policy"
                    )
                    // The app-settings ROUTE keeps its ONE journey-stable
                    // tag in BOTH modes (btn_open_settings — the device/JVM
                    // journey suites' studio→settings contract, driven WITH
                    // THE IME OPEN at 320dp): FULL shows the gear at row 2's
                    // end, FOCUS shows it in the single identity line. Same
                    // action, same identity, never lost.
                    IconButton(
                        onClick = shell.onOpenSettings,
                        modifier = Modifier.testTag("btn_open_settings")
                    ) {
                        Icon(
                            Icons.Default.Settings,
                            contentDescription = stringResource(R.string.shell_settings_cd),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else {
                    onOpenSessions?.let { openSessions ->
                        IconButton(onClick = openSessions, modifier = Modifier.testTag("btn_open_sessions")) {
                            Icon(
                                Icons.Default.AccountTree,
                                contentDescription = stringResource(R.string.chat_header_browse_sessions_cd),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                IconButton(onClick = onNewSession, modifier = Modifier.testTag("btn_new_session")) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = stringResource(R.string.chat_header_new_session_cd),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                onOpenSessions?.let { openSessions ->
                    IconButton(onClick = openSessions, modifier = Modifier.testTag("btn_open_sessions")) {
                        Icon(
                            Icons.Default.AccountTree,
                            contentDescription = stringResource(R.string.chat_header_browse_sessions_cd),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onNewSession, modifier = Modifier.testTag("btn_new_session")) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = stringResource(R.string.chat_header_new_session_cd),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // ---- Row 2 (FULL only): the two context chips + the system facts ----
        if (!focus) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ContextChip(
                    icon = if (chatMode == ChatMode.AGENT) Icons.Default.Psychology else Icons.Default.AutoAwesome,
                    text = contextChipLabel(chatMode, selectedModelDisplayName, activeAgentName),
                    onClick = onOpenContext,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .testTag("chip_conversation_context")
                )
                Spacer(modifier = Modifier.width(8.dp))
                ContextChip(
                    icon = Icons.Default.Tune,
                    text = policySummaryLabel(networkPolicy, autonomyPolicy),
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .testTag("chip_advanced_summary")
                )
                Spacer(modifier = Modifier.width(8.dp))
                // The evidence status (FULL only): the live LLM count, one
                // compact line — the full two-line chip stays on the shell's
                // top bar for every non-studio route, and FOCUS mode drops
                // this line without losing any ACTION.
                if (shell != null) {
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
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                Spacer(modifier = Modifier.weight(1f, fill = shell == null))
                if (shell != null) {
                    // The app Settings ROUTE (the shell top bar's gear moved
                    // here for the studio route — a secondary push, back
                    // returns to the studio).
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

            // The live execution indicator (FULL: the context row's tail).
            ExecutionIndicator(
                isExecuting = isExecuting,
                executionPhaseLabel = executionPhaseLabel,
                compact = false
            )
        }
    }
}

/** The live execution state — one row, honest phase label, hidden when idle. */
@Composable
private fun ExecutionIndicator(
    isExecuting: Boolean,
    executionPhaseLabel: String?,
    compact: Boolean
) {
    if (!isExecuting || executionPhaseLabel == null) return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (compact) 2.dp else 12.dp, vertical = 2.dp)
            .testTag("header_execution_indicator")
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(12.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = executionPhaseLabel,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** FOCUS mode's icon-button form of the context/policy chips. */
@Composable
private fun ContextIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tag: String
) {
    IconButton(onClick = onClick, modifier = Modifier.testTag(tag)) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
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
