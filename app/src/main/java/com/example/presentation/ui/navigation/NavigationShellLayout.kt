package com.example.presentation.ui.navigation

import com.example.domain.core.ui.NavigationMode
import com.example.domain.core.ui.NavigationSettings
import com.example.presentation.ui.navigation.NavWidthClass.COMPACT
import com.example.presentation.ui.navigation.NavWidthClass.EXPANDED
import com.example.presentation.ui.navigation.NavWidthClass.MEDIUM

/**
 * ============================================================================
 * NavigationShellLayout — Step 2's PURE mode+width → layout resolver
 * (PHASE 4: + the workspace-geometry space rule; PHASE 4 RESPONSIVE:
 * + the three-state primary form model and the overlay eligibility)
 * ============================================================================
 *
 * The single decision point that turns the persisted navigation POLICY
 * ([NavigationSettings]) plus the ACTUAL available shell width plus the
 * shell's TRANSIENT user requests into the concrete shell layout. Pure
 * Kotlin on purpose: every boundary (599/600/839/840), every mode
 * combination, every space threshold (319/320, 359/360) and every
 * drawer/overlay eligibility rule is JVM-unit-testable without
 * composition.
 *
 * PHASE 4 (workspace geometry): the input width is W — the shell's ACTUAL
 * available width (the constraints the shell is measured with, NOT
 * LocalConfiguration.screenWidthDp as the sole content-space proxy), and
 * the optional secondary panel obeys the space rule
 *
 *   C = W - P - S >= M
 *
 * where P is the width the primary side bar ACTUALLY occupies in THIS
 * resolution (0 when the primary renders as the drawer form or is
 * hidden) and S is the width the secondary panel requires in its stored
 * form. A space failure hides the panel for THIS WIDTH only (never by
 * rewriting the stored preference — §7 of the contract) and the panel's
 * full width returns to the workspace.
 *
 * PHASE 4 RESPONSIVE WORKSPACE — the THREE independent primary states
 * (the mission's §2.1: «فصل ثلاثة مفاهيم مستقلة»):
 *
 *   EXPANDED  — docked, icon + label rows, 220dp (the stored preference).
 *   COLLAPSED — docked, icon-only rail form, 80dp (the stored preference).
 *   HIDDEN    — ZERO docked width. Two doors lead here: the user's
 *               transient hide request ([ShellUserRequests.primaryHidden])
 *               at widths where a docked form exists, and the compact
 *               width itself (<600dp) where the mission replaces the old
 *               forced 80dp rail with the DRAWER («على الهواتف الضيقة
 *               يتحول الشريط إلى Drawer منزلق من جهة Start، دون حجز عرض
 *               دائم»). In both cases the primary navigation stays
 *               reachable: a persistent recall affordance opens the
 *               drawer overlay (never a hidden 80dp strip pretending to
 *               be collapsed).
 *
 * The secondary panel gains the same three states plus the OVERLAY: when
 * the space rule (or the user's transient hide) keeps it from docking,
 * the shell may invoke it as an END-side overlay on the user's request
 * only («لا تظهر تلقائياً فوق محتوى المستخدم دون طلبه»,
 * [ShellUserRequests.secondaryOverlayInvoked] drives only the OPEN layer —
 * eligibility is computed here).
 *
 * THE SEPARATION OF OWNERSHIP (no new persisted state): everything
 * transient (hidden / drawer / overlay) lives in the shell's
 * [ShellUserRequests] — rememberSaveable UI state, never DataStore keys;
 * everything persistent stays the five-key [NavigationSettings]. The
 * resolver is PURE: it reads both and writes NEITHER.
 *
 * The resolver NEVER owns or touches navigation state: its output is
 * chrome placement ONLY. The NavController, the back stack and the
 * WorkspaceNavigationCoordinator are mode-agnostic (Step 1's contract)
 * and live entirely outside this decision.
 *
 * D-14 rules encoded here (product-owner frozen 2026-12-07; the Phase 4
 * Responsive mission refines the sub-behaviors below on the SAME frozen
 * skeleton — three modes, five destinations, 600/840 breakpoints):
 *
 *  - BOTTOM: the bar is at the bottom in EVERY width; no primary side
 *    navigation in this mode (primary form NONE); the optional secondary
 *    panel is a Side/Adaptive feature and never renders here.
 *  - SIDE: the collapsible primary side bar. COMPACT (<600dp): the
 *    DRAWER form — zero permanent width (the mission's small-phones
 *    rule; the stored collapse preference is untouched and re-applies at
 *    >=600dp). MEDIUM/EXPANDED: the docked rail/sidebar per the stored
 *    preference (the live collapse control), plus the transient HIDDEN
 *    state with the drawer recall. The secondary panel: docked from
 *    600dp when enabled + the space rule holds; otherwise overlay-
 *    ELIGIBLE (user-invoked end-side layer).
 *  - ADAPTIVE: <600dp -> the shared bottom bar (unchanged). 600-839dp ->
 *    the docked 80dp rail (the mode's own presentation — the collapse
 *    control is not actionable there), hideable to the drawer recall.
 *    >=840dp -> rail OR expanded sidebar per the stored preference and
 *    the space rule («إظهار Rail أو Sidebar وفق التفضيلات والمساحة» —
 *    the Phase 4 Responsive mission's EXPANDED rule; the collapse
 *    control is live in EXPANDED only) + the optional secondary panel
 *    under the SAME space rule, overlay-eligible when it cannot dock.
 */

/**
 * The primary navigation's three independent states (the mission §2.1) as
 * the RESOLVED form for one composition — what the shell composes NOW.
 */
enum class PrimaryNavForm {
    /** Docked expanded — icon + label rows, 220dp. */
    DOCKED_EXPANDED,

    /** Docked rail — icon-only, 80dp. */
    DOCKED_RAIL,

    /**
     * ZERO permanent width. The primary navigation renders (when the user
     * opens it) as the START-side drawer overlay: on compact SIDE
     * widths (the width itself demands it) and wherever the user's
     * transient HIDDEN request stands. The recall affordance is always
     * available in this form.
     */
    DRAWER_OVERLAY,

    /** No primary side navigation at all — BOTTOM mode's presentation. */
    NONE
}

/**
 * The shell's TRANSIENT user requests — the rememberSaveable UI state the
 * shell owns (NEVER persisted; NEVER mixed into [NavigationSettings]).
 * The resolver reads them to compute the effective layout; it never
 * mutates them. Defaults reproduce the pre-responsive behavior for any
 * caller that has nothing to report.
 */
data class ShellUserRequests(
    /** The user's transient hide request for the docked primary sidebar. */
    val primaryHidden: Boolean = false,
    /** The user's transient hide request for the docked secondary panel. */
    val secondaryHidden: Boolean = false
) {
    companion object {
        val NONE = ShellUserRequests()
    }
}

enum class ShellPresentation {
    /** The primary navigation renders as the shared bottom bar. */
    BOTTOM_BAR,

    /** The primary navigation renders as the side bar / drawer family. */
    SIDE_BAR
}

/**
 * The resolved chrome layout for ONE composition.
 *
 * @property presentation where the PRIMARY navigation renders.
 * @property primaryForm the primary side navigation's effective form for
 *   THIS width + user state (dock form, drawer overlay, or none).
 * @property primarySidebarCollapsed the docked form's effective collapse
 *   state (the stored preference where it is live; the rail where the
 *   mode's own presentation demands it). Meaningful only for the DOCKED_*
 *   forms — the drawer/none forms reserve zero width regardless.
 * @property primarySidebarCollapseControlEnabled whether the sidebar's
 *   collapse/expand control is ACTIONABLE in this layout (writes the
 *   stored preference AND changes the visual state): live for SIDE at
 *   >=600dp and for ADAPTIVE at >=840dp; not actionable for ADAPTIVE's
 *   600-839dp rail (the mode's own presentation) and meaningless in the
 *   drawer/none forms (nothing is docked to expand).
 * @property secondaryPanelDocked whether the optional secondary panel
 *   renders side-by-side in THIS layout: mode support + width policy +
 *   the stored enable preference + NOT the user's transient hide + the
 *   PHASE 4 space rule C = W − P − S ≥ M.
 * @property secondaryPanelOverlayAvailable whether the panel may be
 *   invoked as the END-side overlay layer: the feature is enabled, the
 *   presentation supports it, and it is NOT currently docked (space
 *   failure, compact width, or the user's transient hide). The overlay
 *   opens ONLY on the user's request — never automatically.
 */
data class ResolvedShellLayout(
    val presentation: ShellPresentation,
    val primaryForm: PrimaryNavForm,
    val primarySidebarCollapsed: Boolean,
    val secondaryPanelDocked: Boolean,
    val secondaryPanelOverlayAvailable: Boolean,
    val primarySidebarCollapseControlEnabled: Boolean = true
) {
    /** The width P the primary side bar occupies in THIS layout (0 unless docked). */
    val primarySidebarWidthDp: Int
        get() = when (primaryForm) {
            PrimaryNavForm.DOCKED_EXPANDED ->
                ShellGeometry.PRIMARY_SIDEBAR_EXPANDED_WIDTH_DP
            PrimaryNavForm.DOCKED_RAIL ->
                ShellGeometry.PRIMARY_SIDEBAR_COLLAPSED_WIDTH_DP
            PrimaryNavForm.DRAWER_OVERLAY, PrimaryNavForm.NONE -> 0
        }
}

/**
 * Resolves the shell layout from the persisted policy, the ACTUAL
 * available shell width ([availableWidthDp] = W) and the shell's transient
 * user requests ([userRequests]). The single source of truth for chrome
 * placement AND for the Phase 4 space rule — the shell composable applies
 * this output and owns no mode or space logic of its own.
 */
fun resolveShellLayout(
    settings: NavigationSettings,
    availableWidthDp: Int,
    userRequests: ShellUserRequests = ShellUserRequests.NONE
): ResolvedShellLayout {
    val widthClass = navWidthClassForWidthDp(availableWidthDp)
    return when (settings.mode) {
        NavigationMode.BOTTOM -> ResolvedShellLayout(
            presentation = ShellPresentation.BOTTOM_BAR,
            primaryForm = PrimaryNavForm.NONE,
            // The side bar never renders in Bottom mode; the collapse
            // preference is irrelevant (and never forced here — the
            // stored value is passed through untouched).
            primarySidebarCollapsed = settings.primarySidebarCollapsed,
            secondaryPanelDocked = false,
            secondaryPanelOverlayAvailable = false
        )

        NavigationMode.SIDE -> {
            // COMPACT SIDE: the DRAWER — zero permanent width. The old
            // forced 80dp rail is gone (the mission §2.1: no 80dp strip
            // pretending to be hidden); the stored preference is untouched
            // and re-applies the moment the width reaches 600dp.
            val primaryForm = when {
                widthClass == COMPACT -> PrimaryNavForm.DRAWER_OVERLAY
                userRequests.primaryHidden -> PrimaryNavForm.DRAWER_OVERLAY
                settings.primarySidebarCollapsed -> PrimaryNavForm.DOCKED_RAIL
                else -> PrimaryNavForm.DOCKED_EXPANDED
            }
            val secondaryDocked = secondaryDocks(
                settings = settings,
                userRequests = userRequests,
                widthClass = widthClass,
                widthPolicyHolds = widthClass != COMPACT,
                primarySidebarWidthDp = when (primaryForm) {
                    PrimaryNavForm.DOCKED_EXPANDED ->
                        ShellGeometry.PRIMARY_SIDEBAR_EXPANDED_WIDTH_DP
                    else -> ShellGeometry.PRIMARY_SIDEBAR_COLLAPSED_WIDTH_DP
                },
                availableWidthDp = availableWidthDp
            )
            ResolvedShellLayout(
                presentation = ShellPresentation.SIDE_BAR,
                primaryForm = primaryForm,
                primarySidebarCollapsed = when {
                    // Nothing docked to expand — the drawer IS the compact
                    // presentation; the control is not applicable.
                    primaryForm == PrimaryNavForm.DRAWER_OVERLAY -> true
                    else -> settings.primarySidebarCollapsed
                },
                // The collapse control is live exactly where the docked
                // form follows the stored preference (>=600dp); in the
                // drawer form there is no docked bar to expand.
                primarySidebarCollapseControlEnabled = primaryForm != PrimaryNavForm.DRAWER_OVERLAY,
                // PHASE 4 (§5 SIDE + §4): the panel docks only when
                // enabled AND not transiently hidden AND the width policy
                // (>=600dp) AND the SPACE rule holds with the primary's
                // REAL occupied width P in THIS resolution. Otherwise the
                // panel is overlay-ELIGIBLE (a user-invoked end-side layer
                // — never auto-opened over the workspace).
                secondaryPanelDocked = secondaryDocked,
                // The overlay layer is offered exactly when the panel is
                // enabled but NOT docked (space failure, compact width, or
                // the user's transient hide): a docked panel IS the
                // visible panel — an overlay beside it would duplicate it.
                secondaryPanelOverlayAvailable =
                    settings.secondaryPanelEnabled && !secondaryDocked
            )
        }

        NavigationMode.ADAPTIVE -> when (widthClass) {
            COMPACT -> ResolvedShellLayout(
                presentation = ShellPresentation.BOTTOM_BAR,
                primaryForm = PrimaryNavForm.NONE,
                primarySidebarCollapsed = settings.primarySidebarCollapsed,
                secondaryPanelDocked = false,
                // Compact ADAPTIVE is the bottom-bar presentation — the
                // secondary panel is a Side/Adaptive WIDE feature and its
                // overlay is not offered in the bottom presentation.
                secondaryPanelOverlayAvailable = false
            )

            // 600-839dp: the mode's own RAIL presentation (the pre-Step-2
            // NavigationRail's exact ~80dp footprint — the mission's
            // MEDIUM rule «استخدام Rail أو Drawer حسب سلوك المساحة
            // المعتمد»), hideable to the drawer recall. The collapse
            // preference is NOT live here (an enabled expand control would
            // advertise an action the mode does not take in this band).
            MEDIUM -> {
                val primaryForm = if (userRequests.primaryHidden) {
                    PrimaryNavForm.DRAWER_OVERLAY
                } else {
                    PrimaryNavForm.DOCKED_RAIL
                }
                ResolvedShellLayout(
                    presentation = ShellPresentation.SIDE_BAR,
                    primaryForm = primaryForm,
                    primarySidebarCollapsed = true,
                    primarySidebarCollapseControlEnabled = false,
                    secondaryPanelDocked = false,
                    // MEDIUM ADAPTIVE: the panel is not offered docked
                    // (the mission's MEDIUM rule keeps the medium band
                    // rail-only for the primary; the secondary needs
                    // >=840dp), but once ENABLED it is overlay-eligible —
                    // the user may invoke the end-side layer.
                    secondaryPanelOverlayAvailable = settings.secondaryPanelEnabled
                )
            }

            // >=840dp: rail OR expanded sidebar per the stored preference
            // and the space rule (the mission's EXPANDED rule). The
            // collapse control is live in BOTH docked forms (collapsing
            // the 220dp sidebar writes the stored preference and the rail
            // expands back through the same control).
            EXPANDED -> {
                val primaryForm = when {
                    userRequests.primaryHidden -> PrimaryNavForm.DRAWER_OVERLAY
                    settings.primarySidebarCollapsed -> PrimaryNavForm.DOCKED_RAIL
                    else -> PrimaryNavForm.DOCKED_EXPANDED
                }
                val secondaryDocked = secondaryDocks(
                    settings = settings,
                    userRequests = userRequests,
                    widthClass = widthClass,
                    widthPolicyHolds = true,
                    primarySidebarWidthDp = when (primaryForm) {
                        PrimaryNavForm.DOCKED_EXPANDED ->
                            ShellGeometry.PRIMARY_SIDEBAR_EXPANDED_WIDTH_DP
                        else -> ShellGeometry.PRIMARY_SIDEBAR_COLLAPSED_WIDTH_DP
                    },
                    availableWidthDp = availableWidthDp
                )
                ResolvedShellLayout(
                    presentation = ShellPresentation.SIDE_BAR,
                    primaryForm = primaryForm,
                    primarySidebarCollapsed = when {
                        primaryForm == PrimaryNavForm.DRAWER_OVERLAY -> true
                        else -> settings.primarySidebarCollapsed
                    },
                    primarySidebarCollapseControlEnabled =
                        primaryForm != PrimaryNavForm.DRAWER_OVERLAY,
                    // The SAME Phase 4 space rule as SIDE — with P = the
                    // rail's 80dp or the expanded sidebar's 220dp
                    // (per the stored preference the presentation uses).
                    secondaryPanelDocked = secondaryDocked,
                    // Offered exactly when enabled but not docked.
                    secondaryPanelOverlayAvailable =
                        settings.secondaryPanelEnabled && !secondaryDocked
                )
            }
        }
    }
}

/**
 * The shared docking decision for the secondary panel: enabled ∧ not
 * transiently hidden ∧ the mode/width policy allows ∧ the space rule
 * C = W − P − S ≥ M holds with the primary's REAL occupied width P.
 */
private fun secondaryDocks(
    settings: NavigationSettings,
    userRequests: ShellUserRequests,
    widthClass: NavWidthClass,
    widthPolicyHolds: Boolean,
    primarySidebarWidthDp: Int,
    availableWidthDp: Int
): Boolean =
    settings.secondaryPanelEnabled &&
        !userRequests.secondaryHidden &&
        widthPolicyHolds &&
        ShellGeometry.secondaryPanelFitsSpace(
            availableWidthDp = availableWidthDp,
            primarySidebarWidthDp = primarySidebarWidthDp,
            secondaryPanelWidthDp = ShellGeometry.secondaryPanelWidthDp(
                settings.secondaryPanelCollapsed
            ),
            widthClass = widthClass
        )
