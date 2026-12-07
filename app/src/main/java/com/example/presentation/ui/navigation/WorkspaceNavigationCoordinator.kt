package com.example.presentation.ui.navigation

import androidx.navigation.NavHostController

/**
 * ============================================================================
 * WorkspaceNavigationCoordinator — STEP 1 of the UI restructuring path:
 * navigation back-stack semantics & state restoration
 * ============================================================================
 *
 * The shell's SINGLE navigation authority. Every navigation intent in the
 * app shell routes through this coordinator — the bottom NavigationBar /
 * NavigationRail tabs, the TopBar settings entry, the screen-driven
 * `onNavigate` lambdas and the execution center's back affordance.
 *
 * It implements the product-owner-approved Back Navigation Contract
 * (2026-12-07, "STEP 1" execution order — resolves open decision OD-07):
 *
 *  1. Back returns the user to the IMMEDIATE entry source of the current
 *     destination (not to the start destination / home hub).
 *  2. The previous screen is RESTORED — its saved state, not a new
 *     instance (the source stays in the back stack below the secondary).
 *  3. No project / workspace / session / task context is lost.
 *  4. Transient layers (Dialog / Bottom Sheet / Popup / Drawer) close
 *     first — provided by the window-based layer components themselves
 *     (framework behavior; this coordinator never bypasses a layer).
 *  5. Back at the app root follows the platform's natural exit behavior
 *     (NavController disables its callback at the root destination — the
 *     coordinator adds no interception of its own).
 *  6. Top-level tab navigation keeps its own contract: each tab restores
 *     exactly its own saved state, and NO tab's saved state may ever
 *     contain a secondary destination.
 *
 * WHY THE OLD CODE COULD NOT SATISFY BOTH CONTRACTS AT ONCE (root cause,
 * verified against the androidx.navigation 2.8.9 sources):
 *
 * `popBackStack(route, inclusive = false, saveState = true)` saves every
 * popped entry as ONE back-stack segment, keyed BOTH to the bottom-most
 * popped destination AND to the pop target. `navigate(tab)` with
 * `restoreState = true` later restores that WHOLE segment. So when a
 * secondary was stacked above its parent tab and a tab switch popped
 * `[tab, secondary]` together, re-selecting the tab resurrected the
 * secondary on top of it — the tab appeared selected while the content
 * never moved (the documented "restoreState poisoning" this shell's old
 * secondary lambda worked around by popping to the start destination,
 * which in turn destroyed the entry source of every secondary).
 *
 * THE FIX — two rules that hold simultaneously:
 *
 *  a. SECONDARY destinations are PUSHED on top of their entry source
 *     (plain `navigate` + `launchSingleTop`). Back therefore pops to the
 *     source, and the source's UI state survives the whole round trip:
 *     an entry that STAYS in the back stack keeps its SaveableStateHolder
 *     state (removed only when the entry is permanently popped —
 *     BackStackEntryIdViewModel.onCleared), and feature ViewModels are
 *     activity-scoped and never touched by navigation.
 *
 *  b. BEFORE a top-level tab switch saves the current tab's state, the
 *     secondary chain above the parent tab is DISCARDED without saving
 *     (`popBackStack(parent, inclusive = false, saveState = false)`).
 *     The segment saved for a tab is therefore always exactly [tab] —
 *     restoreState can never resurrect a secondary again.
 *
 * Back-stack invariant maintained by the coordinator: the stack is always
 * `[home, parentTab?, secondary...]` — at most ONE non-home top-level
 * entry above home at any time, because every top-level navigation pops
 * up to the start destination first.
 *
 * Not in scope (per the Step 1 order): the three approved navigation
 * MODES (Bottom / Side / Adaptive — decision D-14) are NOT implemented
 * here; this coordinator is mode-agnostic and will be composed by any of
 * the three shells. No parallel navigation system, no new dependency, no
 * destination re-definition — the routes stay in [WorkspaceRoutes].
 */
class WorkspaceNavigationCoordinator(
    private val navController: NavHostController
) {

    /**
     * Top-level tab switch (the five primary destinations): saves the
     * current tab's own state cleanly, restores the target tab's saved
     * state, and never resurrects a secondary destination.
     */
    fun navigateToTopLevel(route: String) {
        discardSecondaryChainAboveParent()
        navController.navigate(route) {
            popUpTo(navController.graph.startDestinationId) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    /**
     * Top-level switch WITHOUT restoring the target's saved state — used
     * only when the caller has just mutated the session (new session /
     * open session) so the destination must compose fresh. This preserves
     * the pinned TN-02 semantics: «محادثة جديدة» opens the studio with
     * the NEW session, never a restored old conversation.
     */
    fun navigateToTopLevelFresh(route: String) {
        discardSecondaryChainAboveParent()
        navController.navigate(route) {
            popUpTo(navController.graph.startDestinationId) { saveState = true }
            launchSingleTop = true
        }
    }

    /**
     * Secondary navigation: PUSH the destination on top of the entry
     * source (Back = the source, with its state intact). Defensive by
     * construction: a top-level route can never be stacked as a
     * secondary (that would break the one-parent-tab invariant), so it is
     * transparently routed to [navigateToTopLevel].
     */
    fun navigateToSecondary(route: String) {
        if (WorkspaceRoutes.isTopLevel(route)) {
            navigateToTopLevel(route)
            return
        }
        navController.navigate(route) {
            launchSingleTop = true
        }
    }

    /**
     * The single screen-driven entry point (the `onNavigate` lambdas).
     * Screens pass routes dynamically — some are top-level (Home's
     * quick links to «المزيد»/«المشاريع», the Explorer's rows into the
     * studio), the rest are secondary. The branching rule is the
     * destination's own taxonomy, never the caller's identity.
     */
    fun navigate(route: String) {
        if (WorkspaceRoutes.isTopLevel(route)) {
            navigateToTopLevel(route)
        } else {
            navigateToSecondary(route)
        }
    }

    /** Back from a secondary surface — the natural stack pop (no interception). */
    fun goBack() {
        navController.popBackStack()
    }

    /**
     * The top-level tab that owns the current navigation chain — the
     * entry source's parent. Derived from the LIVE back stack via the
     * public [NavHostController.getBackStackEntry] probe (never from a
     * mirrored state that could go stale across process death or system
     * back): under the coordinator's invariant at most one non-home
     * top-level entry exists above home, so the first probe hit IS the
     * parent. Falls back to [WorkspaceRoutes.HOME] (e.g. a secondary
     * pushed directly from the work center — Home quick links).
     *
     * Public for tests: the acceptance suite asserts the parent identity
     * at every step of its journeys.
     */
    fun currentParentTabRoute(): String {
        return WorkspaceRoutes.topLevel
            .firstOrNull { route ->
                route != WorkspaceRoutes.HOME &&
                    runCatching { navController.getBackStackEntry(route) }.isSuccess
            }
            ?: WorkspaceRoutes.HOME
    }

    /**
     * RULE (b): discard the secondary chain above the parent tab WITHOUT
     * saving, so the subsequent `popUpTo(start){saveState=true}` saves a
     * segment that contains the tab alone. If a saved segment ever
     * contained a secondary, the tab's restoreState would resurrect it on
     * top of the restored tab (the poisoning documented above).
     *
     * Deliberately a no-op when the parent is HOME: popping to home
     * unsaved would DISCARD the home tab's own state; the tab switch's
     * popUpTo handles the home chain with saveState as before.
     *
     * Robust by construction: if the parent route is not on the stack
     * (never under the invariant, but defensive), popBackStack logs and
     * returns false — a harmless no-op, and the popUpTo in the following
     * navigate still cleans everything above home.
     */
    private fun discardSecondaryChainAboveParent() {
        val parent = currentParentTabRoute()
        if (parent != WorkspaceRoutes.HOME) {
            navController.popBackStack(parent, inclusive = false, saveState = false)
        }
    }
}
