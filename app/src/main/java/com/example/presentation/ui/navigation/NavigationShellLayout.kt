package com.example.presentation.ui.navigation

import com.example.domain.core.ui.NavigationMode
import com.example.domain.core.ui.NavigationSettings
import com.example.presentation.ui.navigation.NavWidthClass.COMPACT
import com.example.presentation.ui.navigation.NavWidthClass.EXPANDED
import com.example.presentation.ui.navigation.NavWidthClass.MEDIUM

/**
 * ============================================================================
 * NavigationShellLayout — Step 2's PURE mode+width → layout resolver
 * ============================================================================
 *
 * The single decision point that turns the persisted navigation POLICY
 * ([NavigationSettings]) plus the live window width into the concrete
 * shell layout. Pure Kotlin on purpose: every boundary (599/600/839/840)
 * and every mode combination is JVM-unit-testable without composition.
 *
 * The resolver NEVER owns or touches navigation state: its output is
 * chrome placement ONLY. The NavController, the back stack and the
 * WorkspaceNavigationCoordinator are mode-agnostic (Step 1's contract)
 * and live entirely outside this decision.
 *
 * D-14 rules encoded here (product-owner frozen 2026-12-07):
 *
 *  - BOTTOM: the bar is at the bottom in EVERY width; no primary side
 *    bar in this mode; the optional secondary panel is a Side/Adaptive
 *    feature and never renders here.
 *  - SIDE: the collapsible primary side bar in every width. On compact
 *    widths (<600dp) it renders COLLAPSED (icon-only) regardless of the
 *    stored preference — D-14: on small screens the bars adapt «دون فرض
 *    عرضهما معاً فوق مساحة العمل» (never forced together over the
 *    workspace); the stored preference is untouched and re-applies the
 *    moment the width allows. The secondary panel renders only when
 *    enabled AND the width is ≥600dp (side-by-side would starve the
 *    workspace below that).
 *    FINAL STABILIZATION (A2): where the icon-only form is FORCED (SIDE
 *    below 600dp), the expand control must not advertise an action it
 *    cannot perform — the resolver reports the force through
 *    [ResolvedShellLayout.primarySidebarCollapseControlEnabled] so the
 *    shell renders the control disabled with honest compact-presentation
 *    semantics and NEVER rewrites the stored preference.
 *  - ADAPTIVE (the default): <600dp → the shared bottom bar; 600–839dp
 *    → the side bar in its ICON-ONLY rail form (the pre-Step-2
 *    NavigationRail's exact presentation); ≥840dp → the rail + the
 *    optional secondary panel per the user's stored preference. The
 *    collapse/expand preference is a SIDE-mode setting (the Settings
 *    surface shows it only while Side Navigation is selected); Adaptive
 *    picks the appropriate presentation per width itself. The initial
 *    Phase-0 breakpoints (600/840dp) are the canonical [NavWidthClass]
 *    thresholds already shipped in this project — kept as-is per the
 *    Step 2 order («نقاط الانتقال المعتمدة مبدئياً… راجع ملاءمتها»:
 *    they match the production [navWidthClassForWidthDp] exactly).
 */
enum class ShellPresentation {
    /** The primary navigation renders as the shared bottom bar. */
    BOTTOM_BAR,

    /** The primary navigation renders as the collapsible side bar. */
    SIDE_BAR
}

/**
 * The resolved chrome layout for ONE composition.
 *
 * @property presentation where the PRIMARY navigation renders.
 * @property primarySidebarCollapsed the side bar's effective collapse
 *   state for THIS width (the stored preference, or forced-collapsed on
 *   compact SIDE — see the resolver doc).
 * @property primarySidebarCollapseControlEnabled whether the side bar's
 *   collapse/expand control is ACTIONABLE in this layout: true when the
 *   effective collapse state reflects the user's stored preference
 *   (SIDE at ≥600dp); false when the resolver FORCES the icon-only form
 *   (SIDE below 600dp — width necessity — and ADAPTIVE's rail
 *   presentation at ≥600dp, whose form is the mode's own). When false
 *   the shell renders the control disabled with honest compact-
 *   presentation semantics — never a clickable no-op — and the stored
 *   preference is never rewritten (it re-applies when the width allows).
 *   The side bar itself remains fully usable for navigation in both
 *   states; only the ineffective EXPAND action is stood down.
 * @property secondaryPanelVisible whether the optional secondary panel
 *   renders side-by-side in THIS layout (mode support + width + the
 *   stored enable preference — the panel's OWN collapse preference is
 *   rendered by the panel, not decided here).
 */
data class ResolvedShellLayout(
    val presentation: ShellPresentation,
    val primarySidebarCollapsed: Boolean,
    val secondaryPanelVisible: Boolean,
    val primarySidebarCollapseControlEnabled: Boolean = true
)

/**
 * Resolves the shell layout from the persisted policy and the live
 * width. The single source of truth for chrome placement — the shell
 * composable applies this output and owns no mode logic of its own.
 */
fun resolveShellLayout(
    settings: NavigationSettings,
    widthDp: Int
): ResolvedShellLayout {
    val widthClass = navWidthClassForWidthDp(widthDp)
    return when (settings.mode) {
        NavigationMode.BOTTOM -> ResolvedShellLayout(
            presentation = ShellPresentation.BOTTOM_BAR,
            // The side bar never renders in Bottom mode; the collapse
            // preference is irrelevant (and never forced here — the
            // stored value is passed through untouched).
            primarySidebarCollapsed = settings.primarySidebarCollapsed,
            secondaryPanelVisible = false
        )

        NavigationMode.SIDE -> ResolvedShellLayout(
            presentation = ShellPresentation.SIDE_BAR,
            // Compact SIDE: icon-only by width necessity (D-14's small
            // screens rule); the stored preference re-applies ≥600dp.
            primarySidebarCollapsed = when (widthClass) {
                COMPACT -> true
                MEDIUM, EXPANDED -> settings.primarySidebarCollapsed
            },
            // A2: below 600dp the icon-only form is FORCED — the expand
            // control is not actionable (the resolver keeps the bar
            // collapsed no matter what the preference says). ≥600dp the
            // stored preference is live and the control works normally.
            primarySidebarCollapseControlEnabled = widthClass != COMPACT,
            secondaryPanelVisible = settings.secondaryPanelEnabled && widthClass != COMPACT
        )

        NavigationMode.ADAPTIVE -> when (widthClass) {
            COMPACT -> ResolvedShellLayout(
                presentation = ShellPresentation.BOTTOM_BAR,
                primarySidebarCollapsed = settings.primarySidebarCollapsed,
                secondaryPanelVisible = false
            )

            // REGRESSION FIX (found by ChatInputAcceptanceTest's MEDIUM/
            // EXPANDED layouts): the adaptive side presentation renders
            // the ICON-ONLY rail form — the pre-Step-2 NavigationRail's
            // exact presentation and ~80dp footprint. Rendering the
            // expanded 220dp form by default stole 140dp from the content
            // and pushed the chat's sessions/context panes off-screen at
            // medium+ widths. The collapse/expand preference is a
            // SIDE-mode setting (the Settings surface shows that toggle
            // only while Side Navigation is selected — D-14 §0.2's
            // «inapplicable options are never shown»); Adaptive picks
            // the appropriate presentation per width itself, and the
            // appropriate one — the one this shell always shipped — is
            // the rail.
            MEDIUM -> ResolvedShellLayout(
                presentation = ShellPresentation.SIDE_BAR,
                primarySidebarCollapsed = true,
                // A2: the adaptive side presentation is ALWAYS the rail
                // (the mode's own presentation, not a width-forced
                // collapse of the Side-mode toggle) — an enabled expand
                // control here would be a no-op lie.
                primarySidebarCollapseControlEnabled = false,
                secondaryPanelVisible = false
            )

            EXPANDED -> ResolvedShellLayout(
                presentation = ShellPresentation.SIDE_BAR,
                primarySidebarCollapsed = true,
                primarySidebarCollapseControlEnabled = false,
                secondaryPanelVisible = settings.secondaryPanelEnabled
            )
        }
    }
}
