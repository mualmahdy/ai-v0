package com.example.domain.ports.ui

import com.example.domain.core.ui.NavigationMode
import com.example.domain.core.ui.NavigationSettings
import kotlinx.coroutines.flow.Flow

/**
 * ============================================================================
 * NAVIGATION SETTINGS PORT — the navigation-shell persistence seam
 * ============================================================================
 *
 * The Step 2 navigation-shell policy seam, on the exact [ThemeSettingsPort]
 * pattern: the Settings surface and the shell read and write ONLY the
 * persisted POLICY ([NavigationSettings]); the concrete layout (bottom
 * bar / side bar / secondary panel presence) is RESOLVED from the policy
 * + the live window width at composition time — never stored.
 *
 * Implementations persist exactly the five policy keys and nothing else
 * (no resolved layout, no transient UI state). The store is owned by the
 * AppContainer (application lifetime, one DataStore per file — the
 * Workstream A ownership rule).
 */
interface NavigationSettingsPort {

    /** The persisted navigation policy (live; DEFAULT when nothing stored). */
    val settings: Flow<NavigationSettings>

    /** One-shot load (the honest DEFAULT on any unreadable store). */
    suspend fun loadSettings(): NavigationSettings

    /**
     * Persists the WHOLE policy in ONE atomic DataStore edit — a mode
     * switch and its toggles can never be observed half-applied.
     */
    suspend fun savePolicy(settings: NavigationSettings)

    /** Persists the chosen mode (one of the three frozen modes). */
    suspend fun saveMode(mode: NavigationMode)

    /** Persists the Bottom Navigation "Lock Taskbar" setting. */
    suspend fun saveLockTaskbar(enabled: Boolean)

    /** Persists the primary side bar's collapse/expand preference. */
    suspend fun savePrimarySidebarCollapsed(collapsed: Boolean)

    /** Persists the optional secondary panel's enable/hide preference. */
    suspend fun saveSecondaryPanelEnabled(enabled: Boolean)

    /** Persists the secondary panel's own independent collapse/expand preference. */
    suspend fun saveSecondaryPanelCollapsed(collapsed: Boolean)
}
