package com.example.presentation.ui.navigation

import androidx.annotation.StringRes
import com.example.R

/**
 * ============================================================================
 * NavigationDestinationLabels — route → display label (Step 2)
 * ============================================================================
 *
 * The secondary panel's Contextual Section shows the CURRENT
 * destination's human label. The five primary destinations compose from
 * [topLevelDestinations]; this map covers the secondary destinations so
 * EVERY route in [WorkspaceRoutes] resolves a real Arabic label (the
 * same strings the More center / Settings surfaces already use — no new
 * wording invented here; only the two routes with no existing label
 * string, EXECUTION_DETAIL and BUDGET, gained one in strings.xml).
 *
 * Route arguments (EXECUTION_DETAIL's `{taskId}`) are matched by the
 * route PREFIX (the constant, not the pattern).
 */
@StringRes
fun destinationLabelRes(route: String?): Int = when (route) {
    WorkspaceRoutes.HOME -> R.string.nav_home
    WorkspaceRoutes.STUDIO -> R.string.nav_chat
    WorkspaceRoutes.PROJECTS -> R.string.nav_projects
    WorkspaceRoutes.ACTIVITY -> R.string.nav_activity
    WorkspaceRoutes.MORE -> R.string.nav_more
    WorkspaceRoutes.KNOWLEDGE -> R.string.more_knowledge_title
    WorkspaceRoutes.FILES -> R.string.more_files_title
    WorkspaceRoutes.TASKS -> R.string.more_tasks_title
    WorkspaceRoutes.PROVIDERS -> R.string.more_providers_title
    WorkspaceRoutes.DECISION -> R.string.more_decision_title
    WorkspaceRoutes.RADAR -> R.string.more_radar_title
    WorkspaceRoutes.GOVERNANCE -> R.string.more_governance_title
    WorkspaceRoutes.EXTENSIONS -> R.string.more_extensions_title
    WorkspaceRoutes.SETTINGS -> R.string.more_settings_title
    WorkspaceRoutes.BUDGET -> R.string.nav_destination_budget
    WorkspaceRoutes.HEALTH -> R.string.more_health_title
    WorkspaceRoutes.EXPLORER -> R.string.more_explorer_title
    else -> if (route != null && route.startsWith(WorkspaceRoutes.EXECUTION_DETAIL)) {
        R.string.nav_destination_execution_detail
    } else {
        R.string.nav_more
    }
}
