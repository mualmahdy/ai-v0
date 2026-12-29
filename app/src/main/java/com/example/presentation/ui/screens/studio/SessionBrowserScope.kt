package com.example.presentation.ui.screens.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * PHASE 5 (P5-F2, Contract V1.2 §4.2) — the session browser's CURRENT scope,
 * read from [com.example.presentation.viewmodel.SessionsViewModel] state by
 * the screen and provided to the session rows (sheet and pane) so every row
 * can spell out its scope as TEXT: a workspace-shared session or a session
 * private to the ACTIVE project (named). [projectId] null = no active project
 * (the browser then lists workspace-shared sessions only).
 *
 * Composition-only plumbing: it carries feature state downward; no logic.
 */
data class SessionBrowserScope(
    val projectId: Long?,
    val projectName: String?
)

val LocalSessionBrowserScope = staticCompositionLocalOf { SessionBrowserScope(projectId = null, projectName = null) }

/**
 * PHASE 5 (P5-F2) — one session row's affiliation labels: the SCOPE badge
 * (workspace-shared, or private to the active project — named only when the
 * browser's scope really owns that project; never a stale or foreign name)
 * and the MODE from the real [com.example.domain.core.session.ChatMode]
 * (QUICK_CHAT / AGENT). Both are TEXT (never colour- or icon-only).
 */
@Composable
fun SessionAffiliationLabels(
    session: com.example.domain.core.session.ConversationSession,
    modifier: Modifier = Modifier
) {
    val browserScope = LocalSessionBrowserScope.current
    val scopeLabel = if (session.projectId == null) {
        stringResource(com.example.R.string.sess_scope_shared)
    } else if (session.projectId == browserScope.projectId && browserScope.projectName != null) {
        stringResource(com.example.R.string.sess_scope_project, browserScope.projectName!!)
    } else {
        stringResource(com.example.R.string.sess_scope_project_unnamed)
    }
    val modeLabel = if (session.mode == com.example.domain.core.session.ChatMode.QUICK_CHAT) {
        stringResource(com.example.R.string.sess_mode_quick_chat)
    } else {
        stringResource(com.example.R.string.sess_mode_agent)
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .padding(top = 2.dp)
            .testTag("session_scope_${session.id.value}")
    ) {
        Text(
            text = scopeLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("session_scope_label_${session.id.value}")
        )
        Text(
            text = "·",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = modeLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.testTag("session_mode_label_${session.id.value}")
        )
    }
}
